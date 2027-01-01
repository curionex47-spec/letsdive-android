package app.letsdive.core.agent

/**
 * v2 steering states (clean-room mechanism).
 *
 * Mid-task owner instructions are visible state, not a silent
 * queue: RECEIVED (heard) -> ADDED (attached to the run) ->
 * QUEUED (waiting for the next step boundary) -> CONSUMED.
 * While QUEUED the owner can withdraw or edit; once consumed the
 * instruction is history. A queued steer overrides "finish": the
 * loop may not declare done while an unconsumed steer exists.
 * Stop is separate and immediate (TakeoverGate), never queued.
 */
enum class SteerState { RECEIVED, ADDED, QUEUED, CONSUMED, WITHDRAWN }

data class SteerMessage(
    val id: Long,
    val text: String,
    val state: SteerState,
    val atMillis: Long,
) {
    /** Plain words for pill/bubble. */
    val plainWords: String get() = when (state) {
        SteerState.RECEIVED -> "Heard you"
        SteerState.ADDED -> "Added to task"
        SteerState.QUEUED -> "Queued for next step"
        SteerState.CONSUMED -> "Applied"
        SteerState.WITHDRAWN -> "Withdrawn"
    }
}

class SteerQueue {
    private var nextId = 1L
    private val messages = mutableListOf<SteerMessage>()

    @Synchronized
    fun receive(text: String, nowMillis: Long): SteerMessage? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val msg = SteerMessage(nextId++, clean, SteerState.RECEIVED, nowMillis)
        messages += msg
        return msg
    }

    @Synchronized
    fun markAdded(id: Long): Boolean = transition(id, SteerState.RECEIVED, SteerState.ADDED)

    @Synchronized
    fun markQueued(id: Long): Boolean =
        transition(id, SteerState.ADDED, SteerState.QUEUED) ||
            transition(id, SteerState.RECEIVED, SteerState.QUEUED)

    /** Withdraw only before consumption. Returns false once applied. */
    @Synchronized
    fun withdraw(id: Long): Boolean {
        val idx = messages.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val msg = messages[idx]
        if (msg.state == SteerState.CONSUMED ||
            msg.state == SteerState.WITHDRAWN
        ) {
            return false
        }
        messages[idx] = msg.copy(state = SteerState.WITHDRAWN)
        return true
    }

    /** Edit only while still queued/added/received. */
    @Synchronized
    fun edit(id: Long, newText: String): Boolean {
        val clean = newText.trim()
        if (clean.isEmpty()) return false
        val idx = messages.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val msg = messages[idx]
        if (msg.state == SteerState.CONSUMED ||
            msg.state == SteerState.WITHDRAWN
        ) {
            return false
        }
        messages[idx] = msg.copy(text = clean)
        return true
    }

    /** Drain everything waiting, in order, marking it consumed.
     *  Called at a step boundary; in-flight tool calls finish and
     *  are recorded first (caller's job). */
    @Synchronized
    fun consumePending(): List<SteerMessage> {
        val pending = messages.filter {
            it.state == SteerState.RECEIVED ||
                it.state == SteerState.ADDED ||
                it.state == SteerState.QUEUED
        }
        for (msg in pending) {
            val idx = messages.indexOfFirst { it.id == msg.id }
            messages[idx] = msg.copy(state = SteerState.CONSUMED)
        }
        return pending.map { it.copy(state = SteerState.CONSUMED) }
    }

    /** Finish gate: true only when no unconsumed steer exists. */
    @Synchronized
    fun mayFinish(): Boolean = messages.none {
        it.state == SteerState.RECEIVED ||
            it.state == SteerState.ADDED ||
            it.state == SteerState.QUEUED
    }

    @Synchronized
    fun snapshot(): List<SteerMessage> = messages.toList()

    @Synchronized
    fun clearFinished() {
        messages.removeAll {
            it.state == SteerState.CONSUMED || it.state == SteerState.WITHDRAWN
        }
    }

    private fun transition(id: Long, from: SteerState, to: SteerState): Boolean {
        val idx = messages.indexOfFirst { it.id == id }
        if (idx < 0 || messages[idx].state != from) return false
        messages[idx] = messages[idx].copy(state = to)
        return true
    }
}
