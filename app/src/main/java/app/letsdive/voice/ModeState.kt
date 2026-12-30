package app.letsdive.voice

import app.letsdive.core.session.SessionGrouping
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Phase 13: modes and voice replies are gone (one silent mode).
 * This file now holds the shared talking-session state: while
 * listening stays open, every command belongs to one session box in
 * Tasks/Home. A new listening window (or a long gap) starts a new
 * session; commands inside it expand line-by-line on tap.
 */
object ListeningSession {
    private val _listening = MutableStateFlow(false)
    val listening: StateFlow<Boolean> = _listening

    @Volatile
    private var sessionId: String? = null

    @Volatile
    private var lastCommandAtMillis: Long = 0L

    /** Current session id, starting one if needed / after a long gap. */
    fun currentSessionId(nowMillis: Long = System.currentTimeMillis()): String {
        val existing = sessionId
        if (existing == null ||
            nowMillis - lastCommandAtMillis >
            SessionGrouping.SESSION_GAP_MILLIS
        ) {
            val fresh = SessionGrouping.newSessionId(nowMillis)
            sessionId = fresh
            return fresh
        }
        return existing
    }

    fun noteCommand(nowMillis: Long = System.currentTimeMillis()) {
        lastCommandAtMillis = nowMillis
    }

    fun setListening(listening: Boolean) {
        _listening.value = listening
        if (listening) {
            // A fresh listening window is a fresh talking session
            // unless commands were just given in this sitting.
            val now = System.currentTimeMillis()
            if (now - lastCommandAtMillis >
                SessionGrouping.SESSION_GAP_MILLIS
            ) {
                sessionId = SessionGrouping.newSessionId(now)
            }
        }
    }
}
