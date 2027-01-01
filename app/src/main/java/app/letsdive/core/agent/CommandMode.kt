package app.letsdive.core.agent

import app.letsdive.core.ui.ChatIntent

/**
 * Intelligent low-latency command mode (owner add, v2; clean-room,
 * inspired only by the idea of a command-first surface — no copied
 * code/branding). Every command is routed locally first, in
 * milliseconds: control words and clear fast-path shapes never wait
 * for a model; only genuinely open-ended work does. Snapshot reuse
 * is allowed only inside a short freshness window with no screen
 * change since capture — stale screens are always re-read.
 */
enum class CommandRoute {
    LOCAL_CONTROL,   // stop / pause / resume / progress — instant
    LOCAL_FAST,      // open/search/play fast path — no model wait
    SMALLTALK,       // instant local reply
    AMEND,           // correction to the running task
    MODEL_TASK,      // open-ended phone work for the model team
    MODEL_CHAT,      // open-ended question for the model team
}

data class CommandDecision(
    val route: CommandRoute,
    /** Plain-words state for pill/home, e.g. "Command mode · fast". */
    val stateLabel: String,
    val fastPlan: FastPathPlan? = null,
    val reply: String = "",
    /** Measured local routing time; filled by [CommandMode.routeTimed]. */
    val routingMillis: Long = 0,
) {
    val waitsForModel: Boolean
        get() = route == CommandRoute.MODEL_TASK ||
            route == CommandRoute.MODEL_CHAT

    fun timingLine(): String =
        "Routed on this phone in ${routingMillis}ms" +
            if (waitsForModel) " · AI step next" else " · no AI wait"
}

object CommandMode {
    private val controlWords = mapOf(
        "stop" to "Stopped.", "stop it" to "Stopped.",
        "cancel" to "Stopped.", "pause" to "Paused.",
        "resume" to "Resuming.", "continue" to "Resuming.",
        "progress" to "", "what are you doing" to "",
        "status" to "",
    )
    private val correctionStarts = listOf(
        "no,", "no ", "actually", "instead", "change it", "make it",
        "wait,", "wait ", "not that", "i meant",
    )

    fun route(text: String, taskRunning: Boolean): CommandDecision {
        val clean = text.trim()
        val t = clean.lowercase().trimEnd('.', '!')
        controlWords[t]?.let { reply ->
            return CommandDecision(
                CommandRoute.LOCAL_CONTROL,
                "Command mode · instant", reply = reply,
            )
        }
        ChatIntent.smallTalkReply(clean)?.let { reply ->
            return CommandDecision(
                CommandRoute.SMALLTALK,
                "Command mode · instant", reply = reply,
            )
        }
        if (taskRunning && correctionStarts.any { t.startsWith(it) }) {
            return CommandDecision(
                CommandRoute.AMEND, "Command mode · adjusting",
                reply = "Got it — adjusting.",
            )
        }
        FastPathParser.parse(clean)?.let { plan ->
            return CommandDecision(
                CommandRoute.LOCAL_FAST,
                "Command mode · fast", fastPlan = plan,
                reply = plan.caption,
            )
        }
        return if (ChatIntent.isTask(clean)) {
            CommandDecision(
                CommandRoute.MODEL_TASK, "Command mode · AI working",
                reply = "On it.",
            )
        } else {
            CommandDecision(
                CommandRoute.MODEL_CHAT, "Command mode · AI reply",
            )
        }
    }

    /** Route with the real measured local time (clock injected). */
    fun routeTimed(
        text: String,
        taskRunning: Boolean,
        clock: () -> Long = System::currentTimeMillis,
    ): CommandDecision {
        val started = clock()
        val decision = route(text, taskRunning)
        return decision.copy(
            routingMillis = (clock() - started).coerceAtLeast(0),
        )
    }

    /** Pill/home state while command mode is listening/working. */
    fun stateLabel(listening: Boolean, running: Boolean): String = when {
        listening -> "Command mode · listening"
        running -> "Command mode · working"
        else -> "Command mode · ready"
    }
}

/** Snapshot reuse: fast, but never act on a stale screen. */
object SnapshotReuse {
    /** Reuse window: a just-captured, unchanged screen only. */
    const val REUSE_WINDOW_MS = 400L

    data class Verdict(val reuse: Boolean, val reason: String)

    fun decide(
        snapshotAgeMs: Long,
        screenChangedSinceCapture: Boolean,
        actionJustPerformed: Boolean,
        truncated: Boolean,
    ): Verdict = when {
        truncated -> Verdict(false, "screen read was incomplete; re-reading")
        actionJustPerformed ->
            Verdict(false, "just acted; verifying on a fresh screen")
        screenChangedSinceCapture ->
            Verdict(false, "screen changed; re-reading")
        snapshotAgeMs < 0 || snapshotAgeMs > REUSE_WINDOW_MS ->
            Verdict(false, "screen read is old; re-reading")
        else -> Verdict(true, "reusing the screen just read (${snapshotAgeMs}ms old)")
    }
}
