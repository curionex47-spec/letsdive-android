package app.letsdive.core.automation

import java.util.concurrent.atomic.AtomicLong

/**
 * v2 screen identity + execution ownership (clean-room mechanisms).
 *
 * Two counters describe a screen:
 *  - generation: the *meaningful* screen changed (different app,
 *    different window, or the owner took over). Anything planned
 *    against an older generation is stale and must not be tapped.
 *  - revision: only content refreshed inside the same screen
 *    (clock, badge, progress, list item text). Plans may survive a
 *    revision bump, but targets are still re-identified live.
 *
 * [TakeoverGate] is the Stop button with teeth: every run captures
 * the epoch it started in; Stop / owner touch bumps the epoch, so a
 * tap that was queued before Stop can prove it is stale and refuse
 * itself instead of landing after the owner said stop.
 */
data class SnapshotStamp(val generation: Long, val revision: Long) {
    /** True when [other] is the same meaningful screen. */
    fun sameGeneration(other: SnapshotStamp): Boolean =
        generation == other.generation
}

enum class SnapshotChange { FIRST, UNCHANGED, CONTENT_REFRESH, NEW_SCREEN }

class SnapshotTracker {
    private var generation = 0L
    private var revision = 0L
    private var lastPackage: String? = null
    private var lastWindowTitle: String? = null
    private var lastFingerprint: String? = null
    private var seenAny = false

    @Synchronized
    fun stamp(snapshot: ScreenSnapshot): Pair<ScreenSnapshot, SnapshotChange> {
        val fingerprint = ScreenFingerprint.of(snapshot)
        val change = when {
            !seenAny -> SnapshotChange.FIRST
            snapshot.packageName != lastPackage ||
                snapshot.windowTitle != lastWindowTitle ->
                SnapshotChange.NEW_SCREEN
            fingerprint != lastFingerprint -> SnapshotChange.CONTENT_REFRESH
            else -> SnapshotChange.UNCHANGED
        }
        when (change) {
            SnapshotChange.FIRST -> { generation = 1; revision = 1 }
            SnapshotChange.NEW_SCREEN -> { generation++; revision = 1 }
            SnapshotChange.CONTENT_REFRESH -> revision++
            SnapshotChange.UNCHANGED -> Unit
        }
        seenAny = true
        lastPackage = snapshot.packageName
        lastWindowTitle = snapshot.windowTitle
        lastFingerprint = fingerprint
        return snapshot.copy(generation = generation, revision = revision) to change
    }

    /** Owner takeover: the next capture is a new generation even if
     *  the same app/window is still showing. */
    @Synchronized
    fun invalidate() {
        if (seenAny) generation++
        revision = 1
        lastFingerprint = null
    }

    @Synchronized
    fun current(): SnapshotStamp = SnapshotStamp(generation, revision)
}

object ScreenFingerprint {
    /**
     * Digit-insensitive fingerprint: clocks, timers, counters and
     * badge numbers changing must not look like a new screen.
     * Bounds are excluded so a small layout shift is a refresh,
     * not a new screen; package + labelled structure decide.
     */
    fun of(snapshot: ScreenSnapshot): String {
        val sb = StringBuilder()
        sb.append(snapshot.packageName ?: "?").append('|')
        sb.append(snapshot.windowTitle?.let(::maskDigits) ?: "").append('|')
        for (node in snapshot.nodes) {
            if (!node.visible) continue
            val label = node.text ?: node.contentDescription ?: node.hintText
            if (label.isNullOrBlank() && !node.clickable && !node.editable) continue
            sb.append(node.className?.substringAfterLast('.') ?: "?")
                .append(':').append(maskDigits(label ?: ""))
                .append(':').append(if (node.clickable) 'c' else '-')
                .append(if (node.editable) 'e' else '-')
                .append(';')
        }
        return sb.toString()
    }

    /** Short labels that are mostly digits (clock "10:24", "3 new")
     *  collapse to a shape; long text keeps its digits. */
    fun maskDigits(text: String): String {
        val trimmed = text.trim()
        if (trimmed.length > 24) return trimmed
        return trimmed.replace(Regex("\\d+"), "#")
    }
}

/** Who may drive the phone right now. One lease at a time. */
enum class LeaseOwner { OWNER_TASK, HELPER, BACKGROUND, EXTERNAL }

data class ExecutionLease(
    val owner: LeaseOwner,
    val runId: String,
    val epoch: Long,
    val acquiredAtMillis: Long,
)

sealed interface LeaseVerdict {
    data class Granted(val lease: ExecutionLease) : LeaseVerdict
    data class Refused(val heldBy: LeaseOwner, val reason: String) : LeaseVerdict
}

/**
 * Single execution lease + takeover epoch.
 *
 * Rules: an owner task preempts helper/background/external work;
 * background work can never override an owner pause/stop; Stop
 * bumps the epoch and drops the lease, invalidating every queued
 * action that carries the old epoch.
 */
class TakeoverGate {
    private val epochCounter = AtomicLong(0)
    @Volatile private var lease: ExecutionLease? = null
    @Volatile private var ownerPaused: Boolean = false

    val epoch: Long get() = epochCounter.get()
    fun currentLease(): ExecutionLease? = lease
    fun isOwnerPaused(): Boolean = ownerPaused

    @Synchronized
    fun acquire(owner: LeaseOwner, runId: String, nowMillis: Long): LeaseVerdict {
        val held = lease
        if (ownerPaused && owner != LeaseOwner.OWNER_TASK) {
            return LeaseVerdict.Refused(
                LeaseOwner.OWNER_TASK,
                "Owner paused phone control; background work must wait.",
            )
        }
        if (held != null && held.runId != runId) {
            val mayPreempt = owner == LeaseOwner.OWNER_TASK &&
                held.owner != LeaseOwner.OWNER_TASK
            if (!mayPreempt) {
                return LeaseVerdict.Refused(
                    held.owner,
                    "Phone control is busy (${held.owner}); try again when it finishes.",
                )
            }
            epochCounter.incrementAndGet() // preempted run's queue is stale
        }
        val granted = ExecutionLease(owner, runId, epochCounter.get(), nowMillis)
        lease = granted
        return LeaseVerdict.Granted(granted)
    }

    @Synchronized
    fun release(runId: String) {
        if (lease?.runId == runId) lease = null
    }

    /** Owner Stop / touch takeover. Returns the new epoch. */
    @Synchronized
    fun takeover(): Long {
        lease = null
        return epochCounter.incrementAndGet()
    }

    @Synchronized
    fun setOwnerPaused(paused: Boolean) {
        ownerPaused = paused
        if (paused) epochCounter.incrementAndGet()
    }

    /** A queued action may dispatch only in its own epoch, under a
     *  lease that is still held by its run. */
    fun mayDispatch(lease: ExecutionLease): Boolean =
        lease.epoch == epochCounter.get() && this.lease?.runId == lease.runId

    fun isCurrentEpoch(epoch: Long): Boolean = epoch == epochCounter.get()
}
