package com.rongon.pdfreader.ui

import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rongon.pdfreader.data.LibraryStore
import com.rongon.pdfreader.data.PdfCache
import com.rongon.pdfreader.data.PdfFile
import com.rongon.pdfreader.data.PdfFolder
import com.rongon.pdfreader.data.PdfScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    private var scanJob: Job? = null
    private var lastScan = 0L

    // Show the saved list immediately, then check the phone for changes in the background.
    private val cacheJob: Job = viewModelScope.launch {
        val cached = withContext(Dispatchers.IO) { PdfCache.load(getApplication()) }
        if (cached.isNotEmpty() && pdfs.isEmpty()) {
            pdfs = cached
            scannedOnce = true
        }
    }

    /**
     * Rescans storage. Silent mode never shows a spinner when a list is already on screen.
     * Step 1: MediaStore index (fast). Step 2: full storage walk (slower) to catch missed files.
     */
    fun refresh(userRequested: Boolean = false) {
        if (scanJob?.isActive == true) {
            if (userRequested) loading = true
            return
        }
        if (userRequested) loading = true
        scanJob = viewModelScope.launch {
            cacheJob.join()
            if (pdfs.isEmpty()) loading = true
            val app = getApplication<Application>()
            val quick = withContext(Dispatchers.IO) { runCatching { PdfScanner.quickScan(app) }.getOrDefault(emptyList()) }
            if (quick.isNotEmpty()) {
                // Merge with what is shown so nothing "jumps away" before the full scan finishes
                val merged = LinkedHashMap<String, PdfFile>()
                pdfs.forEach { merged[it.path] = it }
                quick.forEach { merged[it.path] = it }
                updateList(merged.values.toList())
                scannedOnce = true
                if (!userRequested) loading = false
            }
            val full = withContext(Dispatchers.IO) { runCatching { PdfScanner.deepScan(app, quick) }.getOrDefault(quick) }
            updateList(full)
            scannedOnce = true
            loading = false
            lastScan = System.currentTimeMillis()
            withContext(Dispatchers.IO) { PdfCache.save(app, full) }
        }
    }

    /** Called when the app comes back to the screen: rescan quietly if the last scan is old. */
    fun refreshIfStale() {
        if (System.currentTimeMillis() - lastScan > 60_000L) refresh(userRequested = false)
    }

    private fun updateList(list: List<PdfFile>) {
        // Avoid redrawing the whole list when nothing changed
        if (list.size != pdfs.size || list.toSet() != pdfs.toSet()) pdfs = list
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

    // ---------- pre-computed lists (only recalculated when their inputs change) ----------

    private val folderById by derivedStateOf { folders.associateBy { it.id } }
    private val searchedSorted by derivedStateOf { filtered(pdfs) }

    val groupedList: List<Pair<String, List<PdfFile>>> by derivedStateOf { grouped() }
    val favoriteList: List<PdfFile> by derivedStateOf { filtered(pdfs.filter { it.path in favorites }) }
    val recentList: List<PdfFile> by derivedStateOf { recentPdfs() }
    val autoFolderList: List<Pair<String, Int>> by derivedStateOf { autoFolders() }
    private val folderCounts by derivedStateOf { pdfs.groupingBy { assignments[it.path] ?: "" }.eachCount() }

    private fun grouped(): List<Pair<String, List<PdfFile>>> {
        val items = searchedSorted
        return when (group) {
            GroupMode.NONE -> listOf("" to items)
            GroupMode.SOURCE -> items.groupBy { it.source }.toList()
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

    fun folderOf(path: String): PdfFolder? = assignments[path]?.let { folderById[it] }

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

    fun folderCount(id: String): Int = folderCounts[id] ?: 0

    fun pdfsInFolder(id: String): List<PdfFile> = filtered(pdfs.filter { assignments[it.path] == id })

    private fun autoFolders(): List<Pair<String, Int>> =
        pdfs.groupBy { it.source }
            .map { it.key to it.value.size }
            .sortedByDescending { it.second }

    fun pdfsInSource(name: String): List<PdfFile> = filtered(pdfs.filter { it.source == name })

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

    private fun recentPdfs(): List<PdfFile> {
        val byPath = pdfs.associateBy { it.path }
        return recent.entries.sortedByDescending { it.value }
            .mapNotNull { byPath[it.key] }
            .filter { matches(it) }
    }
}
