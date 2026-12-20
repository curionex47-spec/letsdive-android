package app.letsdive.core.voice

/**
 * Phase 13 voice input (owner directive): tap the mic ONCE and
 * listening stays open. The whole command is heard first — partial
 * results only update the bubble, they NEVER start work. A command is
 * dispatched only after a final result plus a silence debounce, so
 * "Open YouTube and search Techno Gamer" is one command, not three.
 * Replies are text in the bubble below the cursor; there is no voice
 * reply and no modes. Pure Kotlin state machine, JVM-tested; the
 * Android recogniser wrapper feeds it events.
 */
object VoiceEndpointing {

    /** Silence after a final result before the command is dispatched. */
    const val SILENCE_DEBOUNCE_MILLIS = 1_200L

    /** Recogniser restart delay after a final result / soft error. */
    const val RESTART_DELAY_MILLIS = 350L

    /** Longer pause after repeated recogniser errors (no hot loop). */
    const val ERROR_BACKOFF_MILLIS = 1_500L

    /** Commands that act immediately, even mid-sentence / while busy. */
    private val STOP_WORDS = setOf(
        "stop", "stop it", "stop now", "cancel", "cancel it",
        "ruk", "ruko", "band karo", "bas",
    )

    fun isStopCommand(text: String): Boolean =
        text.trim().lowercase().trim('.', '!', ',') in STOP_WORDS

    /**
     * Accumulates one spoken command across recogniser restarts.
     *
     * Android's recogniser ends after each utterance; continuous
     * listening restarts it. Finals from consecutive utterances that
     * arrive inside the debounce window belong to the SAME command
     * ("open YouTube" … "and search Techno Gamer").
     */
    class Accumulator(
        private val debounceMillis: Long = SILENCE_DEBOUNCE_MILLIS,
    ) {
        private val parts = mutableListOf<String>()
        private var lastFinalAtMillis: Long = Long.MIN_VALUE
        private var partial: String = ""

        /** What the bubble shows while listening (never dispatched). */
        val liveText: String
            get() = (parts + partial)
                .filter { it.isNotBlank() }
                .joinToString(" ")
                .trim()

        val hasPendingCommand: Boolean get() = parts.isNotEmpty()

        /** Partial result: display only. Returns live text. */
        fun onPartial(text: String): String {
            partial = text.trim()
            return liveText
        }

        /**
         * Final result for one utterance. Returns a stop command
         * immediately when the owner said stop; otherwise null — the
         * command is held until [pollDispatch] sees enough silence.
         */
        fun onFinal(text: String, nowMillis: Long): String? {
            partial = ""
            val clean = text.trim()
            if (clean.isEmpty()) return null
            if (isStopCommand(clean)) {
                parts.clear()
                lastFinalAtMillis = Long.MIN_VALUE
                return clean
            }
            // Same utterance repeated by a restart: don't double it.
            if (parts.lastOrNull()?.equals(clean, ignoreCase = true) != true) {
                parts += clean
            }
            lastFinalAtMillis = nowMillis
            return null
        }

        /**
         * Called on a timer while listening. Returns the whole command
         * once silence since the last final reaches the debounce, and
         * clears the accumulator for the next command.
         */
        fun pollDispatch(nowMillis: Long): String? {
            if (parts.isEmpty()) return null
            if (nowMillis - lastFinalAtMillis < debounceMillis) return null
            val command = parts.joinToString(" ").trim()
            parts.clear()
            partial = ""
            lastFinalAtMillis = Long.MIN_VALUE
            return command.ifBlank { null }
        }

        fun clear() {
            parts.clear()
            partial = ""
            lastFinalAtMillis = Long.MIN_VALUE
        }
    }

    /**
     * FIFO for commands spoken while the agent is busy. "Stop" jumps
     * the queue and clears it — the owner never waits to be obeyed.
     */
    class CommandQueue {
        private val queue = ArrayDeque<String>()

        val size: Int get() = queue.size
        val pending: List<String> get() = queue.toList()

        /** Returns true when [command] is a stop (queue cleared). */
        fun offer(command: String): Boolean {
            val clean = command.trim()
            if (clean.isEmpty()) return false
            if (isStopCommand(clean)) {
                queue.clear()
                return true
            }
            queue.addLast(clean)
            return false
        }

        fun poll(): String? = queue.removeFirstOrNull()

        fun clear() = queue.clear()
    }

    /** Listening session state shown on the pill. */
    enum class ListeningState {
        OFF,

        /** Mic open, waiting for speech. */
        LISTENING,

        /** Speech heard; holding for the rest of the command. */
        HEARING,

        /** Command dispatched; mic stays open for the next one. */
        WORKING,
    }

    fun pillLabel(state: ListeningState, liveText: String): String =
        when (state) {
            ListeningState.OFF -> "Tap mic to talk"
            ListeningState.LISTENING -> "Listening… speak now"
            ListeningState.HEARING ->
                liveText.ifBlank { "Listening…" }
            ListeningState.WORKING -> "On it — keep talking anytime"
        }
}
