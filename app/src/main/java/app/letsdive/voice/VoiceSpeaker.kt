package app.letsdive.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import app.letsdive.core.voice.DeepgramProtocol
import app.letsdive.data.SecureKeyStore
import app.letsdive.data.SettingsRepository
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * v1.6 spoken replies. Quiet mode (default) never speaks. Voice mode
 * prefers Deepgram Aura sentence-streaming when a key is connected;
 * credit/auth/network failure falls back to on-device TTS for the
 * same reply, task/checkpoint untouched. Barge-in: [stop] flushes.
 */
object VoiceSpeaker {
    @Volatile private var engine: DeepgramVoiceEngine? = null
    @Volatile private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false

    fun speakIfVoiceMode(context: Context, text: String) =
        speak(context, text, force = false)

    /**
     * Speak after the owner explicitly answered the task-complete
     * call: answering is consent to talk, so Quiet mode does not
     * mute this conversation. Deepgram preferred, on-device
     * fallback, same as Voice mode. Barge-in via [stop].
     */
    fun speakAlways(context: Context, text: String) =
        speak(context, text, force = true)

    private fun speak(context: Context, text: String, force: Boolean) {
        if (text.isBlank()) return
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Main).launch {
            val settings = runCatching {
                SettingsRepository(app).settings.first()
            }.getOrNull() ?: return@launch
            val mode = if (force || settings.voiceMode == "VOICE") {
                DeepgramProtocol.VoiceReplyMode.VOICE
            } else {
                DeepgramProtocol.VoiceReplyMode.QUIET
            }
            if (!DeepgramProtocol.shouldSpeak(mode, text)) return@launch
            val key = runCatching {
                SecureKeyStore(app).readKey("deepgram")
            }.getOrNull()
            if (!key.isNullOrBlank()) {
                val e = engine ?: DeepgramVoiceEngine(
                    app,
                    apiKeyProvider = {
                        runCatching {
                            SecureKeyStore(app).readKey("deepgram")
                        }.getOrNull()
                    },
                    callbacks = DeepgramVoiceEngine.Callbacks(
                        onUsage = { usage ->
                            CoroutineScope(Dispatchers.IO).launch {
                                runCatching {
                                    SettingsRepository(app).addDeepgramUsage(
                                        (usage.sttMinutes * 60).toLong(), usage.ttsCharacters.toLong(),
                                    )
                                }
                            }
                        },
                        onFailure = { speakOnDevice(app, text) },
                    ),
                ).also { engine = it }
                if (e.speak(text, mode)) return@launch
            }
            speakOnDevice(app, text)
        }
    }

    private fun speakOnDevice(context: Context, text: String) {
        val existing = tts
        if (existing != null && ttsReady) {
            existing.speak(text, TextToSpeech.QUEUE_FLUSH, null, "letsdive")
            return
        }
        tts = TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                tts?.language = Locale.getDefault()
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "letsdive")
            }
        }
    }

    /** Barge-in / stop: flush Deepgram + on-device speech at once. */
    fun stop() {
        runCatching { engine?.stopSpeaking() }
        runCatching { tts?.stop() }
    }
}
