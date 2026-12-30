package app.letsdive.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import app.letsdive.core.provider.ProviderHealth
import app.letsdive.core.provider.QuotaMath
import kotlinx.coroutines.flow.Flow

/**
 * Phase 5 quota ledger + provider health (spec §7.4 QuotaLedger, §8.3).
 * Rows record counts and outcomes only — no prompt text, no response text,
 * no API key, ever. Token numbers are provider-reported when the response
 * carried usage, otherwise a labelled local estimate ([tokensEstimated]).
 */
@Entity(
    tableName = "quota_ledger",
    indices = [Index(value = ["providerId", "epochDay"])],
)
data class QuotaLedgerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: String,
    val modelId: String,
    val epochDay: Long,
    val outcome: String, // SUCCESS / FAILURE kind / BLOCKED_LOCALLY
    val inputTokens: Int,
    val outputTokens: Int,
    val tokensEstimated: Boolean,
    val latencyMs: Long?,
    val createdAtMillis: Long,
)

@Entity(tableName = "provider_health")
data class ProviderHealthEntity(
    @PrimaryKey val providerId: String,
    val lastCheckMillis: Long?,
    val lastSuccessMillis: Long?,
    val lastLatencyMs: Long?,
    val consecutiveFailures: Int,
    val cooldownUntilMillis: Long,
    val lastErrorKind: String?,
    /** v1.5.1 learned limits (additive, nullable). */
    val learnedRpm: Int? = null,
    val learnedRpd: Int? = null,
    val limitResetAtMillis: Long? = null,
    val remainingRequests: Int? = null,
)

@Dao
interface ProviderDao {
    @Insert
    suspend fun insertLedger(entry: QuotaLedgerEntity)

    @Query(
        "SELECT COUNT(*) FROM quota_ledger WHERE providerId = :providerId " +
            "AND epochDay = :epochDay AND outcome != 'BLOCKED_LOCALLY'",
    )
    suspend fun requestsOnDay(providerId: String, epochDay: Long): Int

    @Query(
        "SELECT * FROM quota_ledger WHERE providerId = :providerId AND epochDay = :epochDay " +
            "ORDER BY createdAtMillis DESC",
    )
    fun observeDay(providerId: String, epochDay: Long): Flow<List<QuotaLedgerEntity>>

    @Query("DELETE FROM quota_ledger WHERE epochDay < :keepFromDay")
    suspend fun pruneLedger(keepFromDay: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHealth(health: ProviderHealthEntity)

    @Query("SELECT * FROM provider_health WHERE providerId = :providerId")
    suspend fun health(providerId: String): ProviderHealthEntity?

    @Query("SELECT * FROM provider_health")
    fun observeHealth(): Flow<List<ProviderHealthEntity>>
}

class ProviderRepository(private val dao: ProviderDao) {

    suspend fun requestsToday(providerId: String, nowMillis: Long): Int =
        dao.requestsOnDay(providerId, QuotaMath.epochDay(nowMillis))

    fun observeToday(providerId: String, nowMillis: Long): Flow<List<QuotaLedgerEntity>> =
        dao.observeDay(providerId, QuotaMath.epochDay(nowMillis))

    suspend fun record(entry: QuotaLedgerEntity) {
        dao.insertLedger(entry)
        // Keep ~90 days of ledger; counts only, tiny rows.
        dao.pruneLedger(entry.epochDay - 90)
    }

    suspend fun health(providerId: String): ProviderHealth =
        dao.health(providerId)?.toDomain() ?: ProviderHealth(providerId)

    fun observeHealth(): Flow<List<ProviderHealthEntity>> = dao.observeHealth()

    suspend fun saveHealth(health: ProviderHealth) {
        dao.upsertHealth(
            ProviderHealthEntity(
                providerId = health.providerId,
                lastCheckMillis = health.lastCheckMillis,
                lastSuccessMillis = health.lastSuccessMillis,
                lastLatencyMs = health.lastLatencyMs,
                consecutiveFailures = health.consecutiveFailures,
                cooldownUntilMillis = health.cooldownUntilMillis,
                lastErrorKind = health.lastErrorKind,
                learnedRpm = health.learnedRpm,
                learnedRpd = health.learnedRpd,
                limitResetAtMillis = health.limitResetAtMillis,
                remainingRequests = health.remainingRequests,
            ),
        )
    }
}

fun ProviderHealthEntity.toDomain(): ProviderHealth = ProviderHealth(
    providerId = providerId,
    lastCheckMillis = lastCheckMillis,
    lastSuccessMillis = lastSuccessMillis,
    lastLatencyMs = lastLatencyMs,
    consecutiveFailures = consecutiveFailures,
    cooldownUntilMillis = cooldownUntilMillis,
    lastErrorKind = lastErrorKind,
    learnedRpm = learnedRpm,
    learnedRpd = learnedRpd,
    limitResetAtMillis = limitResetAtMillis,
    remainingRequests = remainingRequests,
)

/** v3 -> v4 (+ quota_ledger, provider_health). Additive only. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `quota_ledger` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `providerId` TEXT NOT NULL,
                `modelId` TEXT NOT NULL,
                `epochDay` INTEGER NOT NULL,
                `outcome` TEXT NOT NULL,
                `inputTokens` INTEGER NOT NULL,
                `outputTokens` INTEGER NOT NULL,
                `tokensEstimated` INTEGER NOT NULL,
                `latencyMs` INTEGER,
                `createdAtMillis` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_quota_ledger_providerId_epochDay` " +
                "ON `quota_ledger` (`providerId`, `epochDay`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `provider_health` (
                `providerId` TEXT NOT NULL,
                `lastCheckMillis` INTEGER,
                `lastSuccessMillis` INTEGER,
                `lastLatencyMs` INTEGER,
                `consecutiveFailures` INTEGER NOT NULL,
                `cooldownUntilMillis` INTEGER NOT NULL,
                `lastErrorKind` TEXT,
                PRIMARY KEY(`providerId`)
            )
            """.trimIndent(),
        )
    }
}
