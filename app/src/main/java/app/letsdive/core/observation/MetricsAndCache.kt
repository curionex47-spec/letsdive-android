package app.letsdive.core.observation

/** Metric names recorded locally (§5.3). Values are real measurements only. */
object MetricNames {
    const val TIME_TO_FIRST_LOCAL_FEEDBACK = "time_to_first_local_feedback_ms"
    const val OBSERVATION_LATENCY = "observation_latency_ms"
    const val CAPTURE_COST = "capture_cost_ms"
    const val ACTION_DISPATCH_VERIFY = "action_dispatch_verify_ms"
    const val SCREENSHOT_COUNT = "screenshot_count"
    val ALL = listOf(TIME_TO_FIRST_LOCAL_FEEDBACK, OBSERVATION_LATENCY,
        CAPTURE_COST, ACTION_DISPATCH_VERIFY, SCREENSHOT_COUNT)
}

data class MetricAggregate(
    val metric: String,
    val count: Int,
    val lastMs: Long,
    val minMs: Long,
    val maxMs: Long,
    val meanMs: Double,
    val p50Ms: Long,
    val p95Ms: Long,
)

/** Pure aggregation over bounded samples; empty input yields null, never 0-as-fake. */
object MetricsAggregator {
    const val MAX_SAMPLES_PER_METRIC = 200

    fun aggregate(metric: String, samplesMs: List<Long>): MetricAggregate? {
        val clean = samplesMs.filter { it >= 0 }.takeLast(MAX_SAMPLES_PER_METRIC)
        if (clean.isEmpty()) return null
        val sorted = clean.sorted()
        fun percentile(p: Double): Long {
            val index = ((p / 100.0) * sorted.size).toInt().coerceIn(1, sorted.size) - 1
            return sorted[index]
        }
        return MetricAggregate(
            metric = metric, count = clean.size, lastMs = clean.last(),
            minMs = sorted.first(), maxMs = sorted.last(),
            meanMs = clean.average(), p50Ms = percentile(50.0), p95Ms = percentile(95.0),
        )
    }
}

/**
 * Validated screen-pattern cache (§4.4 layer 4, §5.3): a selector that was
 * verified on a screen signature may be reused only while package, window
 * and signature still match. Any package/window change invalidates.
 */
data class ScreenPattern(
    val signature: String,
    val packageName: String,
    val windowTitle: String?,
    val selectorKey: String,
    val boundsLeft: Int, val boundsTop: Int, val boundsRight: Int, val boundsBottom: Int,
    val validatedAtMillis: Long,
    val hitCount: Int = 0,
)

class ScreenPatternCache(private val maxEntries: Int = 64) {
    private val entries = LinkedHashMap<String, ScreenPattern>()
    val size: Int get() = entries.size

    fun put(pattern: ScreenPattern) {
        entries.remove(pattern.signature)
        entries[pattern.signature] = pattern
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
    }

    /** Hit only on exact package+window+signature match and within TTL. */
    fun lookup(
        signature: String, packageName: String?, windowTitle: String?,
        nowMillis: Long, ttlMillis: Long = DEFAULT_TTL_MILLIS,
    ): ScreenPattern? {
        val entry = entries[signature] ?: return null
        if (entry.packageName != packageName || entry.windowTitle != windowTitle) {
            entries.remove(signature); return null
        }
        if (nowMillis - entry.validatedAtMillis > ttlMillis) {
            entries.remove(signature); return null
        }
        val hit = entry.copy(hitCount = entry.hitCount + 1)
        entries[signature] = hit
        return hit
    }

    /** Package/window change invalidates everything not matching (§5.3). */
    fun onContextChanged(packageName: String?, windowTitle: String?) {
        val iterator = entries.entries.iterator()
        while (iterator.hasNext()) {
            val e = iterator.next().value
            if (e.packageName != packageName || e.windowTitle != windowTitle) iterator.remove()
        }
    }

    fun all(): List<ScreenPattern> = entries.values.toList()
    fun clear() = entries.clear()

    companion object { const val DEFAULT_TTL_MILLIS = 10 * 60 * 1000L }
}

/** Stable signature for a screen: package + window + sorted selector keys. */
object ScreenSignature {
    fun of(packageName: String?, windowTitle: String?, selectorKeys: Collection<String>): String {
        val material = buildString {
            append(packageName ?: "?"); append('|'); append(windowTitle ?: ""); append('|')
            append(selectorKeys.sorted().joinToString(","))
        }
        // FNV-1a; a cache key, not a security hash.
        var hash = -3750763034362895579L
        for (ch in material) { hash = hash xor ch.code.toLong(); hash *= 1099511628211L }
        return "sig-" + java.lang.Long.toUnsignedString(hash, 16)
    }
}

/**
 * OCR port. ML Kit on-device text recognition was evaluated for Phase 4
 * but its artifacts are not present in the offline toolchain and adding
 * it would grow the APK with a bundled model; per the phase brief it is
 * therefore NOT added and NOT faked. This port is the integration seam.
 */
interface OcrPort {
    val isAvailable: Boolean
    val unavailableReason: String?
    /** Recognised text lines for a downscaled frame, or empty if unavailable. */
    suspend fun recognise(frameWidth: Int, frameHeight: Int, argbPixels: IntArray): List<String>
}

object UnavailableOcr : OcrPort {
    override val isAvailable: Boolean = false
    override val unavailableReason: String =
        "On-device OCR not bundled in this build (ML Kit not in offline toolchain; licence/size to re-evaluate). NOT RUN."
    override suspend fun recognise(frameWidth: Int, frameHeight: Int, argbPixels: IntArray): List<String> =
        emptyList()
}
