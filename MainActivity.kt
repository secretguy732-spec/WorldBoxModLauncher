package com.dika.worldboxmodlauncher
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.*
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.*
import java.io.File
import java.util.zip.*

val android.content.Context.prefs by preferencesDataStore("prefs")
const val GAME = "com.mkarpenko.worldbox"
val ERAS = listOf("Primitive" to 50, "Ancient" to 150, "Medieval" to 300, "Industrial" to 600, "Modern" to 1000, "Advanced" to 2000)

class Vm(app: Application) : AndroidViewModel(app) {
    private val db = Db.get(app).store()
    val mods = db.mods().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val profiles = db.profiles().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val prefs = app.prefs.data.map { p -> p.asMap().entries.associate { it.key.name to it.value.toString() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    var message by mutableStateOf<String?>(null)
    private val dir = File(app.filesDir, "backups").apply { mkdirs() }
    var backups by mutableStateOf(list()); private set
    private fun list() = dir.listFiles()?.sortedByDescending { it.name } ?: emptyList()

    fun run(ok: String, block: suspend () -> Unit) = viewModelScope.launch {
        message = try { withContext(Dispatchers.IO) { block() }; ok }
        catch (e: Exception) { "Gagal: ${e.message}" }
        backups = list()
    }
    fun set(k: String, v: String) = run("Tersimpan") { put(k, v) }
    private suspend fun put(k: String, v: String) { getApplication<Application>().prefs.edit { it[stringPreferencesKey(k)] = v } }

    fun import(u: Uri) = run("Mod diimpor") {
        val c = getApplication<Application>(); val tmp = File(c.cacheDir, "import.zip")
        try {
            c.copyIn(u, tmp); val m = readMod(tmp)
            require(db.allMods().none { it.id == m.id }) { "Mod ${m.name} sudah ada" }
            tmp.copyTo(c.modFile(m.id), true); db.save(m)
        } finally { tmp.delete() }
    }
    fun toggle(m: Mod) = run(if (m.installed) "Mod dicopot" else "File mod disalin ke folder") {
        val c = getApplication<Application>()
        val tree = Uri.parse(requireNotNull(prefs.value["tree"]) { "Pilih folder mod di Setelan" })
        if (m.installed) { makeBackup(); c.uninstall(m, tree) } else c.install(m, tree)
        db.save(m.copy(installed = !m.installed))
    }
    fun remove(m: Mod) = run("Dihapus (backup otomatis dibuat)") {
        require(!m.installed) { "Copot dulu sebelum menghapus" }
        makeBackup(); getApplication<Application>().modFile(m.id).delete(); db.delete(m)
    }
    fun profile(p: Profile, delete: Boolean = false) = run("Profil diperbarui") { if (delete) db.delete(p) else db.save(p) }
    fun backup() = run("Backup dibuat") { makeBackup() }
    private suspend fun makeBackup() {
        val c = getApplication<Application>(); val mods = db.allMods()
        val state = JSONObject()
            .put("profiles", JSONArray(db.allProfiles().map { JSONObject().put("name", it.name).put("ids", it.modIds) }))
            .put("prefs", JSONObject(prefs.value.filterKeys { it != "tree" }))
        ZipOutputStream(File(dir, "backup-${System.currentTimeMillis()}.zip").outputStream()).use { z ->
            z.putNextEntry(ZipEntry("state.json")); z.write(state.toString().toByteArray())
            mods.forEach { z.putNextEntry(ZipEntry("mods/${it.id}.zip")); c.modFile(it.id).inputStream().use { i -> i.copyTo(z) } }
        }
    }
    /** Memulihkan data yang hilang saja; mod dan profil yang ada tidak ditimpa. */
    fun restore(f: File) = run("Backup dipulihkan") {
        val c = getApplication<Application>()
        walk(f) { n, z, e ->
            if (n == "state.json") runBlocking {
                val j = JSONObject(z.getInputStream(e).bufferedReader().readText())
                val p = j.getJSONArray("profiles")
                for (i in 0 until p.length()) db.restore(Profile(p.getJSONObject(i).getString("name"), p.getJSONObject(i).getString("ids")))
                val s = j.getJSONObject("prefs"); for (k in s.keys()) put(k, s.getString(k))
            } else if (n.startsWith("mods/")) {
                val tmp = File(c.cacheDir, "restore.zip")
                z.getInputStream(e).use { i -> tmp.outputStream().use { i.copyTo(it) } }
                val m = readMod(tmp)
                if (!c.modFile(m.id).exists()) tmp.copyTo(c.modFile(m.id))
                runBlocking { db.restore(m) }; tmp.delete()
            }
        }
    }
    fun importBackup(u: Uri) = run("Backup diimpor") {
        val f = File(dir, "backup-${System.currentTimeMillis()}-impor.zip")
        try {
            getApplication<Application>().copyIn(u, f)
            var ok = false; walk(f) { n, _, _ -> if (n == "state.json") ok = true }
            require(ok) { "Bukan file backup" }
        } catch (e: Exception) { f.delete(); throw e }
    }
    fun delete(f: File) = run("Backup dihapus") { f.delete() }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setContent {
            MaterialTheme(darkColorScheme(primary = Color(0xFF5B8CFF), onPrimary = Color(0xFF07101F),
                background = Color(0xFF0B0D11), surface = Color(0xFF0B0D11), surfaceVariant = Color(0xFF151922))) { App() }
        }
    }
}

@Composable fun Item(title: String, sub: String, actions: @Composable RowScope.() -> Unit = {}) =
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(sub, style = MaterialTheme.typography.bodySmall, color = Color(0xFF9AA3B2))
        Row(content = actions)
        HorizontalDivider()
    }
@Composable fun Act(t: String, f: () -> Unit) = TextButton(f) { Text(t) }
@Composable fun Field(label: String, value: String, save: (String) -> Unit) {
    var t by remember(value) { mutableStateOf(value) }
    OutlinedTextField(t, { t = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        trailingIcon = { Act("Simpan") { save(t.trim()) } })
}

@Composable fun App(vm: Vm = viewModel()) {
    val c = androidx.compose.ui.platform.LocalContext.current
    val mods by vm.mods.collectAsState(); val profiles by vm.profiles.collectAsState(); val p by vm.prefs.collectAsState()
    var tab by remember { mutableStateOf("Home") }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var export by remember { mutableStateOf<File?>(null) }
    val game = remember { runCatching { c.packageManager.getPackageInfo(GAME, 0) }.getOrNull() }
    val loader = p["loader"] ?: ""
    val pickMod = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::import) }
    val pickBackup = rememberLauncherForActivityResult(OpenDocument()) { it?.let(vm::importBackup) }
    val save = rememberLauncherForActivityResult(CreateDocument("application/zip")) { u ->
        val f = export; if (u != null && f != null) vm.run("Diekspor") { c.copyOut(f, u) }
    }
    val saveCfg = rememberLauncherForActivityResult(CreateDocument("application/json")) { u ->
        if (u != null) vm.run("Konfigurasi diekspor. Belum diterapkan ke game.") {
            val j = JSONObject()
            ERAS.forEach { (n, age) -> j.put(n, JSONObject().put("years", p["$n.years"] ?: "$age")
                .put("population", p["$n.pop"] ?: "0").put("stability", p["$n.stab"] ?: "0")) }
            listOf("decline", "technology", "auto").forEach { j.put(it, p[it] == "true") }
            c.contentResolver.openOutputStream(u, "wt")!!.use { it.write(j.toString(2).toByteArray()) }
        }
    }
    val pickTree = rememberLauncherForActivityResult(OpenDocumentTree()) { u ->
        if (u != null) {
            c.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            vm.set("tree", u.toString())
        }
    }
    val tabs = listOf("Home", "Mods", "Loader", "Profil", "Era", "Backup", "Setelan")
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Scaffold { pad ->
        Row(Modifier.padding(pad)) {
            if (wide) NavigationRail { tabs.forEach { NavigationRailItem(tab == it, { tab = it }, { Text(it.take(1)) }, label = { Text(it) }) } }
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                if (!wide) ScrollableTabRow(tabs.indexOf(tab), edgePadding = 0.dp) { tabs.forEach { Tab(tab == it, { tab = it }, text = { Text(it) }) } }
                vm.message?.let { Row(verticalAlignment = Alignment.CenterVertically) { Text(it, Modifier.weight(1f)); Act("Tutup") { vm.message = null } } }
                LazyColumn(Modifier.fillMaxSize()) {
                    when (tab) {
                        "Home" -> item {
                            Item("WorldBox", game?.let { "Terpasang, versi ${it.versionName}" } ?: "Tidak terpasang")
                            Item("Mod", "${mods.size} di library, ${mods.count { it.installed }} tersalin ke folder. Status aktif di game tidak bisa dideteksi.")
                            Item("Mod terbaru", mods.firstOrNull()?.name ?: "Belum ada")
                            Item("Loader", if (loader.isBlank()) "Belum diatur" else "$loader (dicatat manual)")
                            Item("Penyimpanan", "${c.filesDir.usableSpace / 1_000_000_000} GB kosong")
                            Button({
                                val i = c.packageManager.getLaunchIntentForPackage(GAME)
                                if (i == null) { vm.message = "WorldBox belum terpasang" } else { runCatching { c.startActivity(i) }.onFailure { vm.message = "Gagal membuka: ${it.message}" } }
                            }) { Text("Buka WorldBox") }
                        }
                        "Mods" -> {
                            item { Button({ pickMod.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text("Impor mod (.zip)") } }
                            if (mods.isEmpty()) item { Text("Library kosong. Impor ZIP yang berisi mod.json.") }
                            items(mods) { m ->
                                Item("${m.name} ${m.version}", "${m.author}\n${m.description}\nGame: ${m.gameVersions.ifBlank { "?" }} | Android API ${m.minAndroid}+ | Loader: ${m.loader.ifBlank { "?" }}\n${if (m.installed) "Tersalin" else "Belum dipasang"} | ${compatibility(m, game?.versionName, loader, mods)}") {
                                    Act(if (m.installed) "Copot" else "Pasang") { if (m.installed) { confirm = "Copot ${m.name}?" to { vm.toggle(m); Unit } } else { vm.toggle(m) } }
                                    Act("Ekspor") { export = c.modFile(m.id); save.launch("${m.id}.zip") }
                                    Act("Hapus") { confirm = "Hapus ${m.name} dari library?" to { vm.remove(m); Unit } }
                                }
                            }
                        }
                        "Loader" -> item {
                            Text("Loader tidak bisa dideteksi otomatis. Catat yang kamu pakai; kompatibilitasnya belum terverifikasi.")
                            listOf("NeoModLoader", "LemonLoader", "Lainnya").forEach { n -> Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(loader == n, { vm.set("loader", n) }); Text(n) } }
                            Act("Hapus pilihan") { vm.set("loader", "") }
                            Field("Versi loader", p["loaderVer"] ?: "") { vm.set("loaderVer", it) }
                            Field("Link dokumentasi (https)", p["doc"] ?: "") { vm.set("doc", it) }
                            Act("Buka dokumentasi") {
                                val u = p["doc"] ?: ""
                                if (u.startsWith("https://")) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } } else { vm.message = "Isi link https dulu" }
                            }
                        }
                        "Profil" -> {
                            item { Text("Profil hanya daftar mod, tidak mengaktifkan atau mematikan mod di game."); Field("Nama profil baru", "") { n -> if (n.isNotBlank() && profiles.none { it.name == n }) { vm.profile(Profile(n)) } else { vm.message = "Nama kosong atau sudah ada" } } }
                            items(profiles) { pr ->
                                Item(pr.name, "${pr.modIds.csv().size} mod dipilih") { Act("Hapus") { confirm = "Hapus profil ${pr.name}?" to { vm.profile(pr, true); Unit } } }
                                mods.forEach { m -> val ids = pr.modIds.csv(); Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(m.id in ids, { on -> vm.profile(pr.copy(modIds = (if (on) ids + m.id else ids - m.id).joinToString(","))) }); Text(m.name) } }
                            }
                        }
                        "Era" -> {
                            item { Text("Civilization Evolution. Disimpan lokal; format ekspor masih draf sampai cocok dengan mod aslinya.") }
                            items(ERAS) { (n, age) ->
                                Text(n, style = MaterialTheme.typography.titleMedium)
                                listOf(Triple("years", "Usia (tahun)", "$age"), Triple("pop", "Populasi minimum", "0"), Triple("stab", "Stabilitas minimum", "0")).forEach { (k, l, d) ->
                                    Field(l, p["$n.$k"] ?: d) { if (it.toIntOrNull()?.let { v -> v >= 0 } == true) { vm.set("$n.$k", it) } else { vm.message = "Masukkan angka" } }
                                }
                            }
                            item {
                                listOf("decline" to "Kemunduran peradaban", "technology" to "Perkembangan teknologi", "auto" to "Progres otomatis").forEach { (k, l) ->
                                    Row(verticalAlignment = Alignment.CenterVertically) { Switch(p[k] == "true", { vm.set(k, "$it") }); Text("  $l") } }
                                Button({ saveCfg.launch("civilization_evolution.json") }) { Text("Ekspor konfigurasi") }
                            }
                        }
                        "Backup" -> {
                            item { Row { Act("Buat backup") { vm.backup() }; Act("Impor backup") { pickBackup.launch(arrayOf("application/zip", "application/octet-stream")) } } }
                            items(vm.backups) { f -> Item(f.name, "${f.length() / 1024} KB") {
                                Act("Pulihkan") { vm.restore(f) }; Act("Ekspor") { export = f; save.launch(f.name) }
                                Act("Hapus") { confirm = "Hapus ${f.name}?" to { vm.delete(f); Unit } } } }
                        }
                        else -> item {
                            Item("Folder mod", p["tree"]?.let { Uri.decode(it).substringAfterLast(':') } ?: "Belum dipilih") { Act("Pilih folder") { pickTree.launch(null) } }
                            Text("Android 11+ memblokir Android/data. Pilih folder lain, lalu pindahkan isinya manual ke folder loader.")
                        }
                    }
                }
            }
        }
    }
    confirm?.let { (text, yes) -> AlertDialog({ confirm = null }, { Act("Ya") { yes(); confirm = null } },
        dismissButton = { Act("Batal") { confirm = null } }, text = { Text(text) }) }
}
