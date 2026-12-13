package com.dika.worldboxmodlauncher
import android.content.Context
import android.os.Build
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity data class Mod(@PrimaryKey val id: String, val name: String, val version: String, val author: String,
    val description: String, val gameVersions: String, val minAndroid: Int, val loader: String,
    val dependencies: String, val installed: Boolean = false, val added: Long = System.currentTimeMillis())
@Entity data class Profile(@PrimaryKey val name: String, val modIds: String = "")

@Dao interface Store {
    @Query("SELECT * FROM Mod ORDER BY added DESC") fun mods(): Flow<List<Mod>>
    @Query("SELECT * FROM Profile") fun profiles(): Flow<List<Profile>>
    @Query("SELECT * FROM Mod") suspend fun allMods(): List<Mod>
    @Query("SELECT * FROM Profile") suspend fun allProfiles(): List<Profile>
    @Upsert suspend fun save(m: Mod)
    @Upsert suspend fun save(p: Profile)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun restore(m: Mod)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun restore(p: Profile)
    @Delete suspend fun delete(m: Mod)
    @Delete suspend fun delete(p: Profile)
}
// Versi skema 1. Saat skema berubah, naikkan versi dan tambahkan Migration.
@Database(entities = [Mod::class, Profile::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun store(): Store
    companion object {
        @Volatile private var i: Db? = null
        fun get(c: Context) = i ?: synchronized(this) {
            i ?: Room.databaseBuilder(c.applicationContext, Db::class.java, "launcher.db").build().also { i = it }
        }
    }
}
fun String.csv() = split(",").map { it.trim() }.filter { it.isNotEmpty() }

fun compatibility(m: Mod, game: String?, loader: String, all: List<Mod>): String {
    val missing = m.dependencies.csv().filter { d -> all.none { it.name.equals(d, true) && it.installed } }
    return when {
        Build.VERSION.SDK_INT < m.minAndroid -> "Tidak kompatibel: butuh API ${m.minAndroid}"
        m.loader.isNotBlank() && !m.loader.equals(loader, true) -> "Dependensi kurang: loader ${m.loader}"
        missing.isNotEmpty() -> "Dependensi kurang: ${missing.joinToString()}"
        game == null || m.gameVersions.isBlank() -> "Tidak diketahui"
        game !in m.gameVersions.csv() -> "Versi game tidak didukung"
        else -> "Kompatibel (menurut metadata)"
    }
}
