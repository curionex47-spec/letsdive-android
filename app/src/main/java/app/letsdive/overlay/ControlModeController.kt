package app.letsdive.overlay

import app.letsdive.core.control.ControlMode
import app.letsdive.core.control.ControlModeStateMachine

/**
 * Shared control-mode state between Settings, the pill and the agent.
 * [preferred] mirrors the remembered setting; [effective] is what is
 * on screen now (cursor may be borrowed for one retry step after a
 * No-Cursor step fails, then it switches straight back).
 */
object ControlModeController {
    private val machine = ControlModeStateMachine()

    @Volatile
    var onChanged: (() -> Unit)? = null

    val preferred: ControlMode get() = machine.preferred
    val effective: ControlMode get() = machine.effective
    val cursorBorrowed: Boolean get() = machine.cursorBorrowed
    fun pillLabel(): String = machine.pillLabel()

    /** Sync from the remembered setting (Settings / service start). */
    @Synchronized
    fun syncPreferred(mode: ControlMode) {
        if (machine.preferred != mode) {
            machine.setPreferred(mode)
            onChanged?.invoke()
        }
    }

    @Synchronized
    fun onStepFailed() {
        if (machine.onStepFailed()) onChanged?.invoke()
    }

    @Synchronized
    fun onStepFinished() {
        if (machine.onStepFinished()) onChanged?.invoke()
    }

    /** Task end/stop: a borrowed cursor never lingers. */
    @Synchronized
    fun resetToPreferred() {
        if (machine.onStepFinished()) onChanged?.invoke()
    }
}
