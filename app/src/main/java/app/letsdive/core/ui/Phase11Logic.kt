package app.letsdive.core.ui

/**
 * Phase 11 pure logic (owner device feedback): in-app back navigation,
 * pill stop effects, explain-only drawing, and voice modes. No Android
 * imports; every rule here is JVM unit-tested.
 */

// ---- Android back: navigate inside the app, never dump the owner out ----

enum class BackAction {
    /** Close a full-screen overlay (providers/projects/skills/...). */
    CLOSE_OVERLAY,
    /** Close an open task detail. */
    CLOSE_TASK,
    /** From another tab, go Home. */
    GO_HOME,
    /** On Home, first back: warn. */
    WARN_EXIT,
    /** On Home, second back quickly: leave. */
    EXIT,
}

object BackNav {
    const val EXIT_WINDOW_MILLIS = 2_000L

    fun decide(
        overlayOpen: Boolean,
        taskOpen: Boolean,
        onHomeTab: Boolean,
        lastHomeBackAtMillis: Long?,
        nowMillis: Long,
    ): BackAction = when {
        overlayOpen -> BackAction.CLOSE_OVERLAY
        taskOpen -> BackAction.CLOSE_TASK
        !onHomeTab -> BackAction.GO_HOME
        lastHomeBackAtMillis != null &&
            nowMillis - lastHomeBackAtMillis in 0..EXIT_WINDOW_MILLIS -> BackAction.EXIT
        else -> BackAction.WARN_EXIT
    }
}

// ---- Pill stop: agent stops, pill goes away, screen-watching stops -------

/** Everything that must happen when the owner taps Stop on the pill. */
data class StopEffects(
    val stopAgent: Boolean,
    val removePill: Boolean,
    val stopScreenWatching: Boolean,
    val clearBubble: Boolean,
    val closeComposer: Boolean,
    /** Notification stays so the pill can be brought back from it. */
    val keepBringBackNotification: Boolean,
)

object PillStopEffects {
    fun onStop(): StopEffects = StopEffects(
        stopAgent = true,
        removePill = true,
        stopScreenWatching = true,
        clearBubble = true,
        closeComposer = true,
        keepBringBackNotification = true,
    )

    /** Pause is different: work pauses, the pill stays right there. */
    fun onPause(): StopEffects = StopEffects(
        stopAgent = false,
        removePill = false,
        stopScreenWatching = false,
        clearBubble = false,
        closeComposer = false,
        keepBringBackNotification = true,
    )
}

// ---- Drawing only when explaining ----------------------------------------

/**
 * Annotations, highlight boxes and freehand drawing appear ONLY when the
 * owner asked LETSDIVE to explain/show/point something out. Normal work
 * is cursor + tiny ripple + talking bubble, nothing else.
 */
object ExplainGate {
    private val explainWords = listOf(
        "explain", "show me", "point", "highlight", "draw", "circle",
        "where is", "where's", "teach", "walk me through", "annotate",
        "mark it", "show how",
    )

    fun explaining(task: String): Boolean {
        val t = task.lowercase()
        return explainWords.any { it in t }
    }

    /** Highlight/annotation/freehand primitives allowed for this task? */
    fun drawingAllowed(task: String, demo: Boolean): Boolean =
        demo || explaining(task)
}

// ---- Voice modes: see ModesLogic.kt (Quiet / Talk with me /
// Tell me as you work). VoiceMode kept as a legacy alias name.
typealias VoiceMode = AssistantMode

/** Listening state for the mic (pill + Home share this). */
enum class VoiceState { IDLE, LISTENING, HEARD, UNAVAILABLE, NEEDS_PERMISSION }

object VoiceStateMachine {
    fun onMicTap(state: VoiceState, hasPermission: Boolean, recognizerAvailable: Boolean): VoiceState =
        when {
            state == VoiceState.LISTENING -> VoiceState.IDLE // tap again stops
            !recognizerAvailable -> VoiceState.UNAVAILABLE
            !hasPermission -> VoiceState.NEEDS_PERMISSION
            else -> VoiceState.LISTENING
        }

    fun onFinalResult(state: VoiceState, text: String): VoiceState =
        if (text.isBlank()) VoiceState.IDLE else VoiceState.HEARD

    fun onError(state: VoiceState): VoiceState = VoiceState.IDLE

    /** What the bubble/composer shows while listening. */
    fun listeningLabel(partial: String): String =
        if (partial.isBlank()) "Listening… speak now" else partial
}
