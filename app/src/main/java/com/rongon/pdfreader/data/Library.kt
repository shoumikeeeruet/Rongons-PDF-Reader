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
)

/** A folder created by the user inside the app (virtual: files are not moved on disk). */
data class PdfFolder(
    val id: String,
    val name: String,
    val color: Long,
    val created: Long,
)

/** Finds every PDF on the phone using MediaStore plus a full storage walk. */
object PdfScanner {

    fun scan(context: Context): List<PdfFile> {
        val found = LinkedHashMap<String, PdfFile>()
        queryMediaStore(context, found)
        try {
            walk(Environment.getExternalStorageDirectory(), found, 0)
        } catch (_: Exception) {
        }
        // Removable storage such as SD cards
        try {
            context.getExternalFilesDirs(null).drop(1).filterNotNull().forEach { appDir ->
                val root = appDir.path.substringBefore("/Android/")
                walk(File(root), found, 0)
            }
        } catch (_: Exception) {
        }
        return found.values.toList()
    }

    private fun queryMediaStore(context: Context, out: MutableMap<String, PdfFile>) {
        try {
            val uri = MediaStore.Files.getContentUri("external")
            val dataCol = MediaStore.Files.FileColumns.DATA
            val selection = "${MediaStore.Files.FileColumns.MIME_TYPE} = ? OR $dataCol LIKE ?"
            val args = arrayOf("application/pdf", "%.pdf")
            context.contentResolver.query(uri, arrayOf(dataCol), selection, args, null)?.use { cursor ->
                val idx = cursor.getColumnIndexOrThrow(dataCol)
                while (cursor.moveToNext()) {
                    val path = cursor.getString(idx) ?: continue
                    if (out.containsKey(path)) continue
                    val file = File(path)
                    if (file.isFile && file.canRead()) {
                        out[path] = PdfFile(path, file.name, file.length(), file.lastModified())
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun walk(dir: File, out: MutableMap<String, PdfFile>, depth: Int) {
        if (depth > 12) return
        val children = dir.listFiles() ?: return
        for (f in children) {
            val name = f.name
            if (name.startsWith(".") || name == "LOST.DIR") continue
            if (f.isDirectory) {
                walk(f, out, depth + 1)
            } else if (name.endsWith(".pdf", ignoreCase = true)) {
                val path = f.absolutePath
                if (!out.containsKey(path)) {
                    out[path] = PdfFile(path, name, f.length(), f.lastModified())
                }
            }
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
