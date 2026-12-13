package com.dika.worldboxmodlauncher
import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.json.JSONObject
import java.io.File
import java.util.zip.*

const val LIMIT = 500L * 1024 * 1024

/** Baca semua entri ZIP; tolak path traversal dan ukuran berlebihan. */
fun walk(f: File, block: (String, ZipFile, ZipEntry) -> Unit) = ZipFile(f).use { z ->
    var total = 0L
    for (e in z.entries()) {
        val n = e.name.replace('\\', '/')
        require(!n.startsWith("/") && n.split("/").none { it == ".." }) { "Path berbahaya: $n" }
        total += e.size.coerceAtLeast(0); require(total <= LIMIT) { "ZIP terlalu besar" }
        if (!e.isDirectory) block(n, z, e)
    }
}
fun Context.copyIn(uri: Uri, to: File) = contentResolver.openInputStream(uri)!!.use { i ->
    to.outputStream().use { o ->
        val b = ByteArray(65536); var total = 0L
        while (true) { val n = i.read(b); if (n < 0) break; total += n; require(total <= LIMIT) { "File terlalu besar" }; o.write(b, 0, n) }
    }
}
fun Context.copyOut(from: File, uri: Uri) = contentResolver.openOutputStream(uri, "wt")!!.use { o -> from.inputStream().use { it.copyTo(o) }; Unit }
fun Context.modFile(id: String) = File(filesDir, "mods").apply { mkdirs() }.resolve("$id.zip")

fun readMod(f: File): Mod {
    var meta: String? = null
    walk(f) { n, z, e ->
        if (n.substringAfterLast('/') == "mod.json" && n.count { it == '/' } <= 1) {
            require(e.size in 1..100_000) { "mod.json tidak wajar" }
            meta = z.getInputStream(e).bufferedReader().readText()
        }
    }
    val j = JSONObject(requireNotNull(meta) { "Bukan paket mod: mod.json tidak ada" })
    fun list(k: String) = j.optJSONArray(k)?.let { a -> (0 until a.length()).joinToString(",") { a.getString(it) } } ?: ""
    val name = j.optString("name").trim(); require(name.isNotEmpty()) { "mod.json tanpa name" }
    return Mod(name.lowercase().replace(Regex("[^a-z0-9]+"), "_"), name, j.optString("version", "?"),
        j.optString("author", "?"), j.optString("description"), list("gameVersions"),
        j.optInt("minAndroid", 29), j.optString("loader"), list("dependencies"))
}

fun Context.install(m: Mod, tree: Uri) {
    val root = requireNotNull(DocumentFile.fromTreeUri(this, tree)) { "Folder tidak bisa diakses" }
    require(root.findFile(m.id) == null) { "Folder ${m.id} sudah ada, tidak ditimpa" }
    val dir = requireNotNull(root.createDirectory(m.id)) { "Gagal membuat folder" }
    try {
        walk(modFile(m.id)) { n, z, e ->
            val parts = n.split("/")
            var d = dir
            parts.dropLast(1).forEach { p -> d = d.findFile(p) ?: d.createDirectory(p)!! }
            val out = d.createFile("application/octet-stream", parts.last())!!
            contentResolver.openOutputStream(out.uri)!!.use { o -> z.getInputStream(e).use { it.copyTo(o) } }
        }
    } catch (x: Exception) { dir.delete(); throw x }
}
fun Context.uninstall(m: Mod, tree: Uri) {
    val dir = DocumentFile.fromTreeUri(this, tree)?.findFile(m.id)
    require(dir != null && dir.delete()) { "Folder mod tidak ditemukan / gagal dihapus. Cek folder mod." }
}
