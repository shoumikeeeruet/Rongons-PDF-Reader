package com.rongon.pdfreader.data

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A PDF file found on the phone. The absolute path is its identity. */
data class PdfFile(
    val path: String,
    val name: String,
    val size: Long,
    val modified: Long,
) {
    /** Friendly source name (WhatsApp, Downloads...). Computed once, not on every redraw. */
    val source: String = Sources.of(path)
}

/** A folder created by the user inside the app (virtual: files are not moved on disk). */
data class PdfFolder(
    val id: String,
    val name: String,
    val color: Long,
    val created: Long,
)

/**
 * Finds every PDF on the phone.
 * quickScan() uses the MediaStore index (very fast, well under a second).
 * deepScan() walks the whole storage to catch files the index missed (slower, runs in background).
 */
object PdfScanner {

    fun quickScan(context: Context): List<PdfFile> {
        val out = LinkedHashMap<String, PdfFile>()
        try {
            val uri = MediaStore.Files.getContentUri("external")
            val dataCol = MediaStore.Files.FileColumns.DATA
            val sizeCol = MediaStore.Files.FileColumns.SIZE
            val dateCol = MediaStore.Files.FileColumns.DATE_MODIFIED
            val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR $dataCol LIKE ?"
            val args = arrayOf("application/pdf", "%.pdf")
            context.contentResolver.query(uri, arrayOf(dataCol, sizeCol, dateCol), selection, args, null)?.use { c ->
                val iData = c.getColumnIndexOrThrow(dataCol)
                val iSize = c.getColumnIndexOrThrow(sizeCol)
                val iDate = c.getColumnIndexOrThrow(dateCol)
                while (c.moveToNext()) {
                    val path = c.getString(iData) ?: continue
                    if (out.containsKey(path)) continue
                    val name = path.substringAfterLast('/')
                    out[path] = PdfFile(path, name, c.getLong(iSize), c.getLong(iDate) * 1000L)
                }
            }
        } catch (_: Exception) {
        }
        return out.values.toList()
    }

    fun deepScan(context: Context, known: Collection<PdfFile>): List<PdfFile> {
        val found = LinkedHashMap<String, PdfFile>()
        try {
            walk(Environment.getExternalStorageDirectory(), found, 0)
        } catch (_: Exception) {
        }
        // Removable storage such as SD cards
        try {
            context.getExternalFilesDirs(null).drop(1).filterNotNull().forEach { appDir ->
                walk(File(appDir.path.substringBefore("/Android/")), found, 0)
            }
        } catch (_: Exception) {
        }
        // Keep index entries that still exist but were not reached by the walk
        known.forEach { if (!found.containsKey(it.path) && File(it.path).isFile) found[it.path] = it }
        return found.values.toList()
    }

    private fun walk(dir: File, out: MutableMap<String, PdfFile>, depth: Int) {
        if (depth > 12) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            val name = f.name
            if (name.startsWith(".") || name == "LOST.DIR") continue
            if (name.endsWith(".pdf", ignoreCase = true)) {
                if (f.isFile) out[f.absolutePath] = PdfFile(f.absolutePath, name, f.length(), f.lastModified())
            } else if (f.isDirectory) {
                walk(f, out, depth + 1)
            }
        }
    }
}

/** Saves the last scan result so the list appears instantly next time the app opens. */
object PdfCache {
    private fun file(context: Context) = File(context.filesDir, "pdf_cache.json")

    fun load(context: Context): List<PdfFile> = try {
        val f = file(context)
        if (!f.exists()) emptyList() else {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONArray(i)
                PdfFile(o.getString(0), o.getString(1), o.getLong(2), o.getLong(3))
            }
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun save(context: Context, list: List<PdfFile>) {
        try {
            val arr = JSONArray()
            list.forEach { arr.put(JSONArray().put(it.path).put(it.name).put(it.size).put(it.modified)) }
            val tmp = File(context.filesDir, "pdf_cache.tmp")
            tmp.writeText(arr.toString())
            tmp.renameTo(file(context))
        } catch (_: Exception) {
        }
    }
}

/** Works out a friendly "source" name used for auto-arranging. */
object Sources {
    fun of(path: String): String {
        val p = path.lowercase()
        return when {
            "whatsapp" in p -> "WhatsApp"
            "telegram" in p -> "Telegram"
            "messenger" in p -> "Messenger"
            "bluetooth" in p -> "Bluetooth"
            "/download" in p -> "Downloads"
            "/documents" in p -> "Documents"
            "/dcim" in p || "/pictures" in p -> "Pictures"
            else -> File(path).parentFile?.name
                ?.takeIf { it.isNotBlank() && it != "0" }
                ?: "Internal storage"
        }
    }
}

/** Saves folders, folder assignments, favourites, recent files and settings. */
class LibraryStore(context: Context) {
    private val prefs = context.getSharedPreferences("rongon_library", Context.MODE_PRIVATE)

    private fun readObject(key: String): JSONObject =
        try { JSONObject(prefs.getString(key, null) ?: "{}") } catch (_: Exception) { JSONObject() }

    private fun readArray(key: String): JSONArray =
        try { JSONArray(prefs.getString(key, null) ?: "[]") } catch (_: Exception) { JSONArray() }

    fun folders(): List<PdfFolder> {
        val arr = readArray("folders")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PdfFolder(
                id = o.getString("id"),
                name = o.getString("name"),
                color = o.optLong("color", 0xFF1E88E5),
                created = o.optLong("created", 0L),
            )
        }
    }

    fun saveFolders(list: List<PdfFolder>) {
        val arr = JSONArray()
        list.forEach { f ->
            arr.put(
                JSONObject()
                    .put("id", f.id)
                    .put("name", f.name)
                    .put("color", f.color)
                    .put("created", f.created)
            )
        }
        prefs.edit().putString("folders", arr.toString()).apply()
    }

    fun assignments(): Map<String, String> {
        val o = readObject("assignments")
        return o.keys().asSequence().associateWith { o.getString(it) }
    }

    fun saveAssignments(map: Map<String, String>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("assignments", o.toString()).apply()
    }

    fun favorites(): Set<String> {
        val a = readArray("favorites")
        return (0 until a.length()).map { a.getString(it) }.toSet()
    }

    fun saveFavorites(set: Set<String>) {
        prefs.edit().putString("favorites", JSONArray(set.toList()).toString()).apply()
    }

    fun recent(): Map<String, Long> {
        val o = readObject("recent")
        return o.keys().asSequence().associateWith { o.getLong(it) }
    }

    fun saveRecent(map: Map<String, Long>) {
        val o = JSONObject()
        map.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("recent", o.toString()).apply()
    }

    var sort: String
        get() = prefs.getString("sort", "DATE") ?: "DATE"
        set(value) = prefs.edit().putString("sort", value).apply()

    var ascending: Boolean
        get() = prefs.getBoolean("ascending", false)
        set(value) = prefs.edit().putBoolean("ascending", value).apply()

    var group: String
        get() = prefs.getString("group", "SOURCE") ?: "SOURCE"
        set(value) = prefs.edit().putString("group", value).apply()
}
