package app.letsdive.core.voice

import app.letsdive.core.voice.DeepgramProtocol.DeepgramMessage
import app.letsdive.core.voice.DeepgramProtocol.FallbackTarget
import app.letsdive.core.voice.DeepgramProtocol.VoiceFailureKind
import app.letsdive.core.voice.DeepgramProtocol.VoiceReplyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * Deepgram protocol: documented endpoints/params only, mocked server
 * messages, sentence splitting, fallback decisions, Quiet/Voice.
 * No network, no key, no live Deepgram call.
 */
class DeepgramProtocolTest {

    // ---- URLs / headers / bodies ------------------------------------

    @Test fun listenUrlCarriesDocumentedParams() {
        val url = DeepgramProtocol.listenUrl()
        assertTrue(url.startsWith("wss://api.deepgram.com/v1/listen?"))
        assertTrue(url.contains("model=nova-3"))
        assertTrue(url.contains("interim_results=true"))
        assertTrue(url.contains("endpointing=300"))
        assertTrue(url.contains("utterance_end_ms=1000"))
        assertTrue(url.contains("smart_format=true"))
        assertTrue(url.contains("encoding=linear16"))
        assertTrue(url.contains("sample_rate=16000"))
        // No key ever rides in a URL.
        assertFalse(url.contains("Token"))
    }

    @Test fun utteranceEndClampedToDocumentedMinimum() {
        val url = DeepgramProtocol.listenUrl(
            DeepgramProtocol.ListenConfig(utteranceEndMillis = 200),
        )
        assertTrue(url.contains("utterance_end_ms=1000"))
    }

    @Test fun languageOmittedByDefaultAndEncodedWhenSet() {
        assertFalse(DeepgramProtocol.listenUrl().contains("language="))
        val url = DeepgramProtocol.listenUrl(
            DeepgramProtocol.ListenConfig(language = "multi"),
        )
        assertTrue(url.contains("language=multi"))
    }

    @Test fun speakUrlIsRawPcm24k() {
        val url = DeepgramProtocol.speakUrl()
        assertTrue(
            url.startsWith("https://api.deepgram.com/v1/speak?"),
        )
        assertTrue(url.contains("model=aura-2-thalia-en"))
        assertTrue(url.contains("encoding=linear16"))
        assertTrue(url.contains("sample_rate=24000"))
        // Documented value; without it the REST default is a WAV
        // container, which must not reach a raw-PCM player.
        assertTrue(url.contains("container=none"))
    }

    @Test fun authorizationUsesTokenScheme() {
        assertEquals(
            "Token abc123",
            DeepgramProtocol.authorizationHeader("abc123"),
        )
    }

    @Test fun speakBodyEscapesText() {
        assertEquals(
            "{\"text\":\"Say \\\"hi\\\"\\nnow\"}",
            DeepgramProtocol.speakRequestBody("Say \"hi\"\nnow"),
        )
    }

    @Test fun controlMessagesAreDocumentedShapes() {
        assertEquals(
            "{\"type\":\"KeepAlive\"}",
            DeepgramProtocol.KEEP_ALIVE_MESSAGE,
        )
        assertEquals(
            "{\"type\":\"CloseStream\"}",
            DeepgramProtocol.CLOSE_STREAM_MESSAGE,
        )
        assertEquals(
            "{\"type\":\"Finalize\"}",
            DeepgramProtocol.FINALIZE_MESSAGE,
        )
    }

    // ---- Message parsing (mocked server frames) ----------------------

    @Test fun parsesInterimResult() {
        val message = DeepgramProtocol.parseMessage(
            """
            {"type":"Results","channel_index":[0,1],"duration":1.24,
             "start":0.0,"is_final":false,"speech_final":false,
             "channel":{"alternatives":[
               {"transcript":"open you","confidence":0.91,
                "words":[{"word":"open","start":0.1,"end":0.4,
                          "confidence":0.99}]}]},
             "metadata":{"request_id":"req-1"}}
            """.trimIndent(),
        )
        val results = message as DeepgramMessage.Results
        assertEquals("open you", results.transcript)
        assertFalse(results.isFinal)
        assertFalse(results.speechFinal)
        assertEquals(0.91, results.confidence!!, 0.0001)
        assertEquals(1.24, results.durationSeconds!!, 0.0001)
        assertFalse(results.fromFinalize)
    }

    @Test fun parsesFinalSpeechFinalResult() {
        val message = DeepgramProtocol.parseMessage(
            """
            {"type":"Results","duration":2.0,"start":1.0,
             "is_final":true,"speech_final":true,"from_finalize":true,
             "channel":{"alternatives":[
               {"transcript":"Open YouTube and search Techno Gamer.",
                "confidence":0.98,"words":[]}]}}
            """.trimIndent(),
        )
        val results = message as DeepgramMessage.Results
        assertEquals(
            "Open YouTube and search Techno Gamer.",
            results.transcript,
        )
        assertTrue(results.isFinal)
        assertTrue(results.speechFinal)
        assertTrue(results.fromFinalize)
    }

    @Test fun finalSegmentWithoutSpeechFinalStillCounts() {
        // Long utterances produce is_final segments with
        // speech_final=false; dropping them loses words.
        val message = DeepgramProtocol.parseMessage(
            """
            {"type":"Results","is_final":true,"speech_final":false,
             "channel":{"alternatives":[
               {"transcript":"first half","confidence":0.9}]}}
            """.trimIndent(),
        )
        val results = message as DeepgramMessage.Results
        assertTrue(results.isFinal)
        assertFalse(results.speechFinal)
        assertEquals("first half", results.transcript)
    }

    @Test fun parsesUtteranceEndSpeechStartedAndMetadata() {
        val end = DeepgramProtocol.parseMessage(
            """{"type":"UtteranceEnd","channel":[0,1],
                "last_word_end":4.52}""",
        ) as DeepgramMessage.UtteranceEnd
        assertEquals(4.52, end.lastWordEndSeconds!!, 0.0001)

        val started = DeepgramProtocol.parseMessage(
            """{"type":"SpeechStarted","channel":[0,1],
                "timestamp":0.42}""",
        ) as DeepgramMessage.SpeechStarted
        assertEquals(0.42, started.timestampSeconds!!, 0.0001)

        val metadata = DeepgramProtocol.parseMessage(
            """{"type":"Metadata","request_id":"req-9",
                "duration":12.5,"channels":1}""",
        ) as DeepgramMessage.Metadata
        assertEquals("req-9", metadata.requestId)
        assertEquals(12.5, metadata.durationSeconds!!, 0.0001)
        assertEquals(1, metadata.channels)
    }

    @Test fun malformedAndUnknownMessagesNeverThrow() {
        assertTrue(
            DeepgramProtocol.parseMessage("not json")
                is DeepgramMessage.Malformed,
        )
        assertTrue(
            DeepgramProtocol.parseMessage("[1,2,3]")
                is DeepgramMessage.Malformed,
        )
        assertTrue(
            DeepgramProtocol.parseMessage(
                """{"type":"Results","channel":{}}""",
            ) is DeepgramMessage.Malformed,
        )
        val unknown = DeepgramProtocol.parseMessage(
            """{"type":"SomethingNew","x":1}""",
        ) as DeepgramMessage.Unknown
        assertEquals("SomethingNew", unknown.type)
    }

    // ---- Sentence splitting ------------------------------------------

    @Test fun splitsPlainSentences() {
        assertEquals(
            listOf(
                "Done.",
                "I opened YouTube.",
                "Searching for Techno Gamer now!",
                "Anything else?",
            ),
            DeepgramProtocol.splitSentences(
                "Done. I opened YouTube. " +
                    "Searching for Techno Gamer now! Anything else?",
            ),
        )
    }

    @Test fun abbreviationsAndDecimalsDoNotSplit() {
        assertEquals(
            listOf(
                "Dr. Sharma paid 3.5 lakh, e.g. in cash.",
                "It worked.",
            ),
            DeepgramProtocol.splitSentences(
                "Dr. Sharma paid 3.5 lakh, e.g. in cash. It worked.",
            ),
        )
    }

    @Test fun streamingFeedHoldsTrailingTerminator() {
        val splitter = DeepgramProtocol.SentenceSplitter()
        // "3." might become "3.5" in the next chunk: hold it.
        assertEquals(
            emptyList<String>(),
            splitter.feed("The price is 3."),
        )
        assertEquals(
            listOf("The price is 3.5 lakh."),
            splitter.feed("5 lakh. Done"),
        )
        assertEquals(listOf("Done"), splitter.flush())
    }

    @Test fun streamingFeedEmitsFirstSentenceEarly() {
        val splitter = DeepgramProtocol.SentenceSplitter()
        assertEquals(
            listOf("Opening YouTube now."),
            splitter.feed("Opening YouTube now. Then I will sear"),
        )
        assertEquals(
            listOf("Then I will search for it."),
            splitter.feed("ch for it."),
        )
        assertEquals(emptyList<String>(), splitter.flush())
    }

    @Test fun blankAndUnterminatedText() {
        assertEquals(
            emptyList<String>(),
            DeepgramProtocol.splitSentences("   "),
        )
        assertEquals(
            listOf("no punctuation at all"),
            DeepgramProtocol.splitSentences("no punctuation at all"),
        )
    }

    @Test fun veryLongSentenceSplitsAtClause() {
        val long = "word ".repeat(80).trim() + ", " +
            "more ".repeat(40).trim()
        val parts = DeepgramProtocol.splitSentences(long)
        assertTrue(parts.size >= 2)
        assertTrue(
            parts.all {
                it.length <= DeepgramProtocol.MAX_SENTENCE_CHARS + 5
            },
        )
    }

    // ---- Fallback decisions ------------------------------------------

    @Test fun authAndBillingFallBackAndDisable() {
        for (status in listOf(401, 402, 403)) {
            val decision = DeepgramProtocol
                .decideFallbackForHttpStatus(status)
            assertEquals(FallbackTarget.ON_DEVICE, decision.target)
            assertTrue(decision.disableUntilKeyOrAccountChange)
            assertFalse(decision.retryableLater)
            assertEquals(0L, decision.retryDelayMillis)
        }
        assertEquals(
            VoiceFailureKind.UNAUTHORIZED,
            DeepgramProtocol.classifyHttpStatus(401),
        )
        assertEquals(
            VoiceFailureKind.PAYMENT_REQUIRED,
            DeepgramProtocol.classifyHttpStatus(402),
        )
        assertEquals(
            VoiceFailureKind.FORBIDDEN,
            DeepgramProtocol.classifyHttpStatus(403),
        )
    }

    @Test fun rateLimitFallsBackForThisTurnOnly() {
        val decision = DeepgramProtocol.decideFallbackForHttpStatus(
            status = 429,
            retryAfterMillis = 12_000L,
        )
        assertEquals(VoiceFailureKind.RATE_LIMITED, decision.kind)
        assertEquals(FallbackTarget.ON_DEVICE, decision.target)
        assertTrue(decision.retryableLater)
        assertFalse(decision.disableUntilKeyOrAccountChange)
        assertEquals(12_000L, decision.retryDelayMillis)
    }

    @Test fun transientFailuresRetryOnceThenFallBack() {
        for (status in listOf(500, 502, 503)) {
            val first = DeepgramProtocol
                .decideFallbackForHttpStatus(status, attempt = 0)
            assertEquals(
                FallbackTarget.RETRY_DEEPGRAM, first.target,
            )
            val second = DeepgramProtocol
                .decideFallbackForHttpStatus(status, attempt = 1)
            assertEquals(FallbackTarget.ON_DEVICE, second.target)
            assertFalse(second.disableUntilKeyOrAccountChange)
        }
        val network = DeepgramProtocol.decideFallback(
            kind = DeepgramProtocol.classifyError(IOException("boom")),
            attempt = 0,
        )
        assertEquals(VoiceFailureKind.NETWORK, network.kind)
        assertEquals(FallbackTarget.RETRY_DEEPGRAM, network.target)
    }

    @Test fun otherProviderPreferredWhenConfigured() {
        val decision = DeepgramProtocol.decideFallbackForHttpStatus(
            status = 401,
            hasOtherProvider = true,
        )
        assertEquals(FallbackTarget.OTHER_PROVIDER, decision.target)
    }

    @Test fun noKeyConfiguredFallsBackImmediately() {
        val decision = DeepgramProtocol.decideFallback(
            VoiceFailureKind.NO_KEY_CONFIGURED,
        )
        assertEquals(FallbackTarget.ON_DEVICE, decision.target)
        assertTrue(decision.disableUntilKeyOrAccountChange)
    }

    // ---- Quiet / Voice ------------------------------------------------

    @Test fun quietNeverSpeaksVoiceSpeaksRealText() {
        assertFalse(
            DeepgramProtocol.shouldSpeak(
                VoiceReplyMode.QUIET, "Done, opened it.",
            ),
        )
        assertTrue(
            DeepgramProtocol.shouldSpeak(
                VoiceReplyMode.VOICE, "Done, opened it.",
            ),
        )
        assertFalse(
            DeepgramProtocol.shouldSpeak(VoiceReplyMode.VOICE, "  "),
        )
        assertFalse(
            DeepgramProtocol.shouldSpeak(VoiceReplyMode.VOICE, ""),
        )
    }

    @Test fun unknownStoredModeDefaultsToQuiet() {
        assertEquals(
            VoiceReplyMode.QUIET, VoiceReplyMode.fromName(null),
        )
        assertEquals(
            VoiceReplyMode.QUIET, VoiceReplyMode.fromName("LOUD"),
        )
        assertEquals(
            VoiceReplyMode.VOICE, VoiceReplyMode.fromName("VOICE"),
        )
    }

    // ---- Usage estimate ------------------------------------------------

    @Test fun usageUnitsAreMinutesAndCharacters() {
        assertEquals(
            1.5,
            DeepgramProtocol.estimateSttUsage(90_000L).sttMinutes,
            0.0001,
        )
        // 60 s of 16 kHz PCM16 mono = 1_920_000 bytes = 1 minute.
        assertEquals(
            1.0,
            DeepgramProtocol
                .estimateSttUsageFromPcmBytes(1_920_000L).sttMinutes,
            0.0001,
        )
        assertEquals(
            11,
            DeepgramProtocol
                .estimateTtsUsage(listOf("Hello.", "World")).ttsCharacters,
        )
        val combined = DeepgramProtocol.estimateSttUsage(60_000L) +
            DeepgramProtocol.estimateTtsUsage(listOf("Hi"))
        assertEquals(1.0, combined.sttMinutes, 0.0001)
        assertEquals(2, combined.ttsCharacters)
    }
}
