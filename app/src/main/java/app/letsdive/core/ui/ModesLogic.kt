package app.letsdive.core.ui

/**
 * Phase 13 (owner directive): ONE silent mode only. Voice is input
 * only — tap the mic once, listening stays open, the whole command is
 * heard first, then work starts. Replies are text in the bubble below
 * the cursor. No voice replies, no modes, no token spend on speech.
 * The Phase 11 three-mode system (Quiet / Talk with me / Tell me as
 * you work) and TTS narration are removed.
 */
object SilentPolicy {
    /** The mic is always available; listening is owner-started. */
    const val MIC_VISIBLE = true

    /** Spoken replies never happen. */
    const val SPOKEN_REPLIES = false

    /** Progress is bubble text below the cursor, never narration. */
    const val NARRATES = false
}

object ChatIntent {
    private val taskVerbs = listOf(
        "open", "search", "play", "send", "message", "call", "turn on",
        "turn off", "install", "buy", "order", "book", "set", "create",
        "delete", "download", "upload", "attach", "fill", "scroll",
        "tap", "click", "go to", "navigate", "remind", "schedule",
        "summarize", "summarise", "translate", "write", "draft", "reply",
    )

    fun isTask(text: String): Boolean {
        val t = text.lowercase().trim()
        if (smallTalkReply(t) != null) return false
        return taskVerbs.any { t.startsWith(it) || " $it " in " $t " }
    }

    /** Instant natural replies; null = not smalltalk. */
    fun smallTalkReply(text: String): String? {
        val t = text.lowercase().trim().trimEnd('.', '!', '?')
        return when (t) {
            "hi", "hello", "hey", "hii", "heyy", "yo", "namaste",
            "hi there", "hello there", "hey there" ->
                "Hi! What should I do for you?"
            "good morning" -> "Good morning! What should I do for you?"
            "good afternoon" -> "Good afternoon! What should I do for you?"
            "good evening" -> "Good evening! What should I do for you?"
            "how are you", "how are you doing", "how's it going" ->
                "All good and ready. What should I do for you?"
            "who are you", "what are you", "your name" ->
                "I'm LETSDIVE — I can work your phone for you. Try \"open YouTube and search lofi\"."
            "thank you", "thanks", "thankyou", "great", "nice", "cool", "awesome" ->
                "Any time. Anything else?"
            "bye", "goodbye", "see you" -> "Bye for now. I'm here when you need me."
            "what can you do", "help" ->
                "I can open apps, search, play videos, draft messages for your review, and work through longer tasks. Just tell me the outcome."
            else -> null
        }
    }

    /** Short natural reply shaping for provider chat answers. */
    fun shortenReply(text: String, maxChars: Int = 280): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.length <= maxChars) return clean
        val cut = clean.take(maxChars)
        val lastStop = cut.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (lastStop > maxChars / 2) cut.take(lastStop + 1) else "$cut…"
    }
}

/**
 * Command dispatch: a spoken/typed command starts work immediately
 * (cursor/task) while the acknowledgement shows in the bubble —
 * never chat-only. Barge-in follow-ups adapt the running task;
 * "stop" halts it at once.
 */
data class ConversationalPlan(
    /** Task to dispatch right now, or null for pure smalltalk/chat. */
    val dispatchTask: String?,
    /** Natural reply emitted concurrently with dispatch. */
    val reply: String,
    val replyConcurrentWithTask: Boolean,
    val stopRequested: Boolean = false,
    /** Correction to amend the running task, if this is a follow-up. */
    val amendment: String? = null,
)

object ConversationalDispatch {
    private val stopWords = setOf(
        "stop", "stop it", "cancel", "cancel that", "halt", "never mind",
        "nevermind", "forget it",
    )
    private val correctionStarts = listOf(
        "no,", "no ", "actually", "instead", "change it", "make it",
        "wait,", "wait ", "not that", "i meant",
    )

    fun plan(text: String, taskRunning: Boolean): ConversationalPlan {
        val clean = text.trim()
        val t = clean.lowercase().trimEnd('.', '!')
        if (t in stopWords) {
            return ConversationalPlan(
                dispatchTask = null,
                reply = "Stopped.",
                replyConcurrentWithTask = false,
                stopRequested = true,
            )
        }
        ChatIntent.smallTalkReply(clean)?.let { reply ->
            return ConversationalPlan(null, reply, replyConcurrentWithTask = false)
        }
        if (taskRunning && correctionStarts.any { t.startsWith(it) }) {
            return ConversationalPlan(
                dispatchTask = null,
                reply = "Got it — adjusting: $clean",
                replyConcurrentWithTask = true,
                amendment = clean,
            )
        }
        if (ChatIntent.isTask(clean)) {
            return ConversationalPlan(
                dispatchTask = clean,
                reply = acknowledgement(clean),
                // Bubble reply and execution start together.
                replyConcurrentWithTask = true,
            )
        }
        // General question: answered conversationally; no task invented.
        return ConversationalPlan(
            dispatchTask = null,
            reply = "",
            replyConcurrentWithTask = false,
        )
    }

    /** Short acknowledgement shown in the bubble while work starts. */
    fun acknowledgement(task: String): String {
        val t = task.lowercase()
        return when {
            "youtube" in t && "search" in t -> "On it — searching YouTube now."
            "youtube" in t && "play" in t -> "On it — finding that video."
            t.startsWith("open ") -> "Opening that now."
            "search" in t -> "On it — searching now."
            "message" in t || "whatsapp" in t ->
                "On it — I'll draft it for your review."
            else -> "On it."
        }
    }
}
