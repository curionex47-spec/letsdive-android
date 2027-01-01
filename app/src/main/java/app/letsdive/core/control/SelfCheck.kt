package app.letsdive.core.control

/**
 * v2 compatibility self-check model (clean-room mechanism).
 *
 * Proves device truth instead of assuming it: accessibility,
 * overlay, capture, battery, helper, provider, voice, display
 * mode. Each check ends PASS / PARTIAL / FAIL / SKIPPED with why
 * and the owner's next step in plain words. The runner is pure;
 * Android probes are injected. The shareable report is redacted
 * by construction — it contains check names/results only, never
 * keys, screen content, or account data. Nothing here grants a
 * permission or flips a setting; it only reports and deep-links
 * (the deep link target is the caller's).
 */
enum class SelfCheckStatus { PASS, PARTIAL, FAIL, SKIPPED }

enum class SelfCheckId(val title: String) {
    ACCESSIBILITY("Accessibility service"),
    OVERLAY("Floating pill permission"),
    SCREEN_CAPTURE("Screen capture"),
    BATTERY("Battery unrestricted"),
    HELPER("Shizuku helper (optional)"),
    PROVIDER("Model provider"),
    VOICE_IN("Voice input"),
    VOICE_OUT("Voice output"),
    DISPLAY_MODE("Display mode"),
    VIRTUAL_SCREEN("Background screen (experimental)"),
}

data class SelfCheckResult(
    val id: SelfCheckId,
    val status: SelfCheckStatus,
    /** Why, in plain words. */
    val detail: String,
    /** What the owner can do next; empty when nothing needed. */
    val nextStep: String = "",
)

data class SelfCheckReport(
    val results: List<SelfCheckResult>,
    val ranAtMillis: Long,
) {
    val overall: SelfCheckStatus
        get() = when {
            results.any { it.status == SelfCheckStatus.FAIL } ->
                SelfCheckStatus.FAIL
            results.any { it.status == SelfCheckStatus.PARTIAL } ->
                SelfCheckStatus.PARTIAL
            results.all { it.status == SelfCheckStatus.SKIPPED } ->
                SelfCheckStatus.SKIPPED
            else -> SelfCheckStatus.PASS
        }

    fun plainSummary(): String = when (overall) {
        SelfCheckStatus.PASS -> "Everything checked is ready."
        SelfCheckStatus.PARTIAL ->
            "Mostly ready — a few things can be improved."
        SelfCheckStatus.FAIL -> "Some things need attention before tasks run well."
        SelfCheckStatus.SKIPPED -> "Self-check was skipped."
    }

    /** Shareable, redacted-by-construction text report. */
    fun shareableText(appVersion: String, deviceLabel: String): String =
        buildString {
            appendLine("LETSDIVE self-check")
            appendLine("App: $appVersion · Device: $deviceLabel")
            appendLine(plainSummary())
            for (result in results) {
                appendLine(
                    "- ${result.id.title}: ${result.status.name} — ${result.detail}",
                )
                if (result.nextStep.isNotBlank()) {
                    appendLine("  Next: ${result.nextStep}")
                }
            }
        }.trimEnd()
}

/** One probe per check; a probe that throws becomes FAIL with a
 *  plain reason, never a crash and never a fake PASS. */
fun interface SelfCheckProbe {
    fun run(): SelfCheckResult
}

object SelfCheckRunner {
    fun run(
        probes: Map<SelfCheckId, SelfCheckProbe>,
        nowMillis: Long,
        only: Set<SelfCheckId>? = null,
    ): SelfCheckReport {
        val ids = SelfCheckId.entries.filter { only == null || it in only }
        val results = ids.map { id ->
            val probe = probes[id]
            when {
                probe == null -> SelfCheckResult(
                    id, SelfCheckStatus.SKIPPED,
                    "Not checked on this device yet.",
                )
                else -> runCatching { probe.run() }.getOrElse { error ->
                    SelfCheckResult(
                        id, SelfCheckStatus.FAIL,
                        "Check could not finish (${error.javaClass.simpleName}).",
                        "Try the check again; if it keeps failing, " +
                            "share this report.",
                    )
                }
            }
        }
        return SelfCheckReport(results, nowMillis)
    }
}
