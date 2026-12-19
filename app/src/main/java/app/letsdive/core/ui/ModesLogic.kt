package app.letsdive.core.ui

/**
 * Phase 11 three modes (owner directive; Roadmap §4.4 / Prompt §9.1):
 *
 * 1. [AssistantMode.SILENT] "Quiet" (default, deepest polish): cursor,
 *    click ripple, bubble and status only. Zero speech, zero mic —
 *    the mic button is hidden; the mode switch stays reachable.
 * 2. [AssistantMode.CONVERSATIONAL] "Talk with me": owner speaks,
 *    LETSDIVE listens and replies naturally (bubble + optional spoken
 *    reply toggle). It does NOT narrate every tap. Barge-in: tapping
 *    the mic while it speaks/listens interrupts immediately.
 * 3. [AssistantMode.LIVE_NARRATOR] "Tell me as you work": short spoken
 *    progress on longer tasks — throttled meaningful milestones only,
 *    never every tap; the bubble mirrors the spoken text.
 *
 * Switching is mid-task safe from pill, Home chip and Settings.
 * Switching to Quiet instantly stops speech and microphone.
 */

enum class AssistantMode(val label: String, val detail: String) {
    SILENT("Quiet", "No voice at all. Cursor and bubble only."),
    CONVERSATIONAL("Talk with me", "Speak to me; I reply. No play-by-play."),
    LIVE_NARRATOR("Tell me as you work", "Short spoken updates on longer tasks."),
    ;

    val micVisible: Boolean get() = this != SILENT
    val micEnabled: Boolean get() = this != SILENT

    /** Spoken replies allowed (conversational also needs its toggle). */
    fun spokenRepliesAllowed(speakRepliesToggle: Boolean): Boolean = when (this) {
        SILENT -> false
        CONVERSATIONAL -> speakRepliesToggle
        LIVE_NARRATOR -> true
    }

    val narratesMilestones: Boolean get() = this == LIVE_NARRATOR

    /** Per-tap narration is never allowed, in any mode. */
    val narratesEveryTap: Boolean get() = false

    fun next(): AssistantMode = entries[(ordinal + 1) % entries.size]

    companion object {
        /** Stored names are additive; legacy Phase 11 draft values map in. */
        fun fromName(name: String?, legacySilentMode: Boolean = true): AssistantMode =
            when (name?.uppercase()) {
                "SILENT", "QUIET" -> SILENT
                "CONVERSATIONAL", "VOICE_IN", "VOICE_IN_OUT" -> CONVERSATIONAL
                "LIVE_NARRATOR", "NARRATOR" -> LIVE_NARRATOR
                else -> if (legacySilentMode) SILENT else CONVERSATIONAL
            }
    }
}

/** Side effects a mode switch must apply immediately. */
data class ModeEffects(
    val stopSpeechNow: Boolean,
    val stopMicNow: Boolean,
    val micVisible: Boolean,
    val caption: String,
)

object ModeMachine {
    fun transition(from: AssistantMode, to: AssistantMode): ModeEffects =
        ModeEffects(
            // Quiet kills speech + mic instantly, even mid-sentence.
            stopSpeechNow = to == AssistantMode.SILENT,
            stopMicNow = to == AssistantMode.SILENT,
            micVisible = to.micVisible,
            caption = when (to) {
                AssistantMode.SILENT -> "Quiet mode — bubble only"
                AssistantMode.CONVERSATIONAL -> "Talk with me — tap the mic"
                AssistantMode.LIVE_NARRATOR -> "I'll tell you as I work"
            },
        )

    /** Barge-in: mic tap interrupts speaking or listening at once. */
    fun bargeIn(mode: AssistantMode, speaking: Boolean, listening: Boolean): BargeIn =
        when {
            mode == AssistantMode.SILENT -> BargeIn.IGNORED_SILENT
            listening -> BargeIn.STOP_LISTENING
            speaking -> BargeIn.STOP_SPEAKING_AND_LISTEN
            else -> BargeIn.START_LISTENING
        }

    enum class BargeIn {
        START_LISTENING, STOP_LISTENING, STOP_SPEAKING_AND_LISTEN, IGNORED_SILENT,
    }
}

/** Meaningful narrator milestones. Everything else stays in the bubble. */
enum class Milestone {
    STARTED, APP_OPENED, SEARCHING, WAITING, SWITCHING_PROVIDER,
    REVIEW_NEEDED, DONE, FAILED, PAUSED,
}

object NarratorPolicy {
    const val MIN_GAP_MILLIS = 6_000L

    /** Classify a caption/status into a milestone, or null = don't speak. */
    fun milestoneFor(text: String): Milestone? {
        val t = text.lowercase()
        return when {
            t.startsWith("switching to") -> Milestone.SWITCHING_PROVIDER
            "check this before" in t || "review before" in t -> Milestone.REVIEW_NEEDED
            t.startsWith("opening ") || "is already open" in t -> Milestone.APP_OPENED
            "searching" in t || "looking for" in t -> Milestone.SEARCHING
            "waiting" in t || "loading" in t -> Milestone.WAITING
            t == "paused" || t.startsWith("paused") -> Milestone.PAUSED
            else -> null // taps, typing, scrolling, thinking: never spoken
        }
    }

    /** Terminal/review milestones always speak; others are throttled. */
    fun isUrgent(milestone: Milestone): Boolean =
        milestone == Milestone.DONE || milestone == Milestone.FAILED ||
            milestone == Milestone.REVIEW_NEEDED
}

/** Stateful throttle: same milestone never repeats back-to-back. */
class NarratorThrottle(private val minGapMillis: Long = NarratorPolicy.MIN_GAP_MILLIS) {
    private var lastSpokenAt: Long = Long.MIN_VALUE / 2
    private var lastMilestone: Milestone? = null
    private var lastText: String? = null

    fun shouldSpeak(
        mode: AssistantMode,
        milestone: Milestone,
        text: String,
        nowMillis: Long,
    ): Boolean {
        if (mode != AssistantMode.LIVE_NARRATOR) return false
        if (text == lastText) return false
        if (!NarratorPolicy.isUrgent(milestone)) {
            if (milestone == lastMilestone) return false
            if (nowMillis - lastSpokenAt < minGapMillis) return false
        }
        lastSpokenAt = nowMillis
        lastMilestone = milestone
        lastText = text
        return true
    }

    fun reset() {
        lastSpokenAt = Long.MIN_VALUE / 2
        lastMilestone = null
        lastText = null
    }
}

/**
 * Conversational chat vs task. Greetings/smalltalk get instant natural
 * replies locally; general questions go to the provider; anything that
 * sounds like doing something on the phone runs the same task engine.
 */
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
 * Conversational dispatch (owner clarification): talk AND do at the
 * same time. A spoken/typed command dispatches execution immediately
 * (cursor/task) while the natural reply is shown/spoken in parallel —
 * never chat-only, never waiting for the conversation to end.
 * Barge-in follow-ups adapt the running task; "stop" halts it.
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

    fun plan(text: String, mode: AssistantMode, taskRunning: Boolean): ConversationalPlan {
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
                // Reply and execution start together, in every talking
                // mode; Quiet dispatches with bubble only, no speech.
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

    /** Short natural acknowledgement, spoken/shown while work starts. */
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
