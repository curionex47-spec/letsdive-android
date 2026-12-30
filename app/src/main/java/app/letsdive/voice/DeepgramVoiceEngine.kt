package app.letsdive.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import app.letsdive.core.voice.DeepgramProtocol
import app.letsdive.core.voice.DeepgramProtocol.DeepgramMessage
import app.letsdive.core.voice.DeepgramProtocol.FallbackDecision
import app.letsdive.core.voice.DeepgramProtocol.VoiceFailureKind
import app.letsdive.core.voice.DeepgramProtocol.VoiceReplyMode
import app.letsdive.core.voice.VoiceEndpointing
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.Socket
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocketFactory

/**
 * Deepgram voice engine: streaming STT in, sentence-streamed TTS out.
 *
 * STT: [AudioRecord] PCM16 mono 16 kHz streamed as binary frames over
 * a minimal in-file RFC 6455 WebSocket client (no new dependency) to
 * `wss://api.deepgram.com/v1/listen` (see [DeepgramProtocol] for the
 * documented parameters). Partials update live text only; final
 * segments accumulate in [VoiceEndpointing.Accumulator] and the WHOLE
 * command is dispatched after the same silence debounce as the
 * on-device recogniser — work never starts on a fragment. "Stop"
 * dispatches immediately, exactly as in [VoiceController].
 *
 * TTS: reply text is split into sentences ([DeepgramProtocol
 * .SentenceSplitter]); each sentence is one `POST /v1/speak` whose raw
 * PCM16 24 kHz response body is streamed into an [AudioTrack] as the
 * bytes arrive, so first audio does not wait for the full download.
 * Text can also be fed incrementally ([beginSpeech] / [feedSpeechText]
 * / [endSpeechText]) while an LLM is still writing.
 *
 * Barge-in: [stopSpeaking] flushes playback and drops queued
 * sentences immediately. While listening AND speaking, a non-blank
 * partial that is not just the echo of the sentence being spoken also
 * stops playback, so the owner can interrupt by talking.
 *
 * The API key is obtained from [apiKeyProvider] at connect/request
 * time, held only in a local variable, sent only in the
 * `Authorization` header, and never logged (this class does not log
 * at all). Failures are reported as a [FallbackDecision] so the caller
 * can switch to the on-device recogniser/TTS or another provider —
 * this engine never silently retries auth/billing failures.
 *
 * All callbacks are delivered on the main thread. Live behaviour is
 * NOT RUN until tested on a device with a real key.
 */
class DeepgramVoiceEngine(
    private val context: Context,
    private val apiKeyProvider: () -> String?,
    private val callbacks: Callbacks,
    private val listenConfig: DeepgramProtocol.ListenConfig =
        DeepgramProtocol.ListenConfig(),
    private val hasOtherProvider: Boolean = false,
) {

    data class Callbacks(
        /** Live bubble text (accumulated finals + current partial). */
        val onLiveText: (String) -> Unit = {},
        /** One frozen transcript segment (never dispatched alone). */
        val onFinalSegment: (String) -> Unit = {},
        /** Whole command after the silence debounce (or "stop" now). */
        val onCommand: (String) -> Unit = {},
        /** Deepgram heard the utterance end (utterance_end_ms). */
        val onUtteranceEnd: () -> Unit = {},
        val onListeningChanged: (Boolean) -> Unit = {},
        val onSpeakingChanged: (Boolean) -> Unit = {},
        /** A sentence started / finished playing. */
        val onSentenceSpoken: (String) -> Unit = {},
        val onLatency: (LatencySample) -> Unit = {},
        /** Usage units consumed (minutes / characters), per session. */
        val onUsage: (DeepgramProtocol.UsageEstimate) -> Unit = {},
        /** Deepgram failed; [decision] says where to fall back. */
        val onFailure: (FallbackDecision) -> Unit = {},
    )

    enum class LatencyEvent {
        /** startListening -> WebSocket handshake complete. */
        WS_CONNECT,

        /** startListening -> first partial transcript. */
        FIRST_PARTIAL,

        /** speak/feed -> first PCM byte written to AudioTrack. */
        TTS_FIRST_AUDIO,

        /** One sentence request -> its first PCM byte. */
        TTS_SENTENCE_FIRST_AUDIO,
    }

    data class LatencySample(val event: LatencyEvent, val millis: Long)

    private val mainHandler = Handler(Looper.getMainLooper())

    // ---- STT state ---------------------------------------------------
    private val listening = AtomicBoolean(false)
    private val accumulator = VoiceEndpointing.Accumulator()
    private var webSocket: Rfc6455Client? = null
    private var audioRecord: AudioRecord? = null
    private val lastAudioSentAtMillis = AtomicLong(0L)
    private val listenStartedAtMillis = AtomicLong(0L)
    private val firstPartialSeen = AtomicBoolean(false)
    private val sttAttempt = AtomicInteger(0)
    private val audioBytesSent = AtomicLong(0L)

    val isListening: Boolean get() = listening.get()

    val hasMicPermission: Boolean
        get() = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Start streaming listening. Returns a plain problem string when
     * it cannot start synchronously (no permission / no key), null
     * when the attempt is under way; asynchronous failures arrive via
     * [Callbacks.onFailure] with a fallback decision.
     */
    fun startListening(): String? {
        if (listening.get()) return null
        if (!hasMicPermission) {
            return "Microphone permission is not granted."
        }
        val apiKey = apiKeyProvider()?.takeIf { it.isNotBlank() }
        if (apiKey == null) {
            reportFailure(VoiceFailureKind.NO_KEY_CONFIGURED)
            return "No Deepgram key is configured."
        }
        listening.set(true)
        firstPartialSeen.set(false)
        audioBytesSent.set(0L)
        synchronized(accumulator) { accumulator.clear() }
        listenStartedAtMillis.set(System.currentTimeMillis())
        post { callbacks.onListeningChanged(true) }

        Thread({
            runSttSession(apiKey)
        }, "deepgram-stt").apply { isDaemon = true }.start()
        return null
    }

    /** Stop listening: CloseStream, stop mic, close socket. */
    fun stopListening() {
        if (!listening.getAndSet(false)) return
        try {
            webSocket?.sendText(DeepgramProtocol.CLOSE_STREAM_MESSAGE)
        } catch (_: Exception) {
            // Socket already gone; closing below is enough.
        }
        stopAudioRecord()
        webSocket?.close()
        webSocket = null
        reportSttUsage()
        post { callbacks.onListeningChanged(false) }
    }

    private fun runSttSession(apiKey: String) {
        val client = Rfc6455Client(
            host = DeepgramProtocol.LISTEN_HOST,
            pathAndQuery = DeepgramProtocol.listenPathAndQuery(listenConfig),
            authorization = DeepgramProtocol.authorizationHeader(apiKey),
        )
        try {
            val handshakeStarted = System.currentTimeMillis()
            client.connect()
            webSocket = client
            postLatency(
                LatencyEvent.WS_CONNECT,
                System.currentTimeMillis() - handshakeStarted,
            )
            sttAttempt.set(0)

            val micThread = Thread({ streamMicrophone(client) },
                "deepgram-mic").apply { isDaemon = true }
            val keepAliveThread = Thread({ keepAliveLoop(client) },
                "deepgram-keepalive").apply { isDaemon = true }
            val dispatchThread = Thread({ dispatchLoop() },
                "deepgram-dispatch").apply { isDaemon = true }
            micThread.start()
            keepAliveThread.start()
            dispatchThread.start()

            // Reader loop: blocks until close/error/stopListening.
            client.readLoop(
                onText = { handleServerMessage(it) },
                onClose = { code ->
                    if (listening.get()) {
                        // Server closed on us mid-session.
                        failListening(
                            VoiceFailureKind.STREAM_CLOSED,
                            closeCode = code,
                        )
                    }
                },
            )
        } catch (e: Rfc6455Client.HandshakeException) {
            if (listening.get()) {
                failListening(
                    DeepgramProtocol.classifyHttpStatus(e.statusCode),
                )
            }
        } catch (e: Exception) {
            if (listening.get()) {
                failListening(DeepgramProtocol.classifyError(e))
            }
        } finally {
            if (listening.get()) {
                // readLoop returned without an explicit stop.
                listening.set(false)
                stopAudioRecord()
                reportSttUsage()
                post { callbacks.onListeningChanged(false) }
            }
            client.close()
            if (webSocket === client) webSocket = null
        }
    }

    private fun failListening(kind: VoiceFailureKind, closeCode: Int = -1) {
        // 1008 = policy violation (e.g. bad audio/auth): do not retry.
        val effectiveKind = if (closeCode == 1008) {
            VoiceFailureKind.FORBIDDEN
        } else {
            kind
        }
        listening.set(false)
        stopAudioRecord()
        webSocket?.close()
        reportSttUsage()
        post { callbacks.onListeningChanged(false) }
        reportFailure(effectiveKind)
    }

    private fun reportFailure(kind: VoiceFailureKind) {
        val decision = DeepgramProtocol.decideFallback(
            kind = kind,
            attempt = sttAttempt.getAndIncrement(),
            hasOtherProvider = hasOtherProvider,
        )
        post { callbacks.onFailure(decision) }
    }

    private fun reportSttUsage() {
        val bytes = audioBytesSent.getAndSet(0L)
        if (bytes > 0L) {
            val usage = DeepgramProtocol
                .estimateSttUsageFromPcmBytes(bytes)
            post { callbacks.onUsage(usage) }
        }
    }

    // RECORD_AUDIO is checked in startListening() before this thread
    // starts, and a SecurityException is still caught below.
    @SuppressLint("MissingPermission")
    private fun streamMicrophone(client: Rfc6455Client) {
        val minBuffer = AudioRecord.getMinBufferSize(
            DeepgramProtocol.STT_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) {
            if (listening.get()) {
                failListening(VoiceFailureKind.OTHER_HTTP)
            }
            return
        }
        // VOICE_COMMUNICATION asks the platform for echo cancellation,
        // which is what makes talk-over (barge-in) usable while TTS
        // is playing through the speaker.
        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                DeepgramProtocol.STT_SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuffer, MIC_CHUNK_BYTES * 4),
            )
        } catch (_: SecurityException) {
            if (listening.get()) {
                failListening(VoiceFailureKind.FORBIDDEN)
            }
            return
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            if (listening.get()) {
                failListening(VoiceFailureKind.OTHER_HTTP)
            }
            return
        }
        audioRecord = record
        val chunk = ByteArray(MIC_CHUNK_BYTES)
        try {
            record.startRecording()
            while (listening.get()) {
                val read = record.read(chunk, 0, chunk.size)
                when {
                    read > 0 -> {
                        client.sendBinary(chunk, read)
                        audioBytesSent.addAndGet(read.toLong())
                        lastAudioSentAtMillis.set(
                            System.currentTimeMillis(),
                        )
                    }
                    read == AudioRecord.ERROR_INVALID_OPERATION ||
                        read == AudioRecord.ERROR_BAD_VALUE -> break
                    // ERROR_DEAD_OBJECT / transient 0: brief pause.
                    else -> Thread.sleep(20L)
                }
            }
        } catch (_: Exception) {
            // Socket closed under us (stop/failure path owns reporting).
        } finally {
            try {
                record.stop()
            } catch (_: Exception) {
            }
            record.release()
            if (audioRecord === record) audioRecord = null
        }
    }

    private fun stopAudioRecord() {
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
    }

    /**
     * Deepgram closes an idle stream after ~10 s without audio;
     * KeepAlive text frames hold it open. While the mic streams this
     * never fires; it covers mic stalls/pauses.
     */
    private fun keepAliveLoop(client: Rfc6455Client) {
        while (listening.get()) {
            try {
                Thread.sleep(1_000L)
                val idleFor = System.currentTimeMillis() -
                    lastAudioSentAtMillis.get()
                if (listening.get() &&
                    idleFor >= DeepgramProtocol.KEEP_ALIVE_INTERVAL_MILLIS
                ) {
                    client.sendText(DeepgramProtocol.KEEP_ALIVE_MESSAGE)
                    lastAudioSentAtMillis.set(System.currentTimeMillis())
                }
            } catch (_: Exception) {
                return
            }
        }
    }

    /** Whole-command dispatch: poll the accumulator's silence debounce. */
    private fun dispatchLoop() {
        while (listening.get()) {
            try {
                Thread.sleep(DISPATCH_POLL_MILLIS)
            } catch (_: InterruptedException) {
                return
            }
            val command = synchronized(accumulator) {
                accumulator.pollDispatch(System.currentTimeMillis())
            }
            if (command != null) {
                post { callbacks.onCommand(command) }
            }
        }
    }

    private fun handleServerMessage(json: String) {
        when (val message = DeepgramProtocol.parseMessage(json)) {
            is DeepgramMessage.Results -> handleResults(message)
            is DeepgramMessage.UtteranceEnd ->
                post { callbacks.onUtteranceEnd() }
            is DeepgramMessage.SpeechStarted -> Unit // barge-in is
            // transcript-driven; vad_events is not requested.
            is DeepgramMessage.Metadata -> Unit // stream-end summary
            is DeepgramMessage.Unknown -> Unit
            is DeepgramMessage.Malformed -> Unit // never crash listening
        }
    }

    private fun handleResults(results: DeepgramMessage.Results) {
        val now = System.currentTimeMillis()
        val transcript = results.transcript.trim()
        if (results.isFinal) {
            if (transcript.isEmpty()) return
            maybeBargeIn(transcript)
            val immediate = synchronized(accumulator) {
                accumulator.onFinal(transcript, now)
            }
            post { callbacks.onFinalSegment(transcript) }
            // Non-null only for an immediate stop command.
            if (immediate != null) {
                post { callbacks.onCommand(immediate) }
            } else {
                val live = synchronized(accumulator) {
                    accumulator.liveText
                }
                post { callbacks.onLiveText(live) }
            }
        } else {
            if (transcript.isEmpty()) return
            if (firstPartialSeen.compareAndSet(false, true)) {
                postLatency(
                    LatencyEvent.FIRST_PARTIAL,
                    now - listenStartedAtMillis.get(),
                )
            }
            maybeBargeIn(transcript)
            val live = synchronized(accumulator) {
                accumulator.onPartial(transcript, now)
            }
            post { callbacks.onLiveText(live) }
        }
        // speech_final needs no extra action: the segment above was
        // accumulated and the local debounce decides dispatch, so a
        // continuation spoken inside the window stays one command.
    }

    // ---- TTS state ---------------------------------------------------
    private val speaking = AtomicBoolean(false)
    private val speechGeneration = AtomicInteger(0)
    private val sentenceQueue = LinkedBlockingQueue<String>()
    private val speechSplitter = DeepgramProtocol.SentenceSplitter()
    @Volatile
    private var speechInputOpen = false
    @Volatile
    private var currentSentence: String? = null
    @Volatile
    private var currentConnection: HttpsURLConnection? = null
    private var audioTrack: AudioTrack? = null
    private val ttsExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "deepgram-tts").apply { isDaemon = true }
    }
    private val ttsWorkerRunning = AtomicBoolean(false)
    private val speechRequestedAtMillis = AtomicLong(0L)
    private val firstAudioSeen = AtomicBoolean(false)

    val isSpeaking: Boolean get() = speaking.get()

    /**
     * Speak a complete reply. In QUIET mode (or for blank text) this
     * is a no-op returning false — the bubble text is the reply.
     * Speaking replaces anything currently playing.
     */
    fun speak(text: String, mode: VoiceReplyMode): Boolean {
        if (!DeepgramProtocol.shouldSpeak(mode, text)) return false
        beginSpeech(mode)
        feedSpeechText(text)
        endSpeechText()
        return true
    }

    /**
     * Begin an incremental spoken reply (LLM still writing). Feed
     * chunks with [feedSpeechText]; complete sentences start playing
     * immediately. Replaces anything currently playing.
     */
    fun beginSpeech(mode: VoiceReplyMode): Boolean {
        if (mode != VoiceReplyMode.VOICE) return false
        stopSpeakingInternal()
        synchronized(speechSplitter) { speechSplitter.reset() }
        speechInputOpen = true
        speechRequestedAtMillis.set(System.currentTimeMillis())
        firstAudioSeen.set(false)
        return true
    }

    fun feedSpeechText(chunk: String) {
        if (!speechInputOpen || chunk.isEmpty()) return
        val sentences = synchronized(speechSplitter) {
            speechSplitter.feed(chunk)
        }
        sentences.forEach { enqueueSentence(it) }
    }

    fun endSpeechText() {
        if (!speechInputOpen) return
        speechInputOpen = false
        val rest = synchronized(speechSplitter) { speechSplitter.flush() }
        rest.forEach { enqueueSentence(it) }
    }

    /**
     * Barge-in / stop: drop queued sentences, abort the in-flight
     * request, and flush the player so no buffered audio plays out.
     */
    fun stopSpeaking() {
        stopSpeakingInternal()
    }

    private fun stopSpeakingInternal() {
        speechGeneration.incrementAndGet()
        speechInputOpen = false
        sentenceQueue.clear()
        currentSentence = null
        try {
            currentConnection?.disconnect()
        } catch (_: Exception) {
        }
        currentConnection = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
        } catch (_: Exception) {
        }
        if (speaking.getAndSet(false)) {
            post { callbacks.onSpeakingChanged(false) }
        }
    }

    private fun maybeBargeIn(heard: String) {
        if (!speaking.get()) return
        if (heard.length < BARGE_IN_MIN_CHARS) return
        // Ignore our own voice coming back through the speaker: if
        // what was heard is a fragment of the sentence being spoken,
        // it is echo, not the owner interrupting.
        val spoken = currentSentence?.lowercase()
        if (spoken != null && spoken.contains(heard.lowercase())) return
        stopSpeakingInternal()
    }

    private fun enqueueSentence(sentence: String) {
        if (sentence.isBlank()) return
        sentenceQueue.offer(sentence)
        if (ttsWorkerRunning.compareAndSet(false, true)) {
            val generation = speechGeneration.get()
            ttsExecutor.execute { runTtsWorker(generation) }
        }
    }

    private fun runTtsWorker(generation: Int) {
        try {
            while (generation == speechGeneration.get()) {
                val sentence = sentenceQueue.poll(
                    200L, TimeUnit.MILLISECONDS,
                )
                if (sentence == null) {
                    if (!speechInputOpen && sentenceQueue.isEmpty()) {
                        break
                    }
                    continue
                }
                playSentence(sentence, generation)
            }
        } finally {
            ttsWorkerRunning.set(false)
            currentSentence = null
            if (speaking.getAndSet(false)) {
                post { callbacks.onSpeakingChanged(false) }
            }
            // A sentence may have been queued just as we exited.
            if (sentenceQueue.isNotEmpty() &&
                ttsWorkerRunning.compareAndSet(false, true)
            ) {
                val nextGeneration = speechGeneration.get()
                ttsExecutor.execute { runTtsWorker(nextGeneration) }
            }
        }
    }

    private fun playSentence(sentence: String, generation: Int) {
        val apiKey = apiKeyProvider()?.takeIf { it.isNotBlank() }
        if (apiKey == null) {
            val decision = DeepgramProtocol.decideFallback(
                kind = VoiceFailureKind.NO_KEY_CONFIGURED,
                attempt = 1,
                hasOtherProvider = hasOtherProvider,
            )
            post { callbacks.onFailure(decision) }
            stopSpeakingInternal()
            return
        }
        currentSentence = sentence
        val requestStarted = System.currentTimeMillis()
        var connection: HttpsURLConnection? = null
        try {
            connection = (URL(DeepgramProtocol.speakUrl())
                .openConnection() as HttpsURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = TTS_CONNECT_TIMEOUT_MILLIS
                readTimeout = TTS_READ_TIMEOUT_MILLIS
                doOutput = true
                setRequestProperty(
                    "Authorization",
                    DeepgramProtocol.authorizationHeader(apiKey),
                )
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "audio/l16")
            }
            currentConnection = connection
            val body = DeepgramProtocol.speakRequestBody(sentence)
                .toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(body) }

            val status = connection.responseCode
            if (status !in 200..299) {
                // Drain the error body without surfacing it (it may
                // echo request details); status alone drives fallback.
                try {
                    connection.errorStream?.use { it.readBytes() }
                } catch (_: Exception) {
                }
                val retryAfter = connection
                    .getHeaderField("Retry-After")
                    ?.toLongOrNull()?.times(1_000L)
                val decision = DeepgramProtocol
                    .decideFallbackForHttpStatus(
                        status = status,
                        attempt = 1, // TTS: fall back, do not loop
                        hasOtherProvider = hasOtherProvider,
                        retryAfterMillis = retryAfter,
                    )
                post { callbacks.onFailure(decision) }
                stopSpeakingInternal()
                return
            }

            val track = obtainAudioTrack() ?: run {
                reportFailure(VoiceFailureKind.OTHER_HTTP)
                stopSpeakingInternal()
                return
            }
            if (speaking.compareAndSet(false, true)) {
                post { callbacks.onSpeakingChanged(true) }
            }
            track.play()

            var firstByte = true
            connection.inputStream.use { input ->
                val buffer = ByteArray(TTS_CHUNK_BYTES)
                while (generation == speechGeneration.get()) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    if (firstByte) {
                        firstByte = false
                        val now = System.currentTimeMillis()
                        postLatency(
                            LatencyEvent.TTS_SENTENCE_FIRST_AUDIO,
                            now - requestStarted,
                        )
                        if (firstAudioSeen.compareAndSet(false, true)) {
                            postLatency(
                                LatencyEvent.TTS_FIRST_AUDIO,
                                now - speechRequestedAtMillis.get(),
                            )
                        }
                    }
                    // Blocking write paces us to playback speed; the
                    // generation check between chunks is the barge-in
                    // exit (plus flush() in stopSpeakingInternal).
                    var offset = 0
                    while (offset < read &&
                        generation == speechGeneration.get()
                    ) {
                        val written = track.write(
                            buffer, offset, read - offset,
                        )
                        if (written <= 0) break
                        offset += written
                    }
                }
            }
            if (generation == speechGeneration.get()) {
                post { callbacks.onSentenceSpoken(sentence) }
                post {
                    callbacks.onUsage(
                        DeepgramProtocol.estimateTtsUsage(
                            listOf(sentence),
                        ),
                    )
                }
            }
        } catch (e: Exception) {
            if (generation == speechGeneration.get()) {
                val decision = DeepgramProtocol.decideFallback(
                    kind = DeepgramProtocol.classifyError(e),
                    attempt = 1,
                    hasOtherProvider = hasOtherProvider,
                )
                post { callbacks.onFailure(decision) }
                stopSpeakingInternal()
            }
            // Else: barge-in disconnect — expected, not a failure.
        } finally {
            if (currentConnection === connection) {
                currentConnection = null
            }
            try {
                connection?.disconnect()
            } catch (_: Exception) {
            }
            currentSentence = null
        }
    }

    private fun obtainAudioTrack(): AudioTrack? {
        audioTrack?.let { return it }
        val minBuffer = AudioTrack.getMinBufferSize(
            DeepgramProtocol.TTS_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBuffer <= 0) return null
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(DeepgramProtocol.TTS_SAMPLE_RATE_HZ)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBuffer, TTS_CHUNK_BYTES * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            return null
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            return null
        }
        audioTrack = track
        return track
    }

    /** Stop everything and release audio resources. */
    fun release() {
        stopListening()
        stopSpeakingInternal()
        ttsExecutor.shutdownNow()
        try {
            audioTrack?.stop()
        } catch (_: Exception) {
        }
        audioTrack?.release()
        audioTrack = null
    }

    private fun post(block: () -> Unit) {
        mainHandler.post(block)
    }

    private fun postLatency(event: LatencyEvent, millis: Long) {
        if (millis < 0L) return
        post { callbacks.onLatency(LatencySample(event, millis)) }
    }

    private companion object {
        /** 100 ms of 16 kHz PCM16 mono per binary frame. */
        const val MIC_CHUNK_BYTES = 3_200
        const val TTS_CHUNK_BYTES = 8_192
        const val DISPATCH_POLL_MILLIS = 100L
        const val BARGE_IN_MIN_CHARS = 3
        const val TTS_CONNECT_TIMEOUT_MILLIS = 10_000
        const val TTS_READ_TIMEOUT_MILLIS = 30_000
    }

    /**
     * Minimal RFC 6455 client: TLS socket, HTTP upgrade handshake
     * (verifies `Sec-WebSocket-Accept`), masked client frames,
     * fragmented-message reassembly, ping->pong, close handshake.
     * Deliberately small — no extensions, no permessage-deflate
     * (none is offered, so none can be negotiated).
     */
    private class Rfc6455Client(
        private val host: String,
        private val pathAndQuery: String,
        private val authorization: String,
    ) {
        class HandshakeException(val statusCode: Int) :
            IOException("WebSocket handshake failed: HTTP $statusCode")

        private var socket: Socket? = null
        private var input: BufferedInputStream? = null
        private var output: BufferedOutputStream? = null
        private val writeLock = Any()
        private val random = SecureRandom()
        @Volatile
        private var closed = false

        fun connect() {
            val tlsSocket = SSLSocketFactory.getDefault()
                .createSocket(host, 443)
            tlsSocket.soTimeout = HANDSHAKE_TIMEOUT_MILLIS
            socket = tlsSocket
            val out = BufferedOutputStream(tlsSocket.getOutputStream())
            val inp = BufferedInputStream(tlsSocket.getInputStream())
            output = out
            input = inp

            val keyBytes = ByteArray(16).also { random.nextBytes(it) }
            val secKey = Base64.getEncoder().encodeToString(keyBytes)
            val request = buildString {
                append("GET ").append(pathAndQuery).append(" HTTP/1.1\r\n")
                append("Host: ").append(host).append("\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: ").append(secKey).append("\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                append("Authorization: ").append(authorization)
                    .append("\r\n")
                append("\r\n")
            }
            out.write(request.toByteArray(Charsets.US_ASCII))
            out.flush()

            // Read status line + headers byte-wise from the SAME
            // buffered stream later used for frames, so no frame
            // bytes can be swallowed by header buffering.
            val headerText = readHeaderBlock(inp)
            val statusLine = headerText.lineSequence().firstOrNull()
                ?: throw HandshakeException(-1)
            val status = statusLine.split(' ')
                .getOrNull(1)?.toIntOrNull() ?: -1
            if (status != 101) throw HandshakeException(status)
            val expectedAccept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest(
                    (secKey + WS_GUID).toByteArray(Charsets.US_ASCII),
                ),
            )
            val accept = headerText.lineSequence()
                .firstOrNull {
                    it.startsWith("Sec-WebSocket-Accept:", true)
                }
                ?.substringAfter(':')?.trim()
            if (accept != expectedAccept) {
                throw IOException("WebSocket accept key mismatch")
            }
            tlsSocket.soTimeout = 0 // frames block; close() unblocks
        }

        private fun readHeaderBlock(inp: InputStream): String {
            val bytes = mutableListOf<Byte>()
            var matched = 0 // progress matching "\r\n\r\n"
            val terminator = byteArrayOf(13, 10, 13, 10)
            while (bytes.size < MAX_HEADER_BYTES) {
                val b = inp.read()
                if (b < 0) throw EOFException("handshake EOF")
                bytes += b.toByte()
                matched = if (b.toByte() == terminator[matched]) {
                    matched + 1
                } else if (b.toByte() == terminator[0]) {
                    1
                } else {
                    0
                }
                if (matched == terminator.size) {
                    return String(
                        bytes.toByteArray(), Charsets.US_ASCII,
                    )
                }
            }
            throw IOException("handshake headers too large")
        }

        fun sendText(text: String) {
            val payload = text.toByteArray(Charsets.UTF_8)
            writeFrame(OPCODE_TEXT, payload, payload.size)
        }

        fun sendBinary(bytes: ByteArray, length: Int) {
            writeFrame(OPCODE_BINARY, bytes, length)
        }

        private fun writeFrame(opcode: Int, payload: ByteArray, length: Int) {
            synchronized(writeLock) {
                val out = output ?: throw IOException("not connected")
                if (closed) throw IOException("closed")
                val maskKey = ByteArray(4).also { random.nextBytes(it) }
                out.write(0x80 or opcode) // FIN + opcode
                when {
                    length < 126 -> out.write(0x80 or length)
                    length <= 0xFFFF -> {
                        out.write(0x80 or 126)
                        out.write(length ushr 8)
                        out.write(length)
                    }
                    else -> {
                        out.write(0x80 or 127)
                        for (shift in 56 downTo 0 step 8) {
                            out.write(
                                (length.toLong() ushr shift).toInt(),
                            )
                        }
                    }
                }
                out.write(maskKey)
                val masked = ByteArray(length)
                for (i in 0 until length) {
                    masked[i] = (payload[i].toInt() xor
                        maskKey[i % 4].toInt()).toByte()
                }
                out.write(masked)
                out.flush()
            }
        }

        /**
         * Blocking read loop. [onText] receives whole (reassembled)
         * text messages; [onClose] receives the server close code
         * (1005 when none was sent). Returns on close/EOF.
         */
        fun readLoop(
            onText: (String) -> Unit,
            onClose: (Int) -> Unit,
        ) {
            val inp = input ?: return
            var fragmentOpcode = -1
            var fragment = StringBuilder()
            while (!closed) {
                val first = inp.read()
                if (first < 0) return // EOF
                val fin = first and 0x80 != 0
                val opcode = first and 0x0F
                val second = readByteOrEof(inp)
                val masked = second and 0x80 != 0
                var length = (second and 0x7F).toLong()
                when (length) {
                    126L -> length = (readByteOrEof(inp) shl 8 or
                        readByteOrEof(inp)).toLong()
                    127L -> {
                        length = 0L
                        repeat(8) {
                            length = length shl 8 or
                                readByteOrEof(inp).toLong()
                        }
                    }
                }
                if (length < 0L || length > MAX_FRAME_BYTES) {
                    throw IOException("frame too large: $length")
                }
                val maskKey = if (masked) {
                    ByteArray(4) { readByteOrEof(inp).toByte() }
                } else {
                    null
                }
                val payload = ByteArray(length.toInt())
                var offset = 0
                while (offset < payload.size) {
                    val read = inp.read(
                        payload, offset, payload.size - offset,
                    )
                    if (read < 0) throw EOFException("frame EOF")
                    offset += read
                }
                if (maskKey != null) {
                    for (i in payload.indices) {
                        payload[i] = (payload[i].toInt() xor
                            maskKey[i % 4].toInt()).toByte()
                    }
                }
                when (opcode) {
                    OPCODE_PING -> try {
                        writeFrame(OPCODE_PONG, payload, payload.size)
                    } catch (_: Exception) {
                    }
                    OPCODE_PONG -> Unit
                    OPCODE_CLOSE -> {
                        val code = if (payload.size >= 2) {
                            (payload[0].toInt() and 0xFF) shl 8 or
                                (payload[1].toInt() and 0xFF)
                        } else {
                            1005
                        }
                        try {
                            writeFrame(OPCODE_CLOSE, payload, payload.size)
                        } catch (_: Exception) {
                        }
                        onClose(code)
                        return
                    }
                    OPCODE_TEXT, OPCODE_BINARY, OPCODE_CONTINUATION -> {
                        if (opcode != OPCODE_CONTINUATION) {
                            fragmentOpcode = opcode
                            fragment = StringBuilder()
                        }
                        if (fragmentOpcode == OPCODE_TEXT) {
                            fragment.append(
                                String(payload, Charsets.UTF_8),
                            )
                        }
                        // Binary server frames are not part of the
                        // documented listen protocol; ignore payload.
                        if (fin) {
                            if (fragmentOpcode == OPCODE_TEXT) {
                                onText(fragment.toString())
                            }
                            fragmentOpcode = -1
                            fragment = StringBuilder()
                        }
                    }
                    else -> Unit // unknown opcode: ignore frame
                }
            }
        }

        private fun readByteOrEof(inp: InputStream): Int {
            val b = inp.read()
            if (b < 0) throw EOFException("frame EOF")
            return b
        }

        fun close() {
            closed = true
            try {
                socket?.close()
            } catch (_: Exception) {
            }
            socket = null
            input = null
            output = null
        }

        private companion object {
            const val WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
            const val HANDSHAKE_TIMEOUT_MILLIS = 15_000
            const val MAX_HEADER_BYTES = 16 * 1024
            const val MAX_FRAME_BYTES = 4L * 1024 * 1024
            const val OPCODE_CONTINUATION = 0x0
            const val OPCODE_TEXT = 0x1
            const val OPCODE_BINARY = 0x2
            const val OPCODE_CLOSE = 0x8
            const val OPCODE_PING = 0x9
            const val OPCODE_PONG = 0xA
        }
    }
}
