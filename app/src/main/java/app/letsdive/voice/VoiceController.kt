package app.letsdive.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import app.letsdive.core.voice.VoiceEndpointing
import java.util.Locale

/**
 * Phase 13 voice INPUT only (owner directive):
 *
 * - Tap the mic ONCE: listening stays open until tapped again or
 *   stopped. The recogniser auto-restarts after every utterance.
 * - The WHOLE command is heard first: partials only update the
 *   bubble; a command dispatches after a final result plus a silence
 *   debounce ([VoiceEndpointing.SILENCE_DEBOUNCE_MILLIS]), so work
 *   never starts mid-sentence on a fragment.
 * - "Stop" dispatches immediately.
 * - No voice replies, no TTS, no modes. Replies are bubble text.
 * - No audio is stored. Recognition uses Android's system recogniser,
 *   preferring on-device where the phone offers it.
 */
class VoiceController(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private val accumulator = VoiceEndpointing.Accumulator()

    @Volatile
    var isListening: Boolean = false
        private set

    private var onLiveText: ((String) -> Unit)? = null
    private var onCommand: ((String) -> Unit)? = null
    private var onProblem: ((String) -> Unit)? = null
    private var onStateChange: ((Boolean) -> Unit)? = null
    private var consecutiveErrors = 0
    private var deepgram: DeepgramVoiceEngine? = null
    @Volatile private var usingDeepgram = false

    val recognizerAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    val hasMicPermission: Boolean
        get() = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Start (or keep) continuous listening. Returns a plain problem
     * string when it cannot start, null when listening.
     */
    fun startContinuous(
        onLiveText: (String) -> Unit,
        onCommand: (String) -> Unit,
        onProblem: (String) -> Unit,
        onStateChange: (Boolean) -> Unit = {},
    ): String? {
        if (!recognizerAvailable) {
            return "Voice typing isn't available on this phone. " +
                "Typing works fully."
        }
        if (!hasMicPermission) {
            return "Microphone permission is off. Turn it on to " +
                "talk to LETSDIVE."
        }
        this.onLiveText = onLiveText
        this.onCommand = onCommand
        this.onProblem = onProblem
        this.onStateChange = onStateChange
        if (isListening) return null
        isListening = true
        consecutiveErrors = 0
        accumulator.clear()
        onStateChange(true)
        // v1.6: Deepgram streaming first when a key is connected;
        // credit/auth/network failure falls back to on-device
        // recognition mid-session, same command flow.
        val dgKey = runCatching {
            app.letsdive.data.SecureKeyStore(context).readKey("deepgram")
        }.getOrNull()
        if (!dgKey.isNullOrBlank()) {
            usingDeepgram = true
            val engine = DeepgramVoiceEngine(
                context,
                apiKeyProvider = {
                    runCatching {
                        app.letsdive.data.SecureKeyStore(context)
                            .readKey("deepgram")
                    }.getOrNull()
                },
                callbacks = DeepgramVoiceEngine.Callbacks(
                    onLiveText = { live -> onLiveText?.invoke(live) },
                    onCommand = { command ->
                        VoiceSpeaker.stop()
                        onLiveText?.invoke("")
                        onCommand?.invoke(command)
                    },
                    onUsage = { usage ->
                        Thread {
                            runCatching {
                                kotlinx.coroutines.runBlocking {
                                    app.letsdive.data.SettingsRepository(context)
                                        .addDeepgramUsage(
                                            (usage.sttMinutes * 60).toLong(),
                                            usage.ttsCharacters.toLong(),
                                        )
                                }
                            }
                        }.start()
                    },
                    onFailure = { decision ->
                        if (isListening && usingDeepgram) {
                            usingDeepgram = false
                            onProblem?.invoke(
                                "Voice service unavailable — " +
                                    "listening on this phone instead.",
                            )
                            startRecognizer()
                            scheduleDispatchPoll()
                        }
                    },
                ),
            )
            deepgram = engine
            val problem = engine.startListening()
            if (problem == null) return null
            usingDeepgram = false
        }
        startRecognizer()
        scheduleDispatchPoll()
        return null
    }

    /** Tap mic again / stop: listening ends, pending fragment dropped. */
    fun stopContinuous() {
        if (!isListening && recognizer == null) return
        isListening = false
        usingDeepgram = false
        runCatching { deepgram?.stopListening() }
        deepgram = null
        handler.removeCallbacksAndMessages(null)
        accumulator.clear()
        releaseRecognizer()
        onStateChange?.invoke(false)
    }

    fun shutdown() = stopContinuous()

    private fun scheduleDispatchPoll() {
        handler.postDelayed(
            {
                if (!isListening) return@postDelayed
                val command = accumulator.pollDispatch(
                    System.currentTimeMillis(),
                )
                if (command != null) {
                    onLiveText?.invoke("")
                    onCommand?.invoke(command)
                }
                scheduleDispatchPoll()
            },
            DISPATCH_POLL_MILLIS,
        )
    }

    private fun startRecognizer() {
        if (!isListening) return
        releaseRecognizer()
        val sr = runCatching {
            SpeechRecognizer.createSpeechRecognizer(context)
        }.getOrNull() ?: run {
            onProblem?.invoke(
                "Voice couldn't start. Typing works fully.",
            )
            stopContinuous()
            return
        }
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                if (!isListening) return
                when (error) {
                    // Normal in continuous listening: nobody spoke, or
                    // speech wasn't matched. Restart quietly — the mic
                    // stays open, no error spam in the bubble.
                    SpeechRecognizer.ERROR_NO_MATCH,
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                    SpeechRecognizer.ERROR_CLIENT,
                    -> restartAfter(VoiceEndpointing.RESTART_DELAY_MILLIS)

                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                        onProblem?.invoke(
                            "Microphone permission is off. Turn it " +
                                "on to talk to LETSDIVE.",
                        )
                        stopContinuous()
                    }

                    else -> {
                        consecutiveErrors++
                        if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                            onProblem?.invoke(
                                "Voice keeps failing on this phone " +
                                    "right now. Typing works — tap " +
                                    "the mic to try again later.",
                            )
                            stopContinuous()
                        } else {
                            restartAfter(
                                VoiceEndpointing.ERROR_BACKOFF_MILLIS,
                            )
                        }
                    }
                }
            }

            override fun onResults(results: Bundle?) {
                if (!isListening) return
                consecutiveErrors = 0
                val text = results
                    ?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION,
                    )
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) {
                    // Stop acts at once; anything else is HELD until
                    // the silence debounce proves the command is whole.
                    val immediate = accumulator.onFinal(
                        text, System.currentTimeMillis(),
                    )
                    if (immediate != null) {
                        onLiveText?.invoke("")
                        onCommand?.invoke(immediate)
                    } else {
                        onLiveText?.invoke(accumulator.liveText)
                    }
                }
                restartAfter(VoiceEndpointing.RESTART_DELAY_MILLIS)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                if (!isListening) return
                val text = partialResults
                    ?.getStringArrayList(
                        SpeechRecognizer.RESULTS_RECOGNITION,
                    )
                    ?.firstOrNull()?.trim().orEmpty()
                // Display only. Partials NEVER start work (Phase 13
                // root cause: "Open YouTube" acted on mid-sentence).
                if (text.isNotEmpty()) {
                    onLiveText?.invoke(accumulator.onPartial(text, System.currentTimeMillis()))
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    Locale.getDefault().toLanguageTag(),
                )
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                // Give the owner time to finish the whole command.
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,
                    1_500L,
                )
                putExtra(
                    RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                    1_200L,
                )
            }
        runCatching { sr.startListening(intent) }.onFailure {
            restartAfter(VoiceEndpointing.ERROR_BACKOFF_MILLIS)
        }
    }

    private fun restartAfter(delayMillis: Long) {
        if (!isListening) return
        handler.postDelayed({ startRecognizer() }, delayMillis)
    }

    private fun releaseRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    companion object {
        private const val DISPATCH_POLL_MILLIS = 200L
        private const val MAX_CONSECUTIVE_ERRORS = 5

        /** Plain-words education shown before Android's permission ask. */
        const val MIC_EDUCATION =
            "Tap the mic once and LETSDIVE keeps listening until you " +
                "tap it again. It hears your whole command first, " +
                "then works. Replies are text under the cursor — " +
                "no voice replies. No audio is saved."
    }
}
