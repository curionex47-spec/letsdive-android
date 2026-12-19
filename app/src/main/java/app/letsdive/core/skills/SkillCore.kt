package app.letsdive.core.skills

import app.letsdive.core.memory.MemoryRedactor as Redactor
import java.security.MessageDigest

/** Phase 8: versioned skills, adapters, drift, learning, roles. Pure/JVM-tested.
 * Skills are DATA (guidance injected into the prompt), never code: execution
 * still goes through the verified agent loop step by step. Quarantined,
 * stale or disabled skills are never matched/injected. */

enum class SkillTrust { BUILT_IN, APPROVED, TASK_TEMPORARY, QUARANTINED, DRAFT, TESTING, DISABLED, REJECTED, STALE }
enum class SkillRisk { LOW, MEDIUM, HIGH, CRITICAL }

data class SkillDefinition(
    val id: String,
    val name: String,
    val version: Int,
    val purpose: String,
    val triggers: List<String>,
    val targetApp: String = "",
    val preconditions: List<String> = emptyList(),
    val steps: List<String>,
    val selectorStrategy: String = "viewId > contentDescription > text/class > fresh coordinates; refuse ambiguity",
    val risk: SkillRisk = SkillRisk.LOW,
    val verification: List<String>,
    val failureRecovery: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
    val provenance: String = "built-in",
    val trust: SkillTrust = SkillTrust.BUILT_IN,
    val lastValidatedAtMillis: Long = 0,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    // ---- Manifest v2 (Phase B, §4); defaults keep legacy records valid ----
    val category: String = "general",
    val negativeTriggers: List<String> = emptyList(),
    val capabilitiesRequired: List<String> = emptyList(),
    val capabilitiesOptional: List<String> = emptyList(),
    val sideEffects: List<String> = emptyList(),
    val approvalPolicy: String = "risk-based",
    val dataClassification: String = "GENERAL",
    val networkPolicy: String = "local-or-approved-cloud",
    val licence: String = "UNKNOWN",
    val enabled: Boolean = true,
    val missCount: Int = 0,
    val lastError: String = "",
    val ownerNotes: String = "",
    val schemaVersion: Int = 2,
    val semver: String = "",
) {
    val versionLabel: String get() = semver.ifBlank { "$version.0.0" }
    val usable: Boolean get() = enabled &&
        (trust == SkillTrust.BUILT_IN || trust == SkillTrust.APPROVED ||
            trust == SkillTrust.TASK_TEMPORARY)
}

object SkillValidator {
    private val ID = Regex("[a-z0-9][a-z0-9._-]{2,63}")
    fun validate(s: SkillDefinition): List<String> = buildList {
        if (!ID.matches(s.id)) add("id must be lowercase slug 3-64 chars")
        if (s.name.isBlank() || s.name.length > 80) add("name required (<=80)")
        if (s.version < 1) add("version must be >=1")
        if (s.purpose.isBlank()) add("purpose required")
        if (s.triggers.isEmpty() || s.triggers.any { it.isBlank() }) add("at least one trigger required")
        if (s.steps.isEmpty() || s.steps.size > 40) add("1-40 steps required")
        if (s.steps.any { it.length > 300 }) add("step too long (>300)")
        if (s.verification.isEmpty()) add("verification conditions required")
        val all = (listOf(s.name, s.purpose) + s.steps + s.triggers).joinToString(" ").lowercase()
        // Skill packs must never smuggle arbitrary commands / exfiltration.
        listOf("rm -rf", "curl ", "wget ", "exec(", "shell", "send password", "otp", "api key", "http://", "https://")
            .filter { it in all }.forEach { add("forbidden content in skill: '$it'") }
    }
    fun isValid(s: SkillDefinition) = validate(s).isEmpty()
}

object BuiltInSkills {
    val core: List<SkillDefinition> = listOf(
        SkillDefinition(
            id = "builtin.open-app-and-search", name = "Open app and search", version = 1,
            purpose = "Open a named app and run an in-app search",
            triggers = listOf("open", "search", "find in", "look up"),
            preconditions = listOf("accessibility connected", "target app installed"),
            steps = listOf(
                "Open the target app by label or package; wait for its main screen",
                "Locate the search field/icon semantically; tap it",
                "Type the query exactly as the owner gave it",
                "Submit search (search/enter affordance) and wait for results",
                "Verify results screen shows the query or matching items before reporting",
            ),
            verification = listOf("results visible and related to query", "no login wall unreported"),
            failureRecovery = listOf("if search affordance missing, scroll top / check overflow menu once, then report"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.compose-and-review-send", name = "Compose and review before send", version = 1,
            purpose = "Draft a message/post/reply and stop at the review card before sending",
            triggers = listOf("reply", "post", "send", "message", "comment", "tweet"),
            preconditions = listOf("correct conversation/thread open", "owner text or approved draft"),
            steps = listOf(
                "Verify the exact recipient/thread on screen matches the task",
                "Tap compose field, type the exact approved text",
                "Do NOT tap send/post directly: declare the send action so the review card shows exact content",
                "After approval and send, verify the message appears in the thread/feed",
            ),
            risk = SkillRisk.HIGH,
            verification = listOf("sent content visible verbatim", "recipient/thread unchanged"),
            failureRecovery = listOf("if thread ambiguous, stop and ask; never guess recipient"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.settings-toggle", name = "Change a settings toggle", version = 1,
            purpose = "Find and change one named setting, verifying the new state",
            triggers = listOf("turn on", "turn off", "enable", "disable", "setting", "toggle"),
            steps = listOf(
                "Open the relevant Settings screen; use settings search when available",
                "Read the current toggle state from the semantic snapshot before touching it",
                "If already in the desired state, report done without tapping",
                "Tap the switch row once; re-observe and verify the new state",
            ),
            risk = SkillRisk.MEDIUM,
            verification = listOf("toggle state equals requested state on re-observation"),
            failureRecovery = listOf("if state did not change, do not tap repeatedly; report with screen evidence"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.file-attach", name = "Attach a file", version = 1,
            purpose = "Attach an owner-chosen file through the system picker",
            triggers = listOf("attach", "upload", "add file", "send file"),
            preconditions = listOf("owner picked the file", "compose/upload screen open"),
            steps = listOf(
                "Tap the attach/upload affordance",
                "In the system picker choose only the owner-named file; never browse unrelated files",
                "Verify the attachment chip/preview shows the correct file name and size",
                "Stop at review before any send/submit",
            ),
            risk = SkillRisk.MEDIUM,
            verification = listOf("attachment name matches owner file", "no extra attachments"),
            failureRecovery = listOf("if file not found in picker, stop and report; do not substitute"),
            permissions = listOf("accessibility"),
        ),
        // ---- Phase 11: many built-in skills, auto-selected/switched ----
        SkillDefinition(
            id = "builtin.youtube-search", name = "YouTube search", version = 2,
            purpose = "Search YouTube for exactly what the owner asked",
            triggers = listOf("youtube", "yt ", "search on youtube", "find a video"),
            targetApp = "com.google.android.youtube",
            steps = listOf(
                "Open YouTube and wait for the home feed or your last screen",
                "Tap the Search icon (magnifying glass, usually top right); never tap a random video first",
                "When the search box is focused, type the exact query with set_text",
                "Submit with the submit action (keyboard search key), not by tapping suggestions unless one matches exactly",
                "Wait for results; verify the results screen or search box still shows the query",
                "Report the top matching titles; open one only if the owner asked to play/open it",
            ),
            verification = listOf("results list visible", "query text matches the request"),
            failureRecovery = listOf(
                "if no Search icon, scroll to top and look again before anything else",
                "if typing did not land, tap the search box once and retype; never tap videos to escape",
                "if a sign-in or update prompt blocks search, dismiss only a clearly labelled close/skip, else report",
            ),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.youtube-play", name = "YouTube play", version = 2,
            purpose = "Find and play a video on YouTube",
            triggers = listOf("play on youtube", "play a video", "watch", "play song", "play music"),
            targetApp = "com.google.android.youtube",
            steps = listOf(
                "Search YouTube first (see YouTube search steps); never tap a random home-feed video",
                "On results, pick the first result whose title clearly matches the request",
                "Tap that result once and wait for the player",
                "Verify the player title matches; if an ad plays, wait or tap Skip ad when it appears",
            ),
            verification = listOf("player open", "playing title matches request"),
            failureRecovery = listOf("if the wrong video opened, go back once and choose the next matching result"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.whatsapp-review", name = "WhatsApp message review", version = 2,
            purpose = "Open the right WhatsApp chat, draft, and stop for review before sending",
            triggers = listOf("whatsapp", "message on whatsapp", "chat with"),
            targetApp = "com.whatsapp",
            steps = listOf(
                "Open WhatsApp; use its search to find the exact person or group named",
                "Verify the chat header name matches before typing anything",
                "Type the draft in the message box; do not tap send yourself",
                "Declare the send tap as external so the owner reviews exact text first",
                "After approval, verify the message appears in the thread",
            ),
            risk = SkillRisk.HIGH,
            verification = listOf("chat header matches recipient", "sent text visible verbatim"),
            failureRecovery = listOf("if two chats share a name, stop and ask; never guess the recipient"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.chrome-search", name = "Chrome search", version = 2,
            purpose = "Search the web in Chrome and read the top results",
            triggers = listOf("chrome", "google search", "search the web", "search online", "look it up"),
            targetApp = "com.android.chrome",
            steps = listOf(
                "Open Chrome; tap the address/search bar at the top",
                "Type the exact query and submit with the keyboard search key",
                "Wait for results; read titles and snippets from the screen",
                "Open a result only if asked or clearly needed; verify the page title after opening",
            ),
            verification = listOf("results visible for the query"),
            failureRecovery = listOf("if a tab chooser or sign-in prompt appears, choose a plain new tab or dismiss with a labelled close"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.gmail-compose-review", name = "Gmail write and review", version = 2,
            purpose = "Write an email in Gmail and stop for review before sending",
            triggers = listOf("gmail", "email", "mail to", "write a mail"),
            targetApp = "com.google.android.gm",
            steps = listOf(
                "Open Gmail and tap Compose",
                "Fill To, Subject and body exactly as asked; verify each field after typing",
                "Attach only files the owner named, verifying the attachment name",
                "Never tap Send directly: declare it external so the owner reviews first",
            ),
            risk = SkillRisk.HIGH,
            verification = listOf("recipient, subject and body match the request"),
            failureRecovery = listOf("if the recipient suggestion differs from the request, stop and ask"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.maps-directions", name = "Maps directions", version = 2,
            purpose = "Find a place or route in Maps and report time and distance",
            triggers = listOf("maps", "directions", "how far", "route to", "navigate"),
            targetApp = "com.google.android.apps.maps",
            steps = listOf(
                "Open Maps; tap the search bar and type the place exactly",
                "Pick the result whose name and area match; verify before tapping Directions",
                "Read travel time and distance for the asked mode; report them plainly",
                "Start navigation only if the owner asked to navigate",
            ),
            verification = listOf("place name matches", "time and distance read from screen"),
            failureRecovery = listOf("if several same-name places appear, report the options instead of guessing"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.play-store", name = "Play Store look-up", version = 2,
            purpose = "Find an app in the Play Store; install only with owner review",
            triggers = listOf("play store", "install app", "download app", "find app"),
            targetApp = "com.android.vending",
            steps = listOf(
                "Open Play Store; tap search and type the exact app name",
                "Verify developer name and rating on the matching result before opening it",
                "Report price honestly; a paid install is a payment and needs owner review",
                "Tap Install only after approval; verify progress or Open button after",
            ),
            risk = SkillRisk.MEDIUM,
            verification = listOf("app name and developer match"),
            failureRecovery = listOf("if look-alike apps appear, report them; never install a look-alike"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.form-fill", name = "Fill a form", version = 2,
            purpose = "Fill form fields carefully, verifying each one, submit only with review",
            triggers = listOf("form", "fill in", "sign up form", "application form", "details form"),
            steps = listOf(
                "Read every field label first; fill top to bottom, one field at a time",
                "After typing each field, re-observe and verify the value landed",
                "Never type passwords or payment details; stop and hand those fields to the owner",
                "Before any Submit, declare it external so the owner reviews the whole form",
            ),
            risk = SkillRisk.MEDIUM,
            verification = listOf("each filled field re-read and correct"),
            failureRecovery = listOf("if a field rejects input, read its error label and report it plainly"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.scroll-read-summarize", name = "Read and summarize", version = 2,
            purpose = "Scroll through content, read it, and summarize in simple words",
            triggers = listOf("summarize", "summarise", "read this", "what does it say", "tldr", "scroll and read"),
            steps = listOf(
                "Read the visible text first; note headings and key points",
                "Scroll one screen at a time, reading each new screen; stop at the end or when content repeats",
                "Never tap links while reading unless the owner asked to open them",
                "Summarize in simple words: main point, key facts, anything needing action",
            ),
            verification = listOf("summary covers the whole visible content, not just the top"),
            failureRecovery = listOf("if scrolling stops changing the screen, you are at the end; say so"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.files-find", name = "Find a file", version = 2,
            purpose = "Find a named file in Files/Downloads without changing anything",
            triggers = listOf("find file", "downloads", "my file", "where is the file"),
            steps = listOf(
                "Open Files or Downloads; use search with the exact file name when available",
                "Verify name, type and size before opening; report matches plainly",
                "Never delete, move or rename unless the owner explicitly asked and reviewed it",
            ),
            verification = listOf("file name and size reported from screen"),
            failureRecovery = listOf("if not found, check Recent and Downloads once, then report honestly"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.calendar-event", name = "Calendar event review", version = 2,
            purpose = "Create a calendar event and stop for review before saving",
            triggers = listOf("calendar", "event", "remind me", "schedule", "meeting"),
            steps = listOf(
                "Open Calendar; start a new event on the asked date",
                "Fill title, date, time and place exactly; re-read each field",
                "Saving invites or notifying people is external: declare it for owner review",
            ),
            risk = SkillRisk.MEDIUM,
            verification = listOf("title, date and time match the request"),
            failureRecovery = listOf("if date or time is ambiguous, ask instead of guessing"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.translate", name = "Translate text", version = 2,
            purpose = "Translate text the owner gave, keeping meaning and tone",
            triggers = listOf("translate", "in hindi", "in english", "meaning of"),
            steps = listOf(
                "Translate only the text the owner gave; keep names and numbers unchanged",
                "If a translation app is needed, type the exact text and read the result back",
                "Report the translation plainly; note any word that could mean two things",
            ),
            verification = listOf("translation covers the full input text"),
            failureRecovery = listOf("if the app result looks cut off, scroll or expand before reporting"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.shopping-compare", name = "Compare before buying", version = 2,
            purpose = "Compare products and prices; buying always needs owner review",
            triggers = listOf("buy", "price of", "compare", "shopping", "order"),
            steps = listOf(
                "Search the named shop or web for the exact product",
                "Compare price, rating and delivery from what is on screen; report honestly",
                "Add to cart or checkout is a payment path: declare it external for owner review",
                "Never enter payment details",
            ),
            risk = SkillRisk.HIGH,
            verification = listOf("prices read from screen, not guessed"),
            failureRecovery = listOf("if prices differ between screens, report both and where each was seen"),
            permissions = listOf("accessibility"),
        ),
        SkillDefinition(
            id = "builtin.read-notifications", name = "Check notifications", version = 2,
            purpose = "Read recent notifications and report what needs attention",
            triggers = listOf("notifications", "any messages", "what did i miss", "alerts"),
            steps = listOf(
                "Open the notification shade with a swipe down from the top",
                "Read app, sender and first line of each notification",
                "Report the important ones first; do not dismiss or reply unless asked",
            ),
            verification = listOf("each reported item was visible on screen"),
            failureRecovery = listOf("if the shade will not open, say so instead of guessing contents"),
            permissions = listOf("accessibility"),
        ),
    )
    val all: List<SkillDefinition> get() = core + ExpandedSkills.all
}

object SkillMatcher {
    /**
     * Intent -> best usable skill. Quarantined/draft/stale/disabled never
     * match. Phase 11: also weighs the foreground app and visible labels,
     * so the loop can auto-select and auto-switch skills mid-task (e.g.
     * generic search -> YouTube search once YouTube is in front).
     */
    fun match(
        task: String,
        skills: List<SkillDefinition>,
        packageName: String? = null,
        screenLabels: List<String> = emptyList(),
    ): SkillDefinition? = ranked(task, skills, packageName, screenLabels).firstOrNull()

    fun ranked(
        task: String,
        skills: List<SkillDefinition>,
        packageName: String? = null,
        screenLabels: List<String> = emptyList(),
    ): List<SkillDefinition> {
        val t = " " + task.lowercase() + " "
        val labels = screenLabels.joinToString(" ").lowercase()
        return skills.filter { it.usable && SkillValidator.isValid(it) }
            .map { s ->
                var score = s.triggers.count { trig -> trig.lowercase() in t } * 2
                if (packageName != null && s.targetApp == packageName) score += 5
                if (s.targetApp.isNotBlank() && s.targetApp.substringAfterLast('.') in t) score += 3
                if (labels.isNotBlank() &&
                    s.triggers.any { it.length > 4 && it.lowercase() in labels }
                ) score += 1
                s to score
            }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<SkillDefinition, Int>> { it.second }
                    .thenByDescending { it.first.successCount },
            )
            .map { it.first }
    }

    fun promptBlock(s: SkillDefinition): String = buildString {
        append("WORKFLOW GUIDE (skill ${s.id} v${s.version}, risk ${s.risk}): ${s.name}\n")
        append("Purpose: ${s.purpose}\n")
        if (s.preconditions.isNotEmpty()) append("Preconditions: ${s.preconditions.joinToString("; ")}\n")
        append("Steps:\n"); s.steps.forEachIndexed { i, st -> append("${i + 1}. $st\n") }
        append("Selectors: ${s.selectorStrategy}\n")
        append("Verify: ${s.verification.joinToString("; ")}\n")
        if (s.failureRecovery.isNotEmpty()) append("If stuck: ${s.failureRecovery.joinToString("; ")}\n")
        append("Guide only: still observe and verify every step; screen truth wins over the guide.")
    }.take(2_400)
}

/** Import/export pack: JSON body + SHA-256 checksum line. Tamper => reject. */
object SkillPack {
    const val HEADER = "LETSDIVE-SKILL-PACK v1"
    fun export(skills: List<SkillDefinition>): String {
        val body = skills.joinToString("\n") { encode(it) }
        return "$HEADER\nsha256=${sha256(body)}\n$body\n"
    }
    fun import(text: String): Result<List<SkillDefinition>> = runCatching {
        val lines = text.trim().lines()
        require(lines.size >= 3 && lines[0].trim() == HEADER) { "not a LETSDIVE skill pack" }
        val expected = lines[1].trim().removePrefix("sha256=")
        val body = lines.drop(2).joinToString("\n")
        require(sha256(body) == expected) { "checksum mismatch — pack tampered or corrupt" }
        val skills = lines.drop(2).filter { it.isNotBlank() }.map { decode(it) }
        require(skills.isNotEmpty() && skills.size <= 100) { "pack must contain 1-100 skills" }
        skills.forEach { s ->
            val errs = SkillValidator.validate(s)
            require(errs.isEmpty()) { "skill ${s.id} invalid: ${errs.joinToString()}" }
        }
        // Imported skills are ALWAYS quarantined until owner review.
        skills.map { it.copy(trust = SkillTrust.QUARANTINED, provenance = "imported (unreviewed)") }
    }
    fun markdown(s: SkillDefinition): String = buildString {
        append("# ${s.name}\n\n- id: `${s.id}` v${s.version}\n- trust: ${s.trust}\n- risk: ${s.risk}\n")
        append("- triggers: ${s.triggers.joinToString(", ")}\n\n${s.purpose}\n\n## Steps\n")
        s.steps.forEachIndexed { i, st -> append("${i + 1}. $st\n") }
        append("\n## Verification\n"); s.verification.forEach { append("- $it\n") }
    }
    fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }

    // Compact length-safe encoding (unit-separator fields, list items RS-joined).
    private const val FS = "\u001F"; private const val RS = "\u001E"
    fun encode(s: SkillDefinition): String = listOf(
        s.id, s.name, s.version.toString(), s.purpose, s.triggers.joinToString(RS),
        s.targetApp, s.preconditions.joinToString(RS), s.steps.joinToString(RS),
        s.selectorStrategy, s.risk.name, s.verification.joinToString(RS),
        s.failureRecovery.joinToString(RS), s.permissions.joinToString(RS),
        s.provenance, s.trust.name, s.lastValidatedAtMillis.toString(),
        s.successCount.toString(), s.failureCount.toString(),
    ).joinToString(FS) { it.replace(FS, " ").replace("\n", " ") }

    fun decode(line: String): SkillDefinition {
        val f = line.split(FS)
        require(f.size == 18) { "corrupt skill record (${f.size} fields)" }
        fun list(i: Int) = if (f[i].isEmpty()) emptyList() else f[i].split(RS)
        return SkillDefinition(
            id = f[0], name = f[1], version = f[2].toInt(), purpose = f[3],
            triggers = list(4), targetApp = f[5], preconditions = list(6), steps = list(7),
            selectorStrategy = f[8], risk = SkillRisk.valueOf(f[9]), verification = list(10),
            failureRecovery = list(11), permissions = list(12), provenance = f[13],
            trust = SkillTrust.valueOf(f[14]), lastValidatedAtMillis = f[15].toLong(),
            successCount = f[16].toInt(), failureCount = f[17].toInt(),
        )
    }
}

/** Learning: distil a successful trace into a DRAFT proposal. Never auto-activated. */
object SkillLearner {
    fun draftFromTrace(task: String, stepCaptions: List<String>, nowMillis: Long): SkillDefinition? {
        val steps = stepCaptions.map { Redactor.scrub(it).trim() }
            .filter { it.isNotBlank() }.distinct().take(20)
        if (steps.size < 3) return null
        val slug = task.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()
            .split(Regex("\\s+")).take(5).joinToString("-").ifBlank { "task" }
        return SkillDefinition(
            id = "learned.$slug.${nowMillis / 1000}",
            name = "Learned: ${Redactor.scrub(task).take(60)}",
            version = 1,
            purpose = "Distilled from a successful run of: ${Redactor.scrub(task).take(160)}",
            triggers = task.lowercase().split(Regex("\\W+")).filter { it.length > 3 }.distinct().take(6)
                .ifEmpty { listOf(slug) },
            steps = steps,
            verification = listOf("final screen matches the original successful outcome"),
            failureRecovery = listOf("if any step target is missing, stop and report (app may have changed)"),
            provenance = "learned from successful trace (owner review required)",
            trust = SkillTrust.DRAFT,
        )
    }
}

/** App adapter registry + drift detection. */
data class AppAdapter(
    val packageName: String,
    val label: String,
    val capabilities: List<String> = listOf("tap", "set-text", "scroll"),
    val knownSelectors: List<String> = emptyList(),
    val lastVerifiedAtMillis: Long = 0,
    val selectorHits: Int = 0,
    val selectorMisses: Int = 0,
    val stale: Boolean = false,
    val notes: String = "",
) {
    val missRate: Double get() =
        if (selectorHits + selectorMisses == 0) 0.0
        else selectorMisses.toDouble() / (selectorHits + selectorMisses)
}

object DriftDetector {
    const val MIN_SAMPLES = 8
    const val STALE_MISS_RATE = 0.5
    fun record(a: AppAdapter, hit: Boolean, nowMillis: Long): AppAdapter {
        val updated = a.copy(
            selectorHits = a.selectorHits + if (hit) 1 else 0,
            selectorMisses = a.selectorMisses + if (hit) 0 else 1,
            lastVerifiedAtMillis = if (hit) nowMillis else a.lastVerifiedAtMillis,
        )
        val samples = updated.selectorHits + updated.selectorMisses
        return updated.copy(stale = samples >= MIN_SAMPLES && updated.missRate >= STALE_MISS_RATE)
    }
    /** Owner revalidation resets counters after a successful guided check. */
    fun revalidate(a: AppAdapter, nowMillis: Long): AppAdapter =
        a.copy(selectorHits = 0, selectorMisses = 0, stale = false, lastVerifiedAtMillis = nowMillis)
    /** Skills targeting a stale adapter are marked stale (cannot silently control). */
    fun staleSkills(skills: List<SkillDefinition>, adapters: List<AppAdapter>): List<String> {
        val stalePkgs = adapters.filter { it.stale }.map { it.packageName }.toSet()
        return skills.filter { it.targetApp in stalePkgs && it.usable }.map { it.id }
    }
}

/** Planner/researcher/executor/reviewer prompt modes + shared locks (§11.3). */
enum class AgentRole { PLANNER, RESEARCHER, EXECUTOR, REVIEWER, RECOVERY }

object RolePrompts {
    fun systemSuffix(role: AgentRole): String = when (role) {
        AgentRole.PLANNER -> "ROLE: Planner. Decompose the goal into ordered, verifiable steps. Do not execute."
        AgentRole.RESEARCHER -> "ROLE: Researcher. Gather and cite evidence; mark unverified claims. Do not submit anything."
        AgentRole.EXECUTOR -> "ROLE: Executor. Perform exactly one verified action per step."
        AgentRole.REVIEWER -> "ROLE: Reviewer. Independently check the result against acceptance criteria; report PASS/FAIL with evidence."
        AgentRole.RECOVERY -> "ROLE: Recovery. Resume interrupted work; inspect before retrying to avoid duplicates."
    }
}

/** Single-executor lock: only one role may act/submit at a time. */
class RoleLock {
    private var holder: AgentRole? = null
    @Synchronized fun acquire(role: AgentRole): Boolean =
        if (holder == null || holder == role) { holder = role; true } else false
    @Synchronized fun release(role: AgentRole) { if (holder == role) holder = null }
    @Synchronized fun current(): AgentRole? = holder
}
