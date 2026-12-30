package app.letsdive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.letsdive.core.skills.AppAdapter
import app.letsdive.core.skills.BuiltInSkills
import app.letsdive.core.skills.DriftDetector
import app.letsdive.core.skills.SkillDefinition
import app.letsdive.core.skills.SkillPack
import app.letsdive.core.skills.SkillTrust
import kotlinx.coroutines.flow.Flow

/** Room v7 additive: skills + app_adapters (Phase 8). */
@Entity(tableName = "skills")
data class SkillEntity(
    @PrimaryKey val id: String,
    val encoded: String,
    val trust: String,
    val updatedAtMillis: Long,
)

@Entity(tableName = "app_adapters")
data class AdapterEntity(
    @PrimaryKey val packageName: String,
    val label: String,
    val capabilitiesEncoded: String,
    val selectorsEncoded: String,
    val lastVerifiedAtMillis: Long,
    val selectorHits: Int,
    val selectorMisses: Int,
    val stale: Boolean,
    val notes: String,
)

@Dao
interface SkillDao {
    @Query("SELECT * FROM skills ORDER BY updatedAtMillis DESC")
    fun observeSkills(): Flow<List<SkillEntity>>
    @Query("SELECT * FROM skills")
    suspend fun allSkills(): List<SkillEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSkill(s: SkillEntity)
    @Query("DELETE FROM skills WHERE id = :id")
    suspend fun deleteSkill(id: String)
    @Query("SELECT * FROM app_adapters ORDER BY label ASC")
    fun observeAdapters(): Flow<List<AdapterEntity>>
    @Query("SELECT * FROM app_adapters WHERE packageName = :pkg")
    suspend fun adapter(pkg: String): AdapterEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAdapter(a: AdapterEntity)
    @Update suspend fun updateAdapter(a: AdapterEntity)
}

fun SkillEntity.toDomain(): SkillDefinition? =
    runCatching { SkillPack.decode(encoded) }.getOrNull()

fun AdapterEntity.toDomain() = AppAdapter(
    packageName, label,
    if (capabilitiesEncoded.isEmpty()) emptyList() else capabilitiesEncoded.split(","),
    if (selectorsEncoded.isEmpty()) emptyList() else selectorsEncoded.split("\n"),
    lastVerifiedAtMillis, selectorHits, selectorMisses, stale, notes,
)

fun AppAdapter.toEntity() = AdapterEntity(
    packageName, label, capabilities.joinToString(","), knownSelectors.joinToString("\n"),
    lastVerifiedAtMillis, selectorHits, selectorMisses, stale, notes,
)

class SkillRepository(private val dao: SkillDao) {
    fun observeSkills(): Flow<List<SkillEntity>> = dao.observeSkills()
    fun observeAdapters(): Flow<List<AdapterEntity>> = dao.observeAdapters()

    suspend fun ensureBuiltIns() {
        val existing = dao.allSkills().map { it.id }.toSet()
        val now = System.currentTimeMillis()
        BuiltInSkills.all.filter { it.id !in existing }.forEach { save(it, now) }
    }

    suspend fun save(s: SkillDefinition, now: Long = System.currentTimeMillis()) {
        dao.upsertSkill(SkillEntity(s.id, SkillPack.encode(s), s.trust.name, now))
    }

    suspend fun all(): List<SkillDefinition> {
        ensureBuiltIns()
        return dao.allSkills().mapNotNull { it.toDomain() }
    }

    /**
     * Imported skills always land QUARANTINED, and an imported id can
     * never overwrite a built-in skill (id collision gets a suffix).
     */
    suspend fun saveImported(s: SkillDefinition) {
        val builtInIds = BuiltInSkills.all.map { it.id }.toSet()
        val safe = if (s.id in builtInIds) {
            s.copy(id = s.id + ".imported")
        } else s
        save(safe.copy(trust = SkillTrust.QUARANTINED))
    }

    suspend fun setTrust(s: SkillDefinition, trust: SkillTrust) = save(s.copy(trust = trust))
    suspend fun delete(id: String) = dao.deleteSkill(id)

    /** Import: checksum-verified, always quarantined (enforced in SkillPack). */
    suspend fun importPack(text: String): Result<Int> = runCatching {
        val skills = SkillPack.import(text).getOrThrow()
        skills.forEach { saveImported(it) }
        skills.size
    }

    suspend fun exportPack(): String = SkillPack.export(all())

    suspend fun recordSelectorOutcome(pkg: String, label: String, hit: Boolean) {
        if (pkg.isBlank() || pkg == "app.letsdive") return
        val now = System.currentTimeMillis()
        val current = dao.adapter(pkg)?.toDomain() ?: AppAdapter(pkg, label.ifBlank { pkg })
        val updated = DriftDetector.record(current, hit, now)
        dao.upsertAdapter(updated.toEntity())
        if (updated.stale) {
            // Mark dependent usable skills stale — never silently control via drifted UI.
            val staleIds = DriftDetector.staleSkills(all(), listOf(updated))
            all().filter { it.id in staleIds }.forEach { save(it.copy(trust = SkillTrust.STALE)) }
        }
    }

    suspend fun revalidateAdapter(a: AppAdapter) {
        dao.upsertAdapter(DriftDetector.revalidate(a, System.currentTimeMillis()).toEntity())
    }
}

val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `skills` (`id` TEXT NOT NULL, " +
                "`encoded` TEXT NOT NULL, `trust` TEXT NOT NULL, " +
                "`updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `app_adapters` (`packageName` TEXT NOT NULL, " +
                "`label` TEXT NOT NULL, `capabilitiesEncoded` TEXT NOT NULL, " +
                "`selectorsEncoded` TEXT NOT NULL, `lastVerifiedAtMillis` INTEGER NOT NULL, " +
                "`selectorHits` INTEGER NOT NULL, `selectorMisses` INTEGER NOT NULL, " +
                "`stale` INTEGER NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`packageName`))",
        )
    }
}
