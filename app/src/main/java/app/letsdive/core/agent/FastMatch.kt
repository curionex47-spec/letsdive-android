package app.letsdive.core.agent

import app.letsdive.core.automation.NodeSnapshot
import app.letsdive.core.automation.ScreenSnapshot

/**
 * Deterministic label matching for the fast path: the owner says
 * "search dabao", "खोजें पर टैप करो" or "tap number three", and the
 * labelled control must be found locally, in milliseconds, without
 * asking a model — or honestly reported as ambiguous/absent.
 *
 * Clean-room ladder, strongest first: exact, normalized-exact
 * (case/punctuation/Devanagari/Hinglish folding), token-set,
 * prefix, all-query-tokens-contained, substring, token-overlap,
 * small edit distance. Ties at the top are REJECTED as ambiguous,
 * never broken by list order: tapping the wrong "Delete" is worse
 * than asking "which one — number one or number two?".
 *
 * Pure Kotlin; the clock is injected for timing records.
 */

/** How a label matched, strongest first. */
enum class MatchTier(val baseScore: Int) {
    EXACT(100),
    NORMALIZED_EXACT(95),
    TOKEN_SET(90),
    PREFIX(80),
    ALL_TOKENS_CONTAINED(75),
    SUBSTRING(65),
    TOKEN_OVERLAP(50),
    FUZZY_EDIT(40),
}

/** One scored label. [index] is the caller's index (node or list). */
data class LabelMatch(
    val index: Int,
    val label: String,
    val tier: MatchTier,
    val score: Int,
)

sealed interface FastMatchResult {
    /** One clear winner. */
    data class Matched(val match: LabelMatch) : FastMatchResult

    /** Top score shared: ask the owner, offer numbered choices. */
    data class Ambiguous(val candidates: List<LabelMatch>) : FastMatchResult

    /** Nothing close enough; hand over to the model with history. */
    data object NoMatch : FastMatchResult
}

/** Latency budgets for one deterministic fast-path step chain. */
object LatencyBudgets {
    const val SNAPSHOT_MS: Long = 120
    const val MATCH_MS: Long = 50
    const val DISPATCH_MS: Long = 100
    const val VERIFY_MS: Long = 600

    /** Snapshot + match + dispatch: tap must land inside this. */
    const val TAP_CHAIN_MS: Long = SNAPSHOT_MS + MATCH_MS + DISPATCH_MS

    /** Whole fast-path step including post-action verification. */
    const val STEP_TOTAL_MS: Long = TAP_CHAIN_MS + VERIFY_MS
}

enum class FastStep(val budgetMs: Long) {
    SNAPSHOT(LatencyBudgets.SNAPSHOT_MS),
    MATCH(LatencyBudgets.MATCH_MS),
    DISPATCH(LatencyBudgets.DISPATCH_MS),
    VERIFY(LatencyBudgets.VERIFY_MS),
}

/** Timing of one executed step against its budget. */
data class StepTiming(
    val step: FastStep,
    val startedAtMillis: Long,
    val endedAtMillis: Long,
) {
    val durationMs: Long get() = (endedAtMillis - startedAtMillis).coerceAtLeast(0)
    val budgetMs: Long get() = step.budgetMs
    val withinBudget: Boolean get() = durationMs <= budgetMs
    val overByMs: Long get() = (durationMs - budgetMs).coerceAtLeast(0)
}

/** Ordered timing record for one fast-path attempt. */
data class TimingRecord(val steps: List<StepTiming> = emptyList()) {
    val totalMs: Long get() = steps.sumOf { it.durationMs }
    val withinStepBudget: Boolean get() = totalMs <= LatencyBudgets.STEP_TOTAL_MS
    val breaches: List<StepTiming> get() = steps.filter { !it.withinBudget }
    val slowest: StepTiming? get() = steps.maxByOrNull { it.durationMs }

    fun plus(timing: StepTiming): TimingRecord = copy(steps = steps + timing)

    fun summaryLine(): String {
        if (steps.isEmpty()) return "No fast-path steps timed."
        val parts = steps.joinToString(", ") {
            "${it.step.name.lowercase()} ${it.durationMs}ms" +
                if (it.withinBudget) "" else " (over by ${it.overByMs}ms)"
        }
        return "Fast path ${totalMs}ms: $parts."
    }
}

/** Injectable-clock step timer; one step open at a time. */
class StepTimer(private val clock: () -> Long) {
    private var openStep: FastStep? = null
    private var openSince: Long = 0
    private var record = TimingRecord()

    fun start(step: FastStep) {
        check(openStep == null) { "Step $openStep is still open" }
        openStep = step
        openSince = clock()
    }

    fun finish(step: FastStep): StepTiming {
        check(openStep == step) { "Step $step was not started" }
        val timing = StepTiming(step, openSince, clock())
        openStep = null
        record = record.plus(timing)
        return timing
    }

    /** Time [block] as [step], recording even when it throws. */
    fun <T> time(step: FastStep, block: () -> T): T {
        start(step)
        try {
            return block()
        } finally {
            finish(step)
        }
    }

    fun record(): TimingRecord = record
}

object FastMatch {

    /**
     * Match [query] against plain [labels]. Blank labels never
     * match. Indices in the result are positions in [labels].
     */
    fun match(query: String, labels: List<String>): FastMatchResult {
        val q = normalize(query)
        if (q.isEmpty()) return FastMatchResult.NoMatch
        val scored = labels.mapIndexedNotNull { index, label ->
            scoreLabel(query, q, label)?.let { (tier, score) ->
                LabelMatch(index, label, tier, score)
            }
        }
        return decide(scored)
    }

    /**
     * Match [query] against the tappable labelled nodes of a
     * snapshot. Invisible, disabled, password and unlabelled nodes
     * are never chosen; editable fields are excluded unless
     * [includeEditable] (searching for the field itself).
     */
    fun matchNodes(
        query: String,
        snapshot: ScreenSnapshot,
        includeEditable: Boolean = false,
    ): FastMatchResult {
        val q = normalize(query)
        if (q.isEmpty()) return FastMatchResult.NoMatch
        val scored = snapshot.nodes.mapNotNull { node ->
            if (!node.visible || !node.enabled || node.password) {
                return@mapNotNull null
            }
            if (node.editable && !includeEditable) return@mapNotNull null
            if (!node.clickable && !node.longClickable && !node.editable) {
                // Icon-only control: the label lives on a
                // non-clickable icon (contentDescription "Search")
                // inside a clickable parent, or the icon itself is
                // small and labelled. That is a real tap target —
                // excluding it was why "search dabao" could not find
                // YouTube's top-right Search. Static text (no
                // contentDescription, no clickable ancestor, large
                // bounds) still never matches.
                val iconOnly = !node.contentDescription.isNullOrBlank() &&
                    node.bounds.isUsable &&
                    (snapshot.clickableAncestor(node) != null ||
                        (node.bounds.width <= snapshot.screenWidth / 4 &&
                            node.bounds.height <= snapshot.screenHeight / 8))
                if (!iconOnly) return@mapNotNull null
            }
            val label = nodeLabel(node) ?: return@mapNotNull null
            scoreLabel(query, q, label)?.let { (tier, score) ->
                LabelMatch(node.index, label, tier, score)
            }
        }
        return decide(scored)
    }

    private fun nodeLabel(node: NodeSnapshot): String? =
        node.text?.takeIf { it.isNotBlank() }
            ?: node.contentDescription?.takeIf { it.isNotBlank() }

    /** Unique top score wins; a shared top score is ambiguous. */
    private fun decide(scored: List<LabelMatch>): FastMatchResult {
        if (scored.isEmpty()) return FastMatchResult.NoMatch
        val sorted = scored.sortedWith(
            compareByDescending<LabelMatch> { it.score }
                .thenBy { it.index },
        )
        val top = sorted.first()
        val tied = sorted.filter { it.score == top.score }
        return if (tied.size == 1) {
            FastMatchResult.Matched(top)
        } else {
            FastMatchResult.Ambiguous(tied)
        }
    }

    private fun scoreLabel(
        rawQuery: String,
        normalizedQuery: String,
        label: String,
    ): Pair<MatchTier, Int>? {
        if (label.isBlank()) return null
        if (rawQuery.trim() == label.trim()) {
            return MatchTier.EXACT to MatchTier.EXACT.baseScore
        }
        val n = normalize(label)
        if (n.isEmpty()) return null
        val qTokens = normalizedQuery.split(' ')
        val nTokens = n.split(' ')
        return when {
            normalizedQuery == n ->
                MatchTier.NORMALIZED_EXACT to
                    MatchTier.NORMALIZED_EXACT.baseScore
            qTokens.toSet() == nTokens.toSet() ->
                MatchTier.TOKEN_SET to MatchTier.TOKEN_SET.baseScore
            n.startsWith(normalizedQuery) ->
                MatchTier.PREFIX to MatchTier.PREFIX.baseScore +
                    closenessBonus(normalizedQuery.length, n.length)
            qTokens.all { it in nTokens } ->
                MatchTier.ALL_TOKENS_CONTAINED to
                    MatchTier.ALL_TOKENS_CONTAINED.baseScore
            normalizedQuery in n ->
                MatchTier.SUBSTRING to MatchTier.SUBSTRING.baseScore
            else -> overlapOrFuzzy(qTokens, nTokens)
        }
    }

    /** Shorter labels that start with the query rank a little higher. */
    private fun closenessBonus(queryLength: Int, labelLength: Int): Int =
        if (labelLength == 0) 0 else (queryLength * 5 / labelLength)

    private fun overlapOrFuzzy(
        qTokens: List<String>,
        nTokens: List<String>,
    ): Pair<MatchTier, Int>? {
        val shared = qTokens.count { it in nTokens }
        // At least half the query's words must be present, and a
        // single-word query never matches on overlap alone.
        if (qTokens.size > 1 && shared * 2 >= qTokens.size && shared > 0) {
            return MatchTier.TOKEN_OVERLAP to
                MatchTier.TOKEN_OVERLAP.baseScore + shared
        }
        // Small typo tolerance, single best distance only; equal
        // distances tie at the same score and are rejected above.
        val q = qTokens.joinToString(" ")
        val n = nTokens.joinToString(" ")
        val limit = when {
            q.length >= 8 -> 2
            q.length >= 4 -> 1
            else -> 0
        }
        if (limit == 0) return null
        val distance = editDistance(q, n, limit)
        return if (distance in 1..limit) {
            MatchTier.FUZZY_EDIT to
                MatchTier.FUZZY_EDIT.baseScore - distance
        } else {
            null
        }
    }

    /** Levenshtein distance, early-exiting above [limit]. */
    internal fun editDistance(a: String, b: String, limit: Int): Int {
        if (kotlin.math.abs(a.length - b.length) > limit) return limit + 1
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            var rowMin = current[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + cost,
                )
                rowMin = minOf(rowMin, current[j])
            }
            if (rowMin > limit) return limit + 1
            previous = current
        }
        return previous[b.length]
    }

    // ---- numbered disambiguation -----------------------------------

    /**
     * Parse a numbered choice reply — "tap number three", "3rd
     * one", "teesra wala", "तीसरा", "नंबर तीन", "number ३" — into a
     * 0-based index into [optionCount] options. Null when no single
     * in-range number is present; two different numbers are
     * ambiguous and also return null.
     */
    fun parseNumberedChoice(utterance: String, optionCount: Int): Int? {
        if (optionCount <= 0) return null
        val found = mutableSetOf<Int>()
        // Raw tokens: filler removal would eat "one"/"do" (= two).
        val tokens = rawTokens(utterance)
        for ((i, token) in tokens.withIndex()) {
            // "the second one": trailing "one" is a noun, not 1.
            if (token == "one" && i > 0 &&
                numberValue(tokens[i - 1]) != null
            ) continue
            numberValue(token)?.let { found += it }
        }
        val only = found.singleOrNull() ?: return null
        return (only - 1).takeIf { it in 0 until optionCount }
    }

    /** Value of one number token (digit, word, ordinal), or null. */
    fun numberValue(token: String): Int? {
        val t = foldDigits(token.lowercase().trim('.', ',', '!', '?'))
        t.toIntOrNull()?.let { return it.takeIf { v -> v in 1..99 } }
        ORDINAL_SUFFIX.matchEntire(t)?.let { m ->
            return m.groupValues[1].toIntOrNull()
                ?.takeIf { v -> v in 1..99 }
        }
        return NUMBER_WORDS[t]
    }

    private val ORDINAL_SUFFIX = Regex("""(\d+)(?:st|nd|rd|th)""")

    // ---- normalization ----------------------------------------------

    /**
     * Fold a label or query to comparable form: lowercase,
     * Devanagari digits to ASCII, common Devanagari/Hinglish UI
     * words to their English label word, action/filler verbs
     * dropped ("tap", "dabao", "कृपया"), punctuation removed.
     */
    fun normalize(text: String): String =
        tokenize(text).joinToString(" ")

    private fun rawTokens(text: String): List<String> =
        foldDigits(text.lowercase())
            .split(TOKEN_SPLIT)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    fun tokenize(text: String): List<String> =
        rawTokens(text)
            .flatMap { token ->
                val folded = WORD_FOLDS[token] ?: token
                folded.split(' ')
            }
            .filter { it.isNotEmpty() && it !in FILLER_WORDS }

    private val TOKEN_SPLIT = Regex("""[^\p{L}\p{M}\p{N}]+""")

    private fun foldDigits(text: String): String = buildString {
        for (ch in text) {
            append(
                when (ch) {
                    in '०'..'९' -> '0' + (ch - '०')
                    else -> ch
                },
            )
        }
    }

    /** Words that carry the action, not the target label. */
    private val FILLER_WORDS = setOf(
        "tap", "click", "press", "touch", "select", "choose", "hit",
        "please", "kripya", "zara", "jara", "bhai", "wala", "wali",
        "wale", "one", "option", "number", "no", "num",
        "dabao", "dabaa", "chhuo", "karo", "kar", "do", "par", "pe", "jao", "ja",
        "ko", "ka", "ki", "ke", "the", "a", "an", "on", "in",
        "कृपया", "दबाओ", "दबाएं", "छुओ", "करो", "पर", "को", "का", "टैप", "क्लिक",
        "की", "के", "वाला", "वाली", "वाले", "नंबर", "नम्बर",
    )

    /**
     * Devanagari and Hinglish UI words folded to the English word
     * most apps label the control with. Multi-word folds expand.
     */
    private val WORD_FOLDS = mapOf(
        // search / find
        "खोजें" to "search", "खोजो" to "search", "ढूंढो" to "search",
        "ढूँढो" to "search", "khojo" to "search", "dhoondo" to "search",
        "dhundo" to "search", "talash" to "search",
        // open / close / back / next
        "खोलें" to "open", "खोलो" to "open", "kholo" to "open",
        "बंद" to "close", "band" to "close",
        "वापस" to "back", "wapas" to "back", "peeche" to "back",
        "आगे" to "next", "aage" to "next",
        "रद्द" to "cancel", "radd" to "cancel",
        "हटाएं" to "delete", "हटाओ" to "delete", "hatao" to "delete",
        "मिटाएं" to "delete", "mitao" to "delete",
        // send / call / message
        "भेजें" to "send", "भेजो" to "send", "bhejo" to "send",
        "कॉल" to "call",
        "संदेश" to "message", "sandesh" to "message",
        // settings / home / profile
        "सेटिंग्स" to "settings", "सेटिंग" to "settings",
        "घर" to "home", "ghar" to "home",
        "प्रोफ़ाइल" to "profile", "प्रोफाइल" to "profile",
        // media
        "वीडियो" to "video", "फोटो" to "photo", "tasveer" to "photo",
        "कैमरा" to "camera", "गाना" to "song", "gaana" to "song",
        "संगीत" to "music", "sangeet" to "music",
        "चलाओ" to "play", "chalao" to "play", "bajao" to "play",
        "रोको" to "pause", "roko" to "pause",
        // yes / no / ok / save / share / download
        "हाँ" to "yes", "हां" to "yes", "haan" to "yes",
        "नहीं" to "no", "nahi" to "no", "nahin" to "no",
        "ठीक" to "ok", "theek" to "ok", "thik" to "ok",
        "सहेजें" to "save", "सहेजो" to "save", "sahejo" to "save",
        "साझा" to "share", "saajha" to "share",
        "डाउनलोड" to "download",
        "जोड़ें" to "add", "जोड़ो" to "add", "jodo" to "add",
        "नया" to "new", "naya" to "new",
        "सभी" to "all", "sabhi" to "all", "sab" to "all",
    )

    /** English, Hinglish and Devanagari number words and ordinals. */
    private val NUMBER_WORDS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4,
        "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "thirteen" to 13, "fourteen" to 14, "fifteen" to 15,
        "sixteen" to 16, "seventeen" to 17, "eighteen" to 18,
        "nineteen" to 19, "twenty" to 20,
        "first" to 1, "second" to 2, "third" to 3, "fourth" to 4,
        "fifth" to 5, "sixth" to 6, "seventh" to 7, "eighth" to 8,
        "ninth" to 9, "tenth" to 10,
        // Hinglish cardinals
        "ek" to 1, "do" to 2, "teen" to 3, "chaar" to 4, "char" to 4,
        "paanch" to 5, "panch" to 5, "chhe" to 6, "chhah" to 6,
        "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10,
        "gyarah" to 11, "barah" to 12, "terah" to 13,
        "chaudah" to 14, "pandrah" to 15, "solah" to 16,
        "satrah" to 17, "atharah" to 18, "unnees" to 19,
        "bees" to 20,
        // Hinglish ordinals
        "pehla" to 1, "pahla" to 1, "dusra" to 2, "doosra" to 2,
        "teesra" to 3, "tisra" to 3, "chautha" to 4,
        "paanchva" to 5, "panchva" to 5, "chhatha" to 6,
        "saatva" to 7, "aathva" to 8, "nauva" to 9, "dasva" to 10,
        // Devanagari cardinals
        "एक" to 1, "दो" to 2, "तीन" to 3, "चार" to 4,
        "पाँच" to 5, "पांच" to 5, "छह" to 6, "सात" to 7,
        "आठ" to 8, "नौ" to 9, "दस" to 10, "ग्यारह" to 11,
        "बारह" to 12, "तेरह" to 13, "चौदह" to 14, "पंद्रह" to 15,
        "सोलह" to 16, "सत्रह" to 17, "अठारह" to 18,
        "उन्नीस" to 19, "बीस" to 20,
        // Devanagari ordinals
        "पहला" to 1, "पहली" to 1, "दूसरा" to 2, "दूसरी" to 2,
        "तीसरा" to 3, "तीसरी" to 3, "चौथा" to 4, "चौथी" to 4,
        "पाँचवाँ" to 5, "पांचवां" to 5, "छठा" to 6,
        "सातवाँ" to 7, "आठवाँ" to 8, "नौवाँ" to 9, "दसवाँ" to 10,
    )
}
