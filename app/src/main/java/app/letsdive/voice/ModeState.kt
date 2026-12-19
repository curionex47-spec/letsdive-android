package app.letsdive.voice

import android.content.Context
import app.letsdive.core.ui.AssistantMode
import app.letsdive.core.ui.ModeEffects
import app.letsdive.core.ui.ModeMachine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Live mode state shared by pill, Home, Settings and the agent, so a
 * switch anywhere applies everywhere mid-task. Persisted value lives
 * in DataStore (`voice_mode`, additive); this is the runtime mirror.
 * Switching to Quiet instantly stops speech and microphone.
 */
object ModeState {
    private val _mode = MutableStateFlow(AssistantMode.SILENT)
    val mode: StateFlow<AssistantMode> = _mode

    val current: AssistantMode get() = _mode.value

    /** Registered by the overlay service to kill mic/TTS on Quiet. */
    @Volatile var onQuietKill: (() -> Unit)? = null

    fun set(next: AssistantMode): ModeEffects {
        val effects = ModeMachine.transition(_mode.value, next)
        _mode.value = next
        if (effects.stopSpeechNow) {
            Speaker.stopNow()
            onQuietKill?.invoke()
        }
        return effects
    }
}

/**
 * One shared text-to-speech voice so any surface can stop speech
 * instantly (Quiet switch, barge-in, pill Stop). Never speaks in
 * Quiet mode — callers check the mode, this is the last guard.
 */
object Speaker {
    @Volatile private var controller: VoiceController? = null

    fun speak(context: Context, text: String) {
        if (ModeState.current == AssistantMode.SILENT) return
        val c = controller ?: VoiceController(context.applicationContext)
            .also { controller = it }
        c.speak(text)
    }

    fun isSpeaking(): Boolean = controller?.isSpeaking == true

    fun stopNow() {
        controller?.stopSpeaking()
    }
}
