package app.letsdive.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import app.letsdive.core.ui.VoiceState
import app.letsdive.core.ui.VoiceStateMachine
import java.util.Locale

/**
 * Phase 11 voice: speech in (tap mic, speak, partial words show live,
 * final words become the task) and optional spoken replies. Quiet by
 * default — nothing listens or speaks until the owner taps the mic or
 * turns on "Speak replies". Recognition uses Android's on-device /
 * system recognizer; LETSDIVE stores no audio.
 */
class VoiceController(private val context: Context) {

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    var state: VoiceState = VoiceState.IDLE
        private set

    val recognizerAvailable: Boolean
        get() = SpeechRecognizer.isRecognitionAvailable(context)

    val hasMicPermission: Boolean
        get() = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Start listening. [onPartial] fires with live words for the bubble /
     * composer; [onFinal] with the finished sentence; [onProblem] with a
     * plain-words reason. Returns the new state so callers can show
     * education / permission UI first when needed.
     */
    fun startListening(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onProblem: (String) -> Unit,
    ): VoiceState {
        state = VoiceStateMachine.onMicTap(state, hasMicPermission, recognizerAvailable)
        when (state) {
            VoiceState.UNAVAILABLE -> {
                onProblem("Voice typing isn't available on this phone. Typing works fully.")
                state = VoiceState.IDLE
                return state
            }
            VoiceState.NEEDS_PERMISSION -> return state
            VoiceState.IDLE -> { // tapped again: stop
                stopListening()
                return state
            }
            else -> Unit
        }
        stopListening()
        state = VoiceState.LISTENING
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { onPartial("") }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() = Unit
            override fun onError(error: Int) {
                state = VoiceStateMachine.onError(state)
                onProblem(
                    when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            "I didn't catch that. Tap the mic and try again."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                            "Microphone permission is off. Turn it on to talk to LETSDIVE."
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Voice needs a connection on this phone right now. Typing works."
                        else -> "Voice stopped. Tap the mic to try again."
                    },
                )
                releaseRecognizer()
            }
            override fun onResults(results: Bundle?) {
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                state = VoiceStateMachine.onFinalResult(state, text)
                if (text.isNotEmpty()) onFinal(text)
                else onProblem("I didn't catch that. Tap the mic and try again.")
                state = VoiceState.IDLE
                releaseRecognizer()
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotEmpty()) onPartial(text)
            }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
            )
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            // Prefer on-device recognition when the phone offers it.
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        }
        runCatching { sr.startListening(intent) }.onFailure {
            state = VoiceState.IDLE
            onProblem("Voice couldn't start. Typing works fully.")
            releaseRecognizer()
        }
        return state
    }

    fun stopListening() {
        runCatching { recognizer?.stopListening() }
        releaseRecognizer()
        if (state == VoiceState.LISTENING) state = VoiceState.IDLE
    }

    private fun releaseRecognizer() {
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    /** Speak a reply aloud. Only ever called when owner enabled it. */
    fun speak(text: String) {
        val clean = text.trim().take(300)
        if (clean.isEmpty()) return
        val engine = tts ?: TextToSpeech(context.applicationContext) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.getDefault()
                tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "letsdive-reply")
            }
        }.also { tts = it }
        if (ttsReady) {
            engine.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "letsdive-reply")
        }
    }

    val isSpeaking: Boolean get() = tts?.isSpeaking == true

    /** Barge-in / Quiet: cut speech off mid-sentence. */
    fun stopSpeaking() {
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        stopListening()
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
        ttsReady = false
    }

    companion object {
        /** Plain-words education shown before Android's permission ask. */
        const val MIC_EDUCATION =
            "LETSDIVE listens only while you tap the mic and speak. " +
                "Your words become the task; no audio is saved. " +
                "You can turn the microphone off again in Android Settings."
    }
}
