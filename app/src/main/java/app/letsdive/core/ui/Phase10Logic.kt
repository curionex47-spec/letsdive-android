package app.letsdive.core.ui

import app.letsdive.domain.TaskStatus

/**
 * Phase 10 pure logic (owner device feedback): plain-language task
 * reasons, cursor speech-bubble placement, bulletproof key-save
 * outcomes, and the pill stop state machine. All unit-tested; the
 * Android/Compose layers stay thin.
 */

// ---- task reason + one-tap fix -------------------------------------------

enum class TaskFix { ADD_KEY, RUN_NOW, RESUME, RETRY, NONE }

data class TaskReason(val text: String, val fix: TaskFix, val fixLabel: String?)

/**
 * Why a task is not running, in plain words, with the one tap that
 * fixes it. A task must never just say "not started".
 */
fun taskReason(
    status: TaskStatus,
    hasApiKey: Boolean,
    agentRunning: Boolean = false,
): TaskReason = when (status) {
    TaskStatus.RECEIVED, TaskStatus.DRAFT -> when {
        agentRunning -> TaskReason("Waiting — another task is running", TaskFix.NONE, null)
        !hasApiKey -> TaskReason("Not started — no API key yet", TaskFix.ADD_KEY, "Add key")
        else -> TaskReason("Ready when you are", TaskFix.RUN_NOW, "Run now")
    }
    TaskStatus.RUNNING -> TaskReason("Working on it now", TaskFix.NONE, null)
    TaskStatus.PAUSED -> TaskReason("Paused by you", TaskFix.RESUME, "Resume")
    TaskStatus.BLOCKED -> TaskReason(
        "Needs your help to continue",
        if (hasApiKey) TaskFix.RETRY else TaskFix.ADD_KEY,
        if (hasApiKey) "Try again" else "Add key",
    )
    TaskStatus.FAILED -> TaskReason(
        "Didn't finish — you can try again",
        if (hasApiKey) TaskFix.RETRY else TaskFix.ADD_KEY,
        if (hasApiKey) "Try again" else "Add key",
    )
    TaskStatus.COMPLETED -> TaskReason("Done", TaskFix.NONE, null)
    TaskStatus.CANCELLED -> TaskReason("Cancelled", TaskFix.NONE, null)
}

/** Human timestamp: "just now", "5 min ago", "yesterday", "12 Dec". */
fun humanTime(thenMillis: Long, nowMillis: Long): String {
    val diff = (nowMillis - thenMillis).coerceAtLeast(0)
    val minutes = diff / 60_000
    val hours = diff / 3_600_000
    val days = diff / 86_400_000
    return when {
        diff < 60_000 -> "just now"
        minutes < 60 -> "$minutes min ago"
        hours < 24 -> if (hours == 1L) "1 hour ago" else "$hours hours ago"
        days == 1L -> "yesterday"
        days < 7 -> "$days days ago"
        else -> {
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = thenMillis }
            val months = arrayOf(
                "Jan", "Feb", "Mar", "Apr", "May", "Jun",
                "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
            )
            "${cal.get(java.util.Calendar.DAY_OF_MONTH)} ${months[cal.get(java.util.Calendar.MONTH)]}"
        }
    }
}

/** Human file size for attachment rows. */
fun humanSize(bytes: Long?): String = when {
    bytes == null || bytes < 0 -> "size unknown"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/** Human quota line: "12 of 50 free requests used today". */
fun quotaLine(usedToday: Int, freePerDay: Int?): String =
    if (freePerDay != null && freePerDay > 0) {
        "$usedToday of $freePerDay free requests used today"
    } else {
        "$usedToday requests used today"
    }

// ---- cursor speech bubble placement ---------------------------------------

enum class BubbleSide { ABOVE_RIGHT, ABOVE_LEFT, BELOW_RIGHT, BELOW_LEFT }

data class BubblePlacement(
    val side: BubbleSide,
    /** Top-left of the bubble, in the same px space as the cursor. */
    val x: Float,
    val y: Float,
)

/**
 * Place the talking bubble BELOW the cursor (Phase 11 owner feedback:
 * it used to sit above and cover what the cursor was pointing at).
 * It flips above only when there is no room below, and left only when
 * there is no room on the right. Never clips off screen.
 */
fun placeBubble(
    cursorX: Float,
    cursorY: Float,
    bubbleWidth: Float,
    bubbleHeight: Float,
    screenWidth: Float,
    screenHeight: Float,
    gap: Float = 26f,
    margin: Float = 12f,
): BubblePlacement {
    val fitsRight = cursorX + gap + bubbleWidth <= screenWidth - margin
    val fitsBelow = cursorY + gap + bubbleHeight <= screenHeight - margin
    val side = when {
        fitsBelow && fitsRight -> BubbleSide.BELOW_RIGHT
        fitsBelow -> BubbleSide.BELOW_LEFT
        fitsRight -> BubbleSide.ABOVE_RIGHT
        else -> BubbleSide.ABOVE_LEFT
    }
    val rawX = when (side) {
        BubbleSide.ABOVE_RIGHT, BubbleSide.BELOW_RIGHT -> cursorX + gap
        BubbleSide.ABOVE_LEFT, BubbleSide.BELOW_LEFT -> cursorX - gap - bubbleWidth
    }
    val rawY = when (side) {
        BubbleSide.ABOVE_RIGHT, BubbleSide.ABOVE_LEFT -> cursorY - gap - bubbleHeight
        BubbleSide.BELOW_RIGHT, BubbleSide.BELOW_LEFT -> cursorY + gap
    }
    return BubblePlacement(
        side = side,
        x = rawX.coerceIn(margin, (screenWidth - bubbleWidth - margin).coerceAtLeast(margin)),
        y = rawY.coerceIn(margin, (screenHeight - bubbleHeight - margin).coerceAtLeast(margin)),
    )
}

// ---- key save: never crash, honest outcome --------------------------------

sealed interface KeySaveOutcome {
    data object Saved : KeySaveOutcome
    data class Rejected(val message: String) : KeySaveOutcome
    data class Failed(val message: String) : KeySaveOutcome
}

/** Validate before touching Keystore. Pure; the store wraps the rest. */
fun validateApiKey(raw: String): KeySaveOutcome? {
    val key = raw.trim()
    return when {
        key.isEmpty() -> KeySaveOutcome.Rejected("Paste your API key first.")
        key.length < 12 -> KeySaveOutcome.Rejected("That key looks too short — check you copied all of it.")
        key.any { it.isWhitespace() } ->
            KeySaveOutcome.Rejected("The key has spaces in it — paste it again without spaces.")
        key.length > 512 -> KeySaveOutcome.Rejected("That doesn't look like an API key.")
        else -> null // valid, proceed to store
    }
}

/** Map any store exception to a calm, honest message. Never rethrow. */
fun keySaveFailure(error: Throwable): KeySaveOutcome.Failed = KeySaveOutcome.Failed(
    when {
        error is IllegalArgumentException -> "That key couldn't be saved — check it and try again."
        error.javaClass.simpleName.contains("KeyStore", ignoreCase = true) ||
            error.javaClass.simpleName.contains("Provider", ignoreCase = true) ->
            "Your phone's secure key storage refused the key. Restart the app and try again."
        else -> "Couldn't save the key (${error.javaClass.simpleName}). Try again."
    },
)

// ---- pill stop state machine ----------------------------------------------

enum class PillRunState { IDLE, RUNNING, PAUSED, STOPPING, STOPPED }

/**
 * Stop must always land: from any state, stop -> STOPPING -> STOPPED,
 * and STOPPED clears caption + pill controls. The UI renders from this
 * single state so Settings/pill/agent can never disagree (owner bugs
 * 3 + 5: "Stopping…" forever, stale "Stop floating assistant").
 */
object PillStopMachine {
    fun onStop(state: PillRunState): PillRunState = when (state) {
        PillRunState.IDLE, PillRunState.STOPPED -> PillRunState.STOPPED
        PillRunState.RUNNING, PillRunState.PAUSED -> PillRunState.STOPPING
        PillRunState.STOPPING -> PillRunState.STOPPING
    }

    /** Loop acknowledged (or nothing was running): settle to STOPPED. */
    fun onStopped(state: PillRunState): PillRunState = PillRunState.STOPPED

    fun onStart(state: PillRunState): PillRunState = PillRunState.RUNNING

    fun onPause(state: PillRunState): PillRunState =
        if (state == PillRunState.RUNNING) PillRunState.PAUSED else state

    fun onResume(state: PillRunState): PillRunState =
        if (state == PillRunState.PAUSED) PillRunState.RUNNING else state

    /** Caption/bubble visible only while work is live. */
    fun bubbleVisible(state: PillRunState): Boolean =
        state == PillRunState.RUNNING || state == PillRunState.PAUSED

    /** The big stop control only makes sense while something runs. */
    fun stopControlVisible(state: PillRunState): Boolean =
        state == PillRunState.RUNNING || state == PillRunState.PAUSED ||
            state == PillRunState.STOPPING
}
