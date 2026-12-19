package app.letsdive.core.agent

import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.provider.JsonParser

/**
 * Structured JSON action protocol between LETSDIVE and the provider model
 * (owner directive: full end-to-end agent loop). Pure logic, JVM-tested.
 * Full documentation: docs/AGENT_PROTOCOL.md.
 *
 * The model receives the task, a compact semantic screen listing (indexed
 * elements, password contents already redacted at capture), and step
 * history. It must reply with exactly one JSON object:
 *
 *   {"action":"tap","element":12,"caption":"Opening Search","reason":"..."}
 *
 * Actions: tap, long_press, swipe (direction), scroll (direction),
 * set_text (element+text), back, home, open_app (package or label),
 * wait (seconds), done (summary), fail (reason).
 *
 * Safety: unknown/invalid actions are a safe stop, never a guess-tap.
 * External send/post/submit/payment/delete actions are classified for a
 * point-of-action review card with the exact content; everything else
 * flows autonomously within the step budget.
 */

enum class AgentActionType {
    TAP, LONG_PRESS, SWIPE, SCROLL, SET_TEXT, BACK, HOME, OPEN_APP,
    WAIT, DONE, FAIL,
}

data class AgentAction(
    val type: AgentActionType,
    val elementIndex: Int? = null,
    val text: String? = null,
    val direction: String? = null,
    val appPackage: String? = null,
    val appLabel: String? = null,
    val waitSeconds: Int? = null,
    val caption: String,
    val reason: String = "",
    /** Model-declared external effect: send/post/submit/payment/delete. */
    val externalEffect: String? = null,
) {
    /** Stable signature for loop detection. */
    val signature: String
        get() = "${type.name}|${elementIndex ?: ""}|${direction ?: ""}|" +
            "${appPackage ?: appLabel ?: ""}|${text?.take(40) ?: ""}"

    /**
     * Point-of-action review is required only for external effects:
     * sending/posting/submitting content, payments, deletions. The model
     * declares [externalEffect]; LETSDIVE also infers it from target labels
     * (see [ConfirmationPolicy]) so a silent model cannot skip review.
     */
    val declaredExternal: Boolean
        get() = externalEffect?.lowercase() in
            setOf("send", "post", "submit", "payment", "delete", "publish")
}

sealed interface ActionParseResult {
    data class Parsed(val action: AgentAction) : ActionParseResult
    data class Invalid(val problem: String) : ActionParseResult
}

object AgentProtocol {

    const val SYSTEM_PROMPT: String =
        "You are LETSDIVE, an autonomous Android agent operating the user's phone " +
            "through accessibility. Each turn you receive the task, the current " +
            "screen as indexed elements, and history. Reply with EXACTLY ONE JSON " +
            "object and nothing else. Schema: " +
            "{\"action\":\"tap|long_press|swipe|scroll|set_text|back|home|open_app|wait|done|fail\"," +
            "\"element\":<index or null>,\"text\":<string or null>," +
            "\"direction\":\"up|down|left|right or null\"," +
            "\"package\":<android package or null>,\"app\":<app label or null>," +
            "\"seconds\":<int or null>,\"caption\":\"<short user-visible step>\"," +
            "\"reason\":\"<brief>\",\"external\":\"send|post|submit|payment|delete|publish or null\"}. " +
            "Rules: act only on listed element indexes; never invent coordinates; " +
            "set_text only into editable elements; declare \"external\" whenever the " +
            "action sends, posts, submits, pays, publishes or deletes anything; " +
            "never enter passwords, OTPs or payment details — use fail instead; " +
            "use done with caption as the summary when the task is complete; " +
            "use fail when blocked. One action per reply."

    /** Compact screen listing for the model. Bounded and redacted upstream. */
    fun renderScreen(snapshot: ScreenSnapshot, maxElements: Int = 80): String {
        val sb = StringBuilder()
        sb.append("App: ").append(snapshot.packageName ?: "unknown")
        snapshot.windowTitle?.let { sb.append(" | Window: ").append(it.take(80)) }
        sb.append("\nKeyboard visible: ").append(snapshot.keyboardVisible)
        if (snapshot.truncated) sb.append("\n(Note: element list truncated)")
        sb.append("\nElements:")
        var shown = 0
        for (node in snapshot.nodes) {
            if (shown >= maxElements) break
            if (!node.visible) continue
            val interactive = node.clickable || node.longClickable ||
                node.editable || node.scrollable
            val labelled = !node.text.isNullOrBlank() ||
                !node.contentDescription.isNullOrBlank()
            if (!interactive && !labelled) continue
            sb.append("\n[").append(node.index).append("] ")
            sb.append(node.label.take(90).replace('\n', ' '))
            val traits = mutableListOf<String>()
            if (node.clickable) traits += "tap"
            if (node.longClickable) traits += "long-press"
            if (node.editable) traits += "editable"
            if (node.scrollable) traits += "scrollable"
            if (node.password) traits += "PASSWORD-never-touch"
            if (!node.enabled) traits += "disabled"
            node.className?.substringAfterLast('.')?.let { traits += it }
            if (traits.isNotEmpty()) sb.append(" (").append(traits.joinToString(", ")).append(")")
            shown++
        }
        if (shown == 0) sb.append("\n(no readable elements)")
        return sb.toString()
    }

    fun buildUserPrompt(
        task: String,
        snapshot: ScreenSnapshot,
        history: List<String>,
        step: Int,
        stepLimit: Int,
    ): String = buildString {
        append("Task: ").append(task)
        append("\nStep ").append(step).append(" of ").append(stepLimit).append(".")
        if (history.isNotEmpty()) {
            append("\nHistory (most recent last):")
            history.takeLast(12).forEach { append("\n- ").append(it.take(160)) }
        }
        append("\n\nCurrent screen:\n").append(renderScreen(snapshot))
        append("\n\nReply with one JSON action object only.")
    }

    /**
     * Extract and validate one action. Tolerates code fences and prose
     * around the JSON (first balanced object wins); anything else is
     * Invalid so the loop can attempt one repair, then stop safely.
     */
    fun parseAction(raw: String): ActionParseResult {
        val json = extractJsonObject(raw)
            ?: return ActionParseResult.Invalid("no JSON object in model reply")
        val parsed = runCatching { JsonParser(json).parseValue() }.getOrNull()
            ?: return ActionParseResult.Invalid("model reply is not valid JSON")
        val map = parsed as? Map<*, *>
            ?: return ActionParseResult.Invalid("model reply JSON is not an object")
        fun str(key: String): String? =
            (map[key] as? String)?.trim()?.ifEmpty { null }
        fun int(key: String): Int? = when (val v = map[key]) {
            is Number -> v.toInt()
            is String -> v.toIntOrNull()
            else -> null
        }
        val actionName = str("action")?.lowercase()
            ?: return ActionParseResult.Invalid("missing \"action\"")
        val type = when (actionName) {
            "tap", "click" -> AgentActionType.TAP
            "long_press", "longpress" -> AgentActionType.LONG_PRESS
            "swipe" -> AgentActionType.SWIPE
            "scroll" -> AgentActionType.SCROLL
            "set_text", "type", "input" -> AgentActionType.SET_TEXT
            "back" -> AgentActionType.BACK
            "home" -> AgentActionType.HOME
            "open_app", "open" -> AgentActionType.OPEN_APP
            "wait" -> AgentActionType.WAIT
            "done", "complete", "finish" -> AgentActionType.DONE
            "fail", "blocked", "give_up" -> AgentActionType.FAIL
            else -> return ActionParseResult.Invalid("unknown action \"$actionName\"")
        }
        val caption = str("caption") ?: defaultCaption(type)
        val action = AgentAction(
            type = type,
            elementIndex = int("element"),
            text = str("text"),
            direction = str("direction")?.lowercase(),
            appPackage = str("package"),
            appLabel = str("app"),
            waitSeconds = int("seconds"),
            caption = caption.take(120),
            reason = (str("reason") ?: "").take(300),
            externalEffect = str("external"),
        )
        validate(action)?.let { return ActionParseResult.Invalid(it) }
        return ActionParseResult.Parsed(action)
    }

    private fun validate(action: AgentAction): String? = when (action.type) {
        AgentActionType.TAP, AgentActionType.LONG_PRESS ->
            if (action.elementIndex == null) "${action.type} needs an element index" else null
        AgentActionType.SET_TEXT -> when {
            action.elementIndex == null -> "set_text needs an element index"
            action.text == null -> "set_text needs text"
            else -> null
        }
        AgentActionType.SWIPE, AgentActionType.SCROLL ->
            if (action.direction !in setOf("up", "down", "left", "right")) {
                "${action.type} needs direction up/down/left/right"
            } else {
                null
            }
        AgentActionType.OPEN_APP ->
            if (action.appPackage == null && action.appLabel == null) {
                "open_app needs a package or app label"
            } else {
                null
            }
        else -> null
    }

    private fun defaultCaption(type: AgentActionType): String = when (type) {
        AgentActionType.TAP -> "Tapping…"
        AgentActionType.LONG_PRESS -> "Long-pressing…"
        AgentActionType.SWIPE -> "Swiping…"
        AgentActionType.SCROLL -> "Scrolling…"
        AgentActionType.SET_TEXT -> "Typing…"
        AgentActionType.BACK -> "Going back…"
        AgentActionType.HOME -> "Going home…"
        AgentActionType.OPEN_APP -> "Opening app…"
        AgentActionType.WAIT -> "Waiting…"
        AgentActionType.DONE -> "Done"
        AgentActionType.FAIL -> "Stopped"
    }

    /** First balanced {...} object, string-aware; null if none. */
    fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until raw.length) {
            val c = raw[i]
            when {
                escaped -> escaped = false
                c == '\\' && inString -> escaped = true
                c == '"' -> inString = !inString
                !inString && c == '{' -> depth++
                !inString && c == '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        return null
    }
}

/**
 * Confirmation policy: review card only for external send/post/submit/
 * payment/delete. Declared by the model OR inferred from the target
 * label, so the gate cannot be skipped by omission. Everything else is
 * autonomous.
 */
object ConfirmationPolicy {
    private val externalWords = listOf(
        "send", "post", "publish", "submit", "pay", "payment", "checkout",
        "buy now", "place order", "delete", "remove permanently", "transfer",
        "confirm order", "tweet", "share now",
    )

    fun requiresReview(action: AgentAction, targetLabel: String?): Boolean {
        if (action.declaredExternal) return true
        if (action.type != AgentActionType.TAP &&
            action.type != AgentActionType.LONG_PRESS
        ) {
            return false
        }
        val label = targetLabel?.lowercase() ?: return false
        return externalWords.any { word ->
            label == word || label.startsWith("$word ") ||
                label.contains(" $word ") || label.endsWith(" $word")
        }
    }

    /** Exact-content summary shown on the review card. */
    fun reviewSummary(action: AgentAction, targetLabel: String?): String = buildString {
        append(action.caption)
        targetLabel?.let { append("\nTarget: ").append(it) }
        action.text?.let { append("\nExact text: \"").append(it).append('"') }
        action.externalEffect?.let { append("\nEffect: ").append(it) }
        if (action.reason.isNotBlank()) append("\nWhy: ").append(action.reason)
    }
}
