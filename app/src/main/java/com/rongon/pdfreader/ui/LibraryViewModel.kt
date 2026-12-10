package com.rongon.pdfreader.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rongon.pdfreader.data.LibraryStore
import com.rongon.pdfreader.data.PdfFile
import com.rongon.pdfreader.data.PdfFolder
import com.rongon.pdfreader.data.PdfScanner
import com.rongon.pdfreader.data.Sources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.UUID

enum class SortMode(val label: String) {
    DATE("Date modified"),
    NAME("Name"),
    SIZE("File size"),
}

enum class GroupMode(val label: String) {
    SOURCE("By source (WhatsApp, Downloads…)"),
    DATE("By date"),
    FOLDER("By my folders"),
    NONE("No grouping"),
}

const val AUTO_PREFIX = "auto:"
private const val NO_FOLDER = "Not in a folder"

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val store = LibraryStore(app)

    var pdfs by mutableStateOf<List<PdfFile>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var scannedOnce by mutableStateOf(false)
        private set
    var folders by mutableStateOf(store.folders())
        private set
    var assignments by mutableStateOf(store.assignments())
        private set
    var favorites by mutableStateOf(store.favorites())
        private set
    var recent by mutableStateOf(store.recent())
        private set
    var sort by mutableStateOf(runCatching { SortMode.valueOf(store.sort) }.getOrDefault(SortMode.DATE))
        private set
    var ascending by mutableStateOf(store.ascending)
        private set
    var group by mutableStateOf(runCatching { GroupMode.valueOf(store.group) }.getOrDefault(GroupMode.SOURCE))
        private set
    var query by mutableStateOf("")

    fun refresh() {
        if (loading) return
        loading = true
        viewModelScope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { PdfScanner.scan(getApplication()) }.getOrDefault(emptyList())
            }
            pdfs = list
            loading = false
            scannedOnce = true
        }
    }

    // ---------- sorting, searching, auto-arranging ----------

    fun sorted(list: List<PdfFile>): List<PdfFile> {
        val base = when (sort) {
            SortMode.NAME -> list.sortedBy { it.name.lowercase() }
            SortMode.SIZE -> list.sortedBy { it.size }
            SortMode.DATE -> list.sortedBy { it.modified }
        }
        return if (ascending) base else base.reversed()
    }

    fun matches(pdf: PdfFile): Boolean {
        val q = query.trim()
        return q.isEmpty() || pdf.name.contains(q, ignoreCase = true)
    }

    fun filtered(list: List<PdfFile>): List<PdfFile> = sorted(list.filter { matches(it) })

    fun grouped(): List<Pair<String, List<PdfFile>>> {
        val items = filtered(pdfs)
        return when (group) {
            GroupMode.NONE -> listOf("" to items)
            GroupMode.SOURCE -> items.groupBy { Sources.of(it.path) }.toList()
                .sortedByDescending { it.second.size }
            GroupMode.FOLDER -> items.groupBy { folderOf(it.path)?.name ?: NO_FOLDER }.toList()
                .sortedBy { if (it.first == NO_FOLDER) "￿" else it.first.lowercase() }
            GroupMode.DATE -> items.groupBy { dateBucket(it.modified) }.toList()
                .sortedBy { bucketOrder.indexOf(it.first) }
        }
    }

    private val bucketOrder = listOf("Today", "Yesterday", "This week", "This month", "This year", "Older")

    private fun dateBucket(t: Long): String {
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val today = cal.timeInMillis
        val day = 24L * 60 * 60 * 1000
        return when {
            t >= today -> "Today"
            t >= today - day -> "Yesterday"
            t >= today - 6 * day -> "This week"
            t >= today - 30 * day -> "This month"
            t >= today - 365 * day -> "This year"
            else -> "Older"
        }
    }

    fun setSortMode(mode: SortMode) {
        sort = mode
        ascending = mode == SortMode.NAME
        store.sort = mode.name
        store.ascending = ascending
    }

    fun toggleOrder() {
        ascending = !ascending
        store.ascending = ascending
    }

    fun setGroupMode(mode: GroupMode) {
        group = mode
        store.group = mode.name
    }

    // ---------- folders ----------

    fun folderOf(path: String): PdfFolder? =
        assignments[path]?.let { id -> folders.firstOrNull { it.id == id } }

    fun createFolder(name: String, color: Long): String {
        val f = PdfFolder(UUID.randomUUID().toString(), name.trim(), color, System.currentTimeMillis())
        folders = folders + f
        store.saveFolders(folders)
        return f.id
    }

    fun updateFolder(id: String, name: String, color: Long) {
        folders = folders.map { if (it.id == id) it.copy(name = name.trim(), color = color) else it }
        store.saveFolders(folders)
    }

    fun deleteFolder(id: String) {
        folders = folders.filter { it.id != id }
        assignments = assignments.filterValues { it != id }
        store.saveFolders(folders)
        store.saveAssignments(assignments)
    }

    fun moveToFolder(paths: Collection<String>, folderId: String) {
        assignments = assignments + paths.associateWith { folderId }
        store.saveAssignments(assignments)
    }

    fun removeFromFolder(paths: Collection<String>) {
        assignments = assignments - paths.toSet()
        store.saveAssignments(assignments)
    }

    fun folderCount(id: String): Int = pdfs.count { assignments[it.path] == id }

    fun pdfsInFolder(id: String): List<PdfFile> = filtered(pdfs.filter { assignments[it.path] == id })

    fun autoFolders(): List<Pair<String, Int>> =
        pdfs.groupBy { Sources.of(it.path) }
            .map { it.key to it.value.size }
            .sortedByDescending { it.second }

    fun pdfsInSource(name: String): List<PdfFile> = filtered(pdfs.filter { Sources.of(it.path) == name })

    // ---------- favourites & recent ----------

    fun toggleFavorite(path: String) {
        favorites = if (path in favorites) favorites - path else favorites + path
        store.saveFavorites(favorites)
    }

    fun addFavorites(paths: Collection<String>) {
        favorites = favorites + paths
        store.saveFavorites(favorites)
    }

    fun favoritePdfs(): List<PdfFile> = filtered(pdfs.filter { it.path in favorites })

    fun markOpened(path: String) {
        recent = (recent + (path to System.currentTimeMillis())).entries
            .sortedByDescending { it.value }
            .take(40)
            .associate { it.key to it.value }
        store.saveRecent(recent)
    }

    fun recentPdfs(): List<PdfFile> {
        val byPath = pdfs.associateBy { it.path }
        return recent.entries.sortedByDescending { it.value }
            .mapNotNull { byPath[it.key] }
            .filter { matches(it) }
    }
}
