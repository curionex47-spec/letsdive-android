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
import app.letsdive.core.observation.MetricAggregate
import app.letsdive.core.observation.MetricsAggregator
import app.letsdive.core.observation.ScreenPattern
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Phase 4 local metrics + validated screen patterns (spec §5.3, §14.3).
 * Metrics store bounded raw samples so P50/P95 are computed from real
 * measurements; nothing is seeded or invented. Patterns store selector
 * keys and bounds only — never screen text or frame contents.
 */
@Entity(tableName = "metric_samples", indices = [Index(value = ["metric", "recordedAtMillis"])])
data class MetricSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val metric: String,
    val valueMs: Long,
    val recordedAtMillis: Long,
)

@Entity(tableName = "screen_patterns")
data class ScreenPatternEntity(
    @PrimaryKey val signature: String,
    val packageName: String,
    val windowTitle: String?,
    val selectorKey: String,
    val boundsLeft: Int, val boundsTop: Int, val boundsRight: Int, val boundsBottom: Int,
    val validatedAtMillis: Long,
    val hitCount: Int,
)

@Dao
interface ObservationDao {
    @Insert
    suspend fun insertSample(sample: MetricSampleEntity)

    @Query("SELECT * FROM metric_samples WHERE metric = :metric ORDER BY recordedAtMillis ASC")
    fun observeSamples(metric: String): Flow<List<MetricSampleEntity>>

    @Query("SELECT DISTINCT metric FROM metric_samples")
    fun observeMetricNames(): Flow<List<String>>

    @Query(
        "DELETE FROM metric_samples WHERE metric = :metric AND id NOT IN " +
            "(SELECT id FROM metric_samples WHERE metric = :metric ORDER BY recordedAtMillis DESC LIMIT :keep)",
    )
    suspend fun pruneSamples(metric: String, keep: Int)

    @Query("DELETE FROM metric_samples")
    suspend fun clearSamples()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPattern(pattern: ScreenPatternEntity)

    @Query("SELECT * FROM screen_patterns ORDER BY validatedAtMillis DESC")
    fun observePatterns(): Flow<List<ScreenPatternEntity>>

    @Query("DELETE FROM screen_patterns WHERE packageName != :packageName OR IFNULL(windowTitle,'') != IFNULL(:windowTitle,'')")
    suspend fun invalidatePatternsExcept(packageName: String, windowTitle: String?)

    @Query("DELETE FROM screen_patterns")
    suspend fun clearPatterns()
}

class ObservationRepository(private val dao: ObservationDao) {

    /** Record one real measurement; negative durations are rejected. */
    suspend fun record(metric: String, valueMs: Long, nowMillis: Long = System.currentTimeMillis()) {
        if (valueMs < 0) return
        dao.insertSample(MetricSampleEntity(metric = metric, valueMs = valueMs, recordedAtMillis = nowMillis))
        dao.pruneSamples(metric, MetricsAggregator.MAX_SAMPLES_PER_METRIC)
    }

    fun observeAggregate(metric: String): Flow<MetricAggregate?> =
        dao.observeSamples(metric).map { samples ->
            MetricsAggregator.aggregate(metric, samples.map { it.valueMs })
        }

    fun observeMetricNames(): Flow<List<String>> = dao.observeMetricNames()

    suspend fun clearMetrics() = dao.clearSamples()

    suspend fun savePattern(pattern: ScreenPattern) = dao.upsertPattern(
        ScreenPatternEntity(
            signature = pattern.signature, packageName = pattern.packageName,
            windowTitle = pattern.windowTitle, selectorKey = pattern.selectorKey,
            boundsLeft = pattern.boundsLeft, boundsTop = pattern.boundsTop,
            boundsRight = pattern.boundsRight, boundsBottom = pattern.boundsBottom,
            validatedAtMillis = pattern.validatedAtMillis, hitCount = pattern.hitCount,
        ),
    )

    fun observePatterns(): Flow<List<ScreenPattern>> =
        dao.observePatterns().map { rows ->
            rows.map {
                ScreenPattern(it.signature, it.packageName, it.windowTitle, it.selectorKey,
                    it.boundsLeft, it.boundsTop, it.boundsRight, it.boundsBottom,
                    it.validatedAtMillis, it.hitCount)
            }
        }

    /** Package/window change invalidates cached patterns (§5.3). */
    suspend fun onContextChanged(packageName: String?, windowTitle: String?) {
        if (packageName == null) dao.clearPatterns()
        else dao.invalidatePatternsExcept(packageName, windowTitle)
    }

    suspend fun clearPatterns() = dao.clearPatterns()
}

/** v2 -> v3 (+ metric_samples, screen_patterns). Additive only. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `metric_samples` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `metric` TEXT NOT NULL,
                `valueMs` INTEGER NOT NULL,
                `recordedAtMillis` INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_metric_samples_metric_recordedAtMillis` " +
                "ON `metric_samples` (`metric`, `recordedAtMillis`)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `screen_patterns` (
                `signature` TEXT NOT NULL,
                `packageName` TEXT NOT NULL,
                `windowTitle` TEXT,
                `selectorKey` TEXT NOT NULL,
                `boundsLeft` INTEGER NOT NULL,
                `boundsTop` INTEGER NOT NULL,
                `boundsRight` INTEGER NOT NULL,
                `boundsBottom` INTEGER NOT NULL,
                `validatedAtMillis` INTEGER NOT NULL,
                `hitCount` INTEGER NOT NULL,
                PRIMARY KEY(`signature`)
            )
            """.trimIndent(),
        )
    }
}
