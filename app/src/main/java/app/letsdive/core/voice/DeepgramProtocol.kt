package app.letsdive.core.voice

import app.letsdive.core.provider.ChatJson
import app.letsdive.core.provider.JsonParser
import java.io.IOException
import java.net.URLEncoder

/**
 * Deepgram voice protocol (pure Kotlin, JVM-tested; no Android types).
 *
 * Documented endpoints only — nothing here is invented:
 * - Streaming STT: `wss://api.deepgram.com/v1/listen` with query params
 *   `model=nova-3`, `interim_results=true`, `endpointing=<ms>`,
 *   `utterance_end_ms=<ms>` (documented minimum 1000, requires interim
 *   results), `smart_format=true`, `encoding=linear16`,
 *   `sample_rate=16000`. Auth header: `Authorization: Token <key>`
 *   (scheme is "Token", not "Bearer"). Audio is sent as binary
 *   WebSocket frames; control messages are JSON text frames
 *   (`KeepAlive`, `Finalize`, `CloseStream`). Server messages are JSON
 *   text frames: `Results` (with `is_final` / `speech_final`),
 *   `UtteranceEnd`, `SpeechStarted`, and a final `Metadata`.
 * - Batch TTS: `POST https://api.deepgram.com/v1/speak` with query
 *   params `model=aura-2-thalia-en`, `encoding=linear16`,
 *   `sample_rate=24000`, `container=none`, JSON body `{"text": ...}`,
 *   same `Authorization: Token <key>` header. `container=none` is a
 *   documented value and is required here: the documented REST default
 *   container for linear16 is `wav`, and a WAV header must not be fed
 *   to a raw-PCM player. With `none` the response body is raw
 *   little-endian PCM16 samples, streamable as it arrives.
 *
 * The API key is only ever passed through [authorizationHeader]; it is
 * never stored in this object, never put in a URL, and must never be
 * logged by callers.
 */
object DeepgramProtocol {

    const val LISTEN_HOST = "api.deepgram.com"
    const val LISTEN_PATH = "/v1/listen"
    const val SPEAK_URL = "https://api.deepgram.com/v1/speak"

    const val STT_MODEL = "nova-3"
    const val TTS_MODEL = "aura-2-thalia-en"

    /** Mic format streamed to /v1/listen: PCM16 mono. */
    const val STT_SAMPLE_RATE_HZ = 16_000
    const val STT_CHANNELS = 1
    const val STT_BYTES_PER_SAMPLE = 2

    /** PCM format returned by /v1/speak: PCM16 mono. */
    const val TTS_SAMPLE_RATE_HZ = 24_000
    const val TTS_CHANNELS = 1
    const val TTS_BYTES_PER_SAMPLE = 2

    /**
     * Silence (ms) after which Deepgram marks `speech_final=true`.
     * The documented default is 10 ms, which fragments normal speech;
     * 300 ms is the usual conversational value. Whole-command holding
     * is still done locally by [VoiceEndpointing.Accumulator] — this
     * only decides segment boundaries, never dispatch.
     */
    const val DEFAULT_ENDPOINTING_MILLIS = 300

    /** Documented minimum for `utterance_end_ms` is 1000. */
    const val MIN_UTTERANCE_END_MILLIS = 1_000
    const val DEFAULT_UTTERANCE_END_MILLIS = 1_000

    /** Send `KeepAlive` at least this often while no audio flows. */
    const val KEEP_ALIVE_INTERVAL_MILLIS = 4_000L

    data class ListenConfig(
        val model: String = STT_MODEL,
        /**
         * BCP-47 tag (e.g. "en", "hi", or "multi" on nova-3).
         * Null omits the parameter and uses the server default; the
         * caller decides, this layer does not guess the owner's
         * language mix.
         */
        val language: String? = null,
        val endpointingMillis: Int = DEFAULT_ENDPOINTING_MILLIS,
        val utteranceEndMillis: Int = DEFAULT_UTTERANCE_END_MILLIS,
        val smartFormat: Boolean = true,
        val interimResults: Boolean = true,
    )

    /** Path + query for the listen WebSocket upgrade request. */
    fun listenPathAndQuery(config: ListenConfig = ListenConfig()): String {
        val params = mutableListOf(
            "model" to config.model,
            "encoding" to "linear16",
            "sample_rate" to STT_SAMPLE_RATE_HZ.toString(),
            "channels" to STT_CHANNELS.toString(),
            "interim_results" to config.interimResults.toString(),
            "endpointing" to config.endpointingMillis.coerceAtLeast(0)
                .toString(),
            "utterance_end_ms" to config.utteranceEndMillis
                .coerceAtLeast(MIN_UTTERANCE_END_MILLIS).toString(),
            "smart_format" to config.smartFormat.toString(),
        )
        config.language?.takeIf { it.isNotBlank() }?.let {
            params += "language" to it
        }
        return LISTEN_PATH + "?" + params.joinToString("&") { (k, v) ->
            "${encode(k)}=${encode(v)}"
        }
    }

    fun listenUrl(config: ListenConfig = ListenConfig()): String =
        "wss://$LISTEN_HOST" + listenPathAndQuery(config)

    /** Full /v1/speak URL for raw PCM16 output at 24 kHz. */
    fun speakUrl(model: String = TTS_MODEL): String =
        SPEAK_URL +
            "?model=${encode(model)}" +
            "&encoding=linear16" +
            "&sample_rate=$TTS_SAMPLE_RATE_HZ" +
            "&container=none"

    /**
     * Value for the `Authorization` header. Callers must not log the
     * returned string.
     */
    fun authorizationHeader(apiKey: String): String = "Token $apiKey"

    // Documented control messages (JSON text frames).
    const val KEEP_ALIVE_MESSAGE = "{\"type\":\"KeepAlive\"}"
    const val FINALIZE_MESSAGE = "{\"type\":\"Finalize\"}"
    const val CLOSE_STREAM_MESSAGE = "{\"type\":\"CloseStream\"}"

    /** JSON body for POST /v1/speak. */
    fun speakRequestBody(text: String): String =
        "{\"text\":${ChatJson.quote(text)}}"

    private fun encode(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())
            .replace("+", "%20")

    // -----------------------------------------------------------------
    // Server message parsing. Never throws: anything unexpected comes
    // back as [DeepgramMessage.Malformed] or [DeepgramMessage.Unknown]
    // so a bad frame can never crash the listening loop.
    // -----------------------------------------------------------------

    sealed interface DeepgramMessage {

        /**
         * One transcript segment. [isFinal] means this segment's text
         * is frozen and will not be revised (it can fire mid-utterance);
         * [speechFinal] means the endpointer heard enough silence to
         * consider the phrase over. Consumers must accumulate every
         * final segment and must not treat [speechFinal] alone as the
         * whole utterance.
         */
        data class Results(
            val transcript: String,
            val isFinal: Boolean,
            val speechFinal: Boolean,
            val confidence: Double?,
            val startSeconds: Double?,
            val durationSeconds: Double?,
            val fromFinalize: Boolean,
        ) : DeepgramMessage

        /** Silence after the last word reached `utterance_end_ms`. */
        data class UtteranceEnd(
            val lastWordEndSeconds: Double?,
        ) : DeepgramMessage

        data class SpeechStarted(
            val timestampSeconds: Double?,
        ) : DeepgramMessage

        /** Sent once at stream end, after CloseStream drains. */
        data class Metadata(
            val requestId: String?,
            val durationSeconds: Double?,
            val channels: Int?,
        ) : DeepgramMessage

        /** A well-formed message whose `type` we do not consume. */
        data class Unknown(val type: String?) : DeepgramMessage

        /** Not parseable as a Deepgram message at all. */
        data class Malformed(val reason: String) : DeepgramMessage
    }

    fun parseMessage(json: String): DeepgramMessage {
        val root = try {
            JsonParser(json).parseValue()
        } catch (e: Exception) {
            return DeepgramMessage.Malformed(
                "unparseable JSON (${e.javaClass.simpleName})",
            )
        }
        val obj = root as? Map<*, *>
            ?: return DeepgramMessage.Malformed("message is not an object")
        return when (val type = obj["type"] as? String) {
            "Results" -> parseResults(obj)
            "UtteranceEnd" -> DeepgramMessage.UtteranceEnd(
                lastWordEndSeconds = (obj["last_word_end"] as? Number)
                    ?.toDouble(),
            )
            "SpeechStarted" -> DeepgramMessage.SpeechStarted(
                timestampSeconds = (obj["timestamp"] as? Number)
                    ?.toDouble(),
            )
            "Metadata" -> DeepgramMessage.Metadata(
                requestId = obj["request_id"] as? String,
                durationSeconds = (obj["duration"] as? Number)?.toDouble(),
                channels = (obj["channels"] as? Number)?.toInt(),
            )
            else -> DeepgramMessage.Unknown(type)
        }
    }

    private fun parseResults(obj: Map<*, *>): DeepgramMessage {
        val channel = obj["channel"] as? Map<*, *>
            ?: return DeepgramMessage.Malformed("Results without channel")
        val alternatives = channel["alternatives"] as? List<*>
            ?: return DeepgramMessage.Malformed(
                "Results without alternatives",
            )
        val first = alternatives.firstOrNull() as? Map<*, *>
            ?: return DeepgramMessage.Malformed(
                "Results with empty alternatives",
            )
        return DeepgramMessage.Results(
            transcript = first["transcript"] as? String ?: "",
            isFinal = obj["is_final"] as? Boolean ?: false,
            speechFinal = obj["speech_final"] as? Boolean ?: false,
            confidence = (first["confidence"] as? Number)?.toDouble(),
            startSeconds = (obj["start"] as? Number)?.toDouble(),
            durationSeconds = (obj["duration"] as? Number)?.toDouble(),
            fromFinalize = obj["from_finalize"] as? Boolean ?: false,
        )
    }

    // -----------------------------------------------------------------
    // Usage estimate. Units only (audio minutes, TTS characters) —
    // no prices are baked in, because rates change and a stale price
    // presented as fact is worse than no price.
    // -----------------------------------------------------------------

    data class UsageEstimate(
        /** Minutes of audio streamed to STT. */
        val sttMinutes: Double,
        /** Characters sent to TTS. */
        val ttsCharacters: Int,
    ) {
        operator fun plus(other: UsageEstimate): UsageEstimate =
            UsageEstimate(
                sttMinutes = sttMinutes + other.sttMinutes,
                ttsCharacters = ttsCharacters + other.ttsCharacters,
            )
    }

    fun estimateSttUsage(audioMillis: Long): UsageEstimate =
        UsageEstimate(
            sttMinutes = audioMillis.coerceAtLeast(0L) / 60_000.0,
            ttsCharacters = 0,
        )

    /** Usage for raw PCM16 mono bytes captured at [STT_SAMPLE_RATE_HZ]. */
    fun estimateSttUsageFromPcmBytes(byteCount: Long): UsageEstimate {
        val bytesPerSecond =
            STT_SAMPLE_RATE_HZ * STT_CHANNELS * STT_BYTES_PER_SAMPLE
        val seconds = byteCount.coerceAtLeast(0L).toDouble() /
            bytesPerSecond
        return UsageEstimate(sttMinutes = seconds / 60.0, ttsCharacters = 0)
    }

    fun estimateTtsUsage(texts: Iterable<String>): UsageEstimate =
        UsageEstimate(
            sttMinutes = 0.0,
            ttsCharacters = texts.sumOf { it.length },
        )

    // -----------------------------------------------------------------
    // Failure classification + fallback decision.
    //
    // Rule: the owner is never left with a dead mic or a silent reply
    // because Deepgram said no. Auth/billing failures fall back
    // immediately and stay off Deepgram until the key/account changes;
    // rate limits fall back for this turn; transient server/network
    // failures get one retry, then fall back.
    // -----------------------------------------------------------------

    enum class VoiceFailureKind {
        /** 401 — key missing/invalid. */
        UNAUTHORIZED,

        /** 402 — no credit / billing problem. */
        PAYMENT_REQUIRED,

        /** 403 — key lacks access to this model/feature. */
        FORBIDDEN,

        /** 429 — rate limited. */
        RATE_LIMITED,

        /** Any 5xx from Deepgram. */
        SERVER_ERROR,

        /** Socket/TLS/DNS/timeout — no HTTP status at all. */
        NETWORK,

        /** Any other HTTP status. */
        OTHER_HTTP,

        /** WebSocket closed by the server with an error code. */
        STREAM_CLOSED,

        /** No key configured locally; no request was even attempted. */
        NO_KEY_CONFIGURED,
    }

    enum class FallbackTarget {
        /** Retry Deepgram once (transient failure). */
        RETRY_DEEPGRAM,

        /** Use another configured voice provider. */
        OTHER_PROVIDER,

        /** Use the on-device recogniser / TTS. */
        ON_DEVICE,

        /** Nothing else available; surface the problem. */
        NONE,
    }

    data class FallbackDecision(
        val kind: VoiceFailureKind,
        val target: FallbackTarget,
        /** True when retrying Deepgram later could succeed as-is. */
        val retryableLater: Boolean,
        /**
         * True when Deepgram must stay disabled until the key or
         * account changes (401/402/403) — retrying every turn would
         * just fail every turn.
         */
        val disableUntilKeyOrAccountChange: Boolean,
        /** Suggested wait before a Deepgram retry; 0 = no retry. */
        val retryDelayMillis: Long,
        /** Plain-language line safe to show the owner. No key material. */
        val userMessage: String,
    )

    fun classifyHttpStatus(status: Int): VoiceFailureKind = when (status) {
        401 -> VoiceFailureKind.UNAUTHORIZED
        402 -> VoiceFailureKind.PAYMENT_REQUIRED
        403 -> VoiceFailureKind.FORBIDDEN
        429 -> VoiceFailureKind.RATE_LIMITED
        in 500..599 -> VoiceFailureKind.SERVER_ERROR
        else -> VoiceFailureKind.OTHER_HTTP
    }

    /** IOException (socket/TLS/timeout) classifies as NETWORK. */
    fun classifyError(error: Throwable): VoiceFailureKind =
        if (error is IOException) {
            VoiceFailureKind.NETWORK
        } else {
            VoiceFailureKind.OTHER_HTTP
        }

    /**
     * Decide what to do after a Deepgram failure.
     *
     * @param attempt 0 for the first failure of this turn; a transient
     *   failure is retried once, so attempt >= 1 falls back.
     * @param hasOtherProvider whether another cloud voice provider is
     *   configured; otherwise the fallback is on-device.
     * @param retryAfterMillis server-provided Retry-After, if any.
     */
    fun decideFallback(
        kind: VoiceFailureKind,
        attempt: Int = 0,
        hasOtherProvider: Boolean = false,
        retryAfterMillis: Long? = null,
    ): FallbackDecision {
        val fallback = if (hasOtherProvider) {
            FallbackTarget.OTHER_PROVIDER
        } else {
            FallbackTarget.ON_DEVICE
        }
        return when (kind) {
            VoiceFailureKind.UNAUTHORIZED,
            VoiceFailureKind.NO_KEY_CONFIGURED,
            -> FallbackDecision(
                kind = kind,
                target = fallback,
                retryableLater = false,
                disableUntilKeyOrAccountChange = true,
                retryDelayMillis = 0L,
                userMessage = "Deepgram key was not accepted; " +
                    "using fallback voice. Check the key in settings.",
            )
            VoiceFailureKind.PAYMENT_REQUIRED -> FallbackDecision(
                kind = kind,
                target = fallback,
                retryableLater = false,
                disableUntilKeyOrAccountChange = true,
                retryDelayMillis = 0L,
                userMessage = "Deepgram account has no credit; " +
                    "using fallback voice.",
            )
            VoiceFailureKind.FORBIDDEN -> FallbackDecision(
                kind = kind,
                target = fallback,
                retryableLater = false,
                disableUntilKeyOrAccountChange = true,
                retryDelayMillis = 0L,
                userMessage = "Deepgram key cannot use this voice model; " +
                    "using fallback voice.",
            )
            VoiceFailureKind.RATE_LIMITED -> FallbackDecision(
                kind = kind,
                target = fallback,
                retryableLater = true,
                disableUntilKeyOrAccountChange = false,
                retryDelayMillis = (retryAfterMillis ?: 5_000L)
                    .coerceIn(1_000L, 120_000L),
                userMessage = "Deepgram is rate-limiting; " +
                    "using fallback voice for now.",
            )
            VoiceFailureKind.SERVER_ERROR,
            VoiceFailureKind.NETWORK,
            VoiceFailureKind.STREAM_CLOSED,
            -> if (attempt <= 0) {
                FallbackDecision(
                    kind = kind,
                    target = FallbackTarget.RETRY_DEEPGRAM,
                    retryableLater = true,
                    disableUntilKeyOrAccountChange = false,
                    retryDelayMillis = 800L,
                    userMessage = "Deepgram connection hiccup; retrying.",
                )
            } else {
                FallbackDecision(
                    kind = kind,
                    target = fallback,
                    retryableLater = true,
                    disableUntilKeyOrAccountChange = false,
                    retryDelayMillis = 5_000L,
                    userMessage = "Deepgram unreachable; " +
                        "using fallback voice.",
                )
            }
            VoiceFailureKind.OTHER_HTTP -> FallbackDecision(
                kind = kind,
                target = fallback,
                retryableLater = false,
                disableUntilKeyOrAccountChange = false,
                retryDelayMillis = 0L,
                userMessage = "Deepgram request failed; " +
                    "using fallback voice.",
            )
        }
    }

    /** Convenience: decide directly from an HTTP status code. */
    fun decideFallbackForHttpStatus(
        status: Int,
        attempt: Int = 0,
        hasOtherProvider: Boolean = false,
        retryAfterMillis: Long? = null,
    ): FallbackDecision = decideFallback(
        kind = classifyHttpStatus(status),
        attempt = attempt,
        hasOtherProvider = hasOtherProvider,
        retryAfterMillis = retryAfterMillis,
    )

    // -----------------------------------------------------------------
    // Quiet / Voice reply mode.
    // -----------------------------------------------------------------

    /**
     * Whether replies are spoken aloud. QUIET is the existing
     * behaviour (bubble text only, no voice reply); VOICE speaks the
     * reply. Listening is unaffected by this mode.
     */
    enum class VoiceReplyMode {
        QUIET,
        VOICE,
        ;

        companion object {
            /** Unknown/absent stored values mean QUIET (safe default). */
            fun fromName(name: String?): VoiceReplyMode =
                entries.firstOrNull { it.name == name } ?: QUIET
        }
    }

    /** True only in VOICE mode with something actually worth saying. */
    fun shouldSpeak(mode: VoiceReplyMode, text: String): Boolean =
        mode == VoiceReplyMode.VOICE && text.isNotBlank()

    // -----------------------------------------------------------------
    // Sentence splitting for streaming TTS.
    //
    // The reply text often arrives in chunks (LLM tokens). Speaking
    // sentence-by-sentence lets the first audio start while the rest
    // is still being written. A terminator at the very end of the
    // buffered text is held back (it might be a decimal point or an
    // abbreviation whose continuation has not arrived yet) until more
    // text or [SentenceSplitter.flush] settles it.
    // -----------------------------------------------------------------

    class SentenceSplitter(
        /** Hard cap: split even without a terminator past this length. */
        private val maxSentenceChars: Int = MAX_SENTENCE_CHARS,
    ) {
        private val buffer = StringBuilder()

        /** Feed one chunk; returns sentences now safe to speak. */
        fun feed(chunk: String): List<String> {
            buffer.append(chunk)
            return drain(final = false)
        }

        /** End of text: return whatever remains, as one last piece. */
        fun flush(): List<String> = drain(final = true)

        fun reset() {
            buffer.setLength(0)
        }

        val bufferedLength: Int get() = buffer.length

        private fun drain(final: Boolean): List<String> {
            val out = mutableListOf<String>()
            while (true) {
                val boundary = findBoundary(final) ?: break
                val sentence = buffer.substring(0, boundary).trim()
                buffer.delete(0, boundary)
                // Drop separator whitespace left at the head.
                var skip = 0
                while (skip < buffer.length && buffer[skip] == ' ') skip++
                if (skip > 0) buffer.delete(0, skip)
                if (sentence.isNotEmpty()) out += sentence
            }
            if (final) {
                val rest = buffer.toString().trim()
                buffer.setLength(0)
                if (rest.isNotEmpty()) out += rest
            }
            return out
        }

        /**
         * Index just past the end of the first complete sentence in
         * the buffer, or null if there is none yet.
         */
        private fun findBoundary(final: Boolean): Int? {
            val text = buffer
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '\n') {
                    // A blank line ends a spoken chunk; a single
                    // newline inside a sentence does not.
                    if (i + 1 < text.length && text[i + 1] == '\n') {
                        return i + 2
                    }
                    i++
                    continue
                }
                if (c in ".!?…") {
                    // Consume a run of terminators ("?!", "...").
                    var end = i + 1
                    while (end < text.length && text[end] in ".!?…") end++
                    // Consume closing quotes/brackets after it.
                    var after = end
                    while (after < text.length &&
                        text[after] in "\"'”’)]}"
                    ) {
                        after++
                    }
                    if (after >= text.length) {
                        // Terminator is the last thing we have: it may
                        // still turn out to be "3." + "5" or "Mr." +
                        // " Smith" once the next chunk lands. Hold it
                        // unless this is the final flush.
                        // Complete sentence ending the buffer emits
                        // now (streaming latency); hold only decimals
                        // and abbreviations that may continue.
                        return if (final || c != '.' ||
                            !isAbbreviationOrNumber(text, i)
                        ) after else null
                    }
                    val next = text[after]
                    if (next == ' ' || next == '\n' || next == '\t') {
                        if (c == '.' && isAbbreviationOrNumber(text, i)) {
                            i = end
                            continue
                        }
                        // Require a plausible sentence start after the
                        // space, unless flushing: avoids splitting on
                        // "e.g. this" style continuations.
                        var j = after
                        while (j < text.length && text[j] == ' ') j++
                        if (j >= text.length) {
                            return if (final) after else null
                        }
                        val start = text[j]
                        if (final || start.isUpperCase() ||
                            start.isDigit() || start in "\"'“‘([{"
                        ) {
                            return after
                        }
                        i = end
                        continue
                    }
                    // Terminator glued to more text ("3.5", "word.Next"
                    // with no space): only split the no-space capital
                    // case, never a decimal.
                    if (c == '.' && i > 0 && text[i - 1].isDigit() &&
                        next.isDigit()
                    ) {
                        i = end
                        continue
                    }
                    if (next.isUpperCase()) return after
                    i = end
                    continue
                }
                i++
            }
            // No terminator: enforce the length cap at a clause or
            // word boundary so one huge sentence cannot stall speech.
            if (text.length >= maxSentenceChars) {
                val window = text.substring(0, maxSentenceChars)
                val clause = window.lastIndexOfAny(
                    charArrayOf(',', ';', ':'),
                )
                if (clause > maxSentenceChars / 3) return clause + 1
                val space = window.lastIndexOf(' ')
                if (space > 0) return space
                return maxSentenceChars
            }
            return null
        }

        /** True when the '.' at [dot] ends "Mr." / "e.g." / "3." etc. */
        private fun isAbbreviationOrNumber(
            text: CharSequence,
            dot: Int,
        ): Boolean {
            if (dot >= 1 && text[dot - 1].isDigit()) return true
            // Single capital initial: "J. Smith".
            if (dot >= 1 && text[dot - 1].isUpperCase() &&
                (dot < 2 || text[dot - 2] == ' ')
            ) {
                return true
            }
            var start = dot
            while (start > 0 && (text[start - 1].isLetter() ||
                    text[start - 1] == '.')
            ) {
                start--
            }
            val word = text.substring(start, dot).lowercase()
            return word in ABBREVIATIONS
        }
    }

    /** One-shot split of a complete reply into speakable sentences. */
    fun splitSentences(text: String): List<String> {
        val splitter = SentenceSplitter()
        return splitter.feed(text) + splitter.flush()
    }

    const val MAX_SENTENCE_CHARS = 280

    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "sr", "jr", "st", "vs",
        "etc", "e.g", "i.e", "approx", "fig", "no", "vol", "pp",
        "a.m", "p.m", "u.s", "u.k",
    )
}
