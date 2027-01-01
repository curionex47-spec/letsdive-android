package app.letsdive.core.provider

/**
 * v2 multi-key rotation (clean-room mechanism).
 *
 * One provider may hold several owner-entered keys. Rotation is
 * round-robin over key *ids* only — key material never enters
 * this layer, logs, or errors. A 429 cools that key down; a
 * 401/403 marks it rejected until the owner re-enables it (a bad
 * key must not be retried forever). Each key is tried at most
 * once per request. Zero-spend and RPM rules sit above this:
 * rotation never turns a paid route into an allowed one.
 */
enum class KeyState { READY, COOLING_DOWN, REJECTED, DISABLED }

data class KeySlot(
    val keyId: String,
    val providerId: String,
    val state: KeyState = KeyState.READY,
    val cooldownUntilMillis: Long = 0,
    val lastUsedAtMillis: Long = 0,
    val consecutiveFailures: Int = 0,
) {
    fun usableAt(nowMillis: Long): Boolean = when (state) {
        KeyState.READY -> true
        KeyState.COOLING_DOWN -> nowMillis >= cooldownUntilMillis
        KeyState.REJECTED, KeyState.DISABLED -> false
    }
}

class KeyRotation(slots: List<KeySlot>) {
    private val slots = slots.toMutableList()
    private var cursor = 0

    fun slots(): List<KeySlot> = slots.toList()

    /**
     * Next usable key for [providerId], skipping [alreadyTried]
     * (once per request) and cooling/rejected keys. Null when no
     * key can serve — caller then switches provider or waits,
     * per the existing fallback/RPM rules.
     */
    @Synchronized
    fun next(
        providerId: String,
        nowMillis: Long,
        alreadyTried: Set<String> = emptySet(),
    ): KeySlot? {
        val mine = slots.filter { it.providerId == providerId }
        if (mine.isEmpty()) return null
        repeat(mine.size) {
            val slot = mine[cursor % mine.size]
            cursor++
            if (slot.keyId !in alreadyTried && slot.usableAt(nowMillis)) {
                return slot
            }
        }
        return null
    }

    /** Earliest moment any key for this provider frees up, for
     *  honest "wait until …" copy. Null = none cooling. */
    @Synchronized
    fun nextFreeAtMillis(providerId: String, nowMillis: Long): Long? =
        slots.filter {
            it.providerId == providerId &&
                it.state == KeyState.COOLING_DOWN &&
                it.cooldownUntilMillis > nowMillis
        }.minOfOrNull { it.cooldownUntilMillis }

    @Synchronized
    fun recordSuccess(keyId: String, nowMillis: Long) {
        update(keyId) {
            it.copy(
                state = KeyState.READY,
                cooldownUntilMillis = 0,
                lastUsedAtMillis = nowMillis,
                consecutiveFailures = 0,
            )
        }
    }

    /**
     * Record an HTTP failure for a key.
     * 429 -> cooldown (Retry-After honoured when given).
     * 401/403 -> rejected until owner re-enables.
     * Other -> failure count only; key stays usable.
     */
    @Synchronized
    fun recordFailure(
        keyId: String,
        httpStatus: Int?,
        nowMillis: Long,
        retryAfterMillis: Long? = null,
    ) {
        update(keyId) { slot ->
            when (httpStatus) {
                429 -> slot.copy(
                    state = KeyState.COOLING_DOWN,
                    cooldownUntilMillis = nowMillis +
                        (retryAfterMillis ?: DEFAULT_COOLDOWN_MILLIS)
                            .coerceIn(1_000, MAX_COOLDOWN_MILLIS),
                    lastUsedAtMillis = nowMillis,
                    consecutiveFailures = slot.consecutiveFailures + 1,
                )
                401, 403 -> slot.copy(
                    state = KeyState.REJECTED,
                    lastUsedAtMillis = nowMillis,
                    consecutiveFailures = slot.consecutiveFailures + 1,
                )
                else -> slot.copy(
                    lastUsedAtMillis = nowMillis,
                    consecutiveFailures = slot.consecutiveFailures + 1,
                )
            }
        }
    }

    /** Owner re-enables a rejected/disabled key after fixing it. */
    @Synchronized
    fun reEnable(keyId: String): Boolean {
        var changed = false
        update(keyId) {
            if (it.state == KeyState.REJECTED || it.state == KeyState.DISABLED) {
                changed = true
                it.copy(state = KeyState.READY, consecutiveFailures = 0)
            } else {
                it
            }
        }
        return changed
    }

    @Synchronized
    fun setDisabled(keyId: String, disabled: Boolean) {
        update(keyId) {
            it.copy(
                state = if (disabled) KeyState.DISABLED else KeyState.READY,
            )
        }
    }

    private fun update(keyId: String, change: (KeySlot) -> KeySlot) {
        val idx = slots.indexOfFirst { it.keyId == keyId }
        if (idx >= 0) slots[idx] = change(slots[idx])
    }

    companion object {
        const val DEFAULT_COOLDOWN_MILLIS = 60_000L
        const val MAX_COOLDOWN_MILLIS = 30 * 60_000L
    }
}
