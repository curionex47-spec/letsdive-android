package app.letsdive.core.agent

import app.letsdive.core.memory.AgentCheckpoint

/**
 * Auto-resume policy (owner directive): an interrupted RUNNING task resumes
 * by itself on every Android-legal trigger; an owner pause/stop NEVER
 * auto-resumes. Pure logic; Android triggers live in agent/AutoResumeManager.
 */
enum class CheckpointKind {
    RUNNING_INTERRUPTED, PAUSED_BY_OWNER, STOPPED_BY_OWNER,
    COMPLETED, FAILED, STALE, OTHER,
}

object CheckpointClassifier {
    fun classify(status: String): CheckpointKind = when (status.uppercase()) {
        "RUNNING" -> CheckpointKind.RUNNING_INTERRUPTED
        "PAUSED_BY_OWNER", "PAUSED" -> CheckpointKind.PAUSED_BY_OWNER
        "STOPPED_BY_OWNER", "STOPPED" -> CheckpointKind.STOPPED_BY_OWNER
        "DONE", "COMPLETED" -> CheckpointKind.COMPLETED
        "FAILED", "STEP_LIMIT", "LOOP_DETECTED", "STALLED" -> CheckpointKind.FAILED
        "STALE" -> CheckpointKind.STALE
        else -> CheckpointKind.OTHER
    }
}

data class ResumeGrants(
    val overlayGranted: Boolean,
    val accessibilityConnected: Boolean,
    val providerKeyPresent: Boolean,
    val quotaAvailable: Boolean,
) {
    fun missing(): List<String> = buildList {
        if (!overlayGranted) add("Display-over-apps permission")
        if (!accessibilityConnected) add("Accessibility service (enable LETSDIVE automation)")
        if (!providerKeyPresent) add("free provider API key (Provider Center)")
        if (!quotaAvailable) add("free quota (daily cap/reserve reached; resets tomorrow)")
    }
}

sealed interface AutoResumeDecision {
    data object Resume : AutoResumeDecision
    data class Defer(val missing: List<String>) : AutoResumeDecision
    data class MarkStale(val ageMillis: Long) : AutoResumeDecision
    data class NoAutoResume(val reason: String) : AutoResumeDecision
    /** Uncertain external submission: re-observe/inspect, never repeat it. */
    data object InspectOnly : AutoResumeDecision
}

object AutoResumePolicy {
    const val DEFAULT_WINDOW_HOURS = 24

    fun decide(
        checkpoint: AgentCheckpoint?,
        nowMillis: Long,
        grants: ResumeGrants,
        windowHours: Int = DEFAULT_WINDOW_HOURS,
        uncertainSubmission: Boolean = false,
        enabled: Boolean = true,
    ): AutoResumeDecision {
        if (!enabled) return AutoResumeDecision.NoAutoResume("Auto-resume disabled by owner.")
        if (checkpoint == null || checkpoint.task.isBlank()) {
            return AutoResumeDecision.NoAutoResume("No checkpointed task.")
        }
        return when (CheckpointClassifier.classify(checkpoint.status)) {
            CheckpointKind.PAUSED_BY_OWNER -> AutoResumeDecision.NoAutoResume(
                "Paused by owner; never auto-resumes.",
            )
            CheckpointKind.STOPPED_BY_OWNER -> AutoResumeDecision.NoAutoResume(
                "Stopped by owner; never auto-resumes.",
            )
            CheckpointKind.COMPLETED ->
                AutoResumeDecision.NoAutoResume("Task already completed.")
            CheckpointKind.FAILED ->
                AutoResumeDecision.NoAutoResume("Task ended ${checkpoint.status}; owner decides retry.")
            CheckpointKind.STALE ->
                AutoResumeDecision.NoAutoResume("Task already marked stale.")
            CheckpointKind.OTHER ->
                AutoResumeDecision.NoAutoResume("Unknown checkpoint state ${checkpoint.status}.")
            CheckpointKind.RUNNING_INTERRUPTED -> {
                val age = nowMillis - checkpoint.updatedAtMillis
                val window = windowHours.coerceIn(1, 24 * 7) * 3_600_000L
                when {
                    age > window -> AutoResumeDecision.MarkStale(age)
                    uncertainSubmission -> AutoResumeDecision.InspectOnly
                    grants.missing().isNotEmpty() ->
                        AutoResumeDecision.Defer(grants.missing())
                    else -> AutoResumeDecision.Resume
                }
            }
        }
    }
}
