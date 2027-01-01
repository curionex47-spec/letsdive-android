package app.letsdive.core.voice

/**
 * Tap-once mic session rules (owner bug fix).
 * One tap starts listening and it STAYS listening; only another
 * tap / Stop ends it. Recognizer restarts inside the session are
 * invisible: same recognizer instance, beep suppressed, and idle
 * restarts back off instead of looping (the repeated mic-opening
 * sound came from destroy+create+start on every utterance).
 */
object MicSessionPolicy {
    /** Mute window around each recognizer start (beep lives here). */
    const val BEEP_SUPPRESS_MILLIS = 650L
    const val MIN_LISTEN_MILLIS = 3_000L
    const val COMPLETE_SILENCE_MILLIS = 2_500L
    const val POSSIBLY_COMPLETE_SILENCE_MILLIS = 2_000L

    /** Idle/error restart delay: grows, capped, never a tight loop. */
    fun restartDelayMillis(consecutiveIdleRestarts: Int): Long {
        val steps = consecutiveIdleRestarts.coerceIn(0, 5)
        return (600L shl steps).coerceAtMost(8_000L)
    }

    /** Tap behaviour: listening -> stop, idle -> start. Nothing else. */
    fun onMicTap(isListening: Boolean): Boolean = !isListening
}
