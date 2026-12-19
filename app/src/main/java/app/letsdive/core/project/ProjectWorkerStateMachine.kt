package app.letsdive.core.project

/**
 * Autonomous Project Worker pipeline state machine (spec §6.1). Pure
 * Kotlin. Every transition is intended to be persisted and auditable by the
 * Phase 7 worker; the legality rules are fixed and tested in Phase 1.
 *
 * Invariants: a task reaches COMPLETED only via REPORT (an evidence-based
 * completion report, §6.11), and CORRECTION loops back to MONITORING —
 * never straight to COMPLETED.
 */
enum class ProjectState {
    RECEIVED, INTAKE, FILE_INVENTORY, REQUIREMENTS_MODEL, RESEARCH, PLAN,
    WORK_PACKAGE, PROVIDER_SELECTION, SUBMISSION, MONITORING,
    RESULT_RETRIEVAL, INDEPENDENT_QA, CORRECTION, FINAL_PACKAGING, REPORT,
    COMPLETED,
    PAUSED, WAITING_FOR_USER, WAITING_FOR_AUTH, WAITING_FOR_PERMISSION,
    WAITING_FOR_QUOTA_RESET, BLOCKED, CANCELLED, FAILED,
}

class IllegalProjectTransitionException(val from: ProjectState, val to: ProjectState) :
    IllegalStateException("Illegal project-worker transition: $from -> $to")

object ProjectWorkerStateMachine {

    private val terminal = setOf(ProjectState.COMPLETED, ProjectState.CANCELLED, ProjectState.FAILED)

    /** States from which the owner/system may pause, block or cancel. */
    private val interruptible = ProjectState.entries.toSet() - terminal -
        setOf(ProjectState.PAUSED, ProjectState.BLOCKED)

    private val forward: Map<ProjectState, Set<ProjectState>> = mapOf(
        ProjectState.RECEIVED to setOf(ProjectState.INTAKE),
        ProjectState.INTAKE to setOf(
            ProjectState.FILE_INVENTORY, ProjectState.WAITING_FOR_USER,
        ),
        ProjectState.FILE_INVENTORY to setOf(ProjectState.REQUIREMENTS_MODEL),
        ProjectState.REQUIREMENTS_MODEL to setOf(
            ProjectState.RESEARCH, ProjectState.WAITING_FOR_USER,
        ),
        ProjectState.RESEARCH to setOf(ProjectState.PLAN),
        ProjectState.PLAN to setOf(ProjectState.WORK_PACKAGE, ProjectState.WAITING_FOR_USER),
        ProjectState.WORK_PACKAGE to setOf(ProjectState.PROVIDER_SELECTION),
        ProjectState.PROVIDER_SELECTION to setOf(
            ProjectState.SUBMISSION, ProjectState.WAITING_FOR_QUOTA_RESET,
            ProjectState.WAITING_FOR_PERMISSION,
        ),
        ProjectState.SUBMISSION to setOf(
            ProjectState.MONITORING, ProjectState.WAITING_FOR_AUTH,
            ProjectState.WAITING_FOR_QUOTA_RESET,
        ),
        ProjectState.MONITORING to setOf(
            ProjectState.RESULT_RETRIEVAL, ProjectState.WAITING_FOR_AUTH,
            ProjectState.WAITING_FOR_QUOTA_RESET,
        ),
        ProjectState.RESULT_RETRIEVAL to setOf(ProjectState.INDEPENDENT_QA),
        ProjectState.INDEPENDENT_QA to setOf(
            ProjectState.CORRECTION, ProjectState.FINAL_PACKAGING,
        ),
        // Correction re-enters through provider selection/submission and is
        // monitored again; bounded by iteration/time/quota budgets (§6.10).
        ProjectState.CORRECTION to setOf(
            ProjectState.WORK_PACKAGE, ProjectState.WAITING_FOR_USER,
        ),
        ProjectState.FINAL_PACKAGING to setOf(ProjectState.REPORT),
        ProjectState.REPORT to setOf(ProjectState.COMPLETED),
        ProjectState.WAITING_FOR_USER to setOf(ProjectState.INTAKE, ProjectState.PLAN),
        ProjectState.WAITING_FOR_AUTH to setOf(ProjectState.SUBMISSION, ProjectState.MONITORING),
        ProjectState.WAITING_FOR_PERMISSION to setOf(ProjectState.PROVIDER_SELECTION),
        ProjectState.WAITING_FOR_QUOTA_RESET to setOf(
            ProjectState.PROVIDER_SELECTION, ProjectState.SUBMISSION,
        ),
        ProjectState.PAUSED to setOf(ProjectState.INTAKE), // resume re-validates intake
        ProjectState.BLOCKED to setOf(ProjectState.INTAKE),
        ProjectState.COMPLETED to emptySet(),
        ProjectState.CANCELLED to emptySet(),
        ProjectState.FAILED to emptySet(),
    )

    fun canTransition(from: ProjectState, to: ProjectState): Boolean {
        if (to in forward.getValue(from)) return true
        if (from in interruptible && to in setOf(
                ProjectState.PAUSED, ProjectState.BLOCKED,
                ProjectState.CANCELLED, ProjectState.FAILED,
            )
        ) return true
        if (from == ProjectState.PAUSED && to in setOf(ProjectState.CANCELLED, ProjectState.FAILED)) return true
        if (from == ProjectState.BLOCKED && to in setOf(ProjectState.CANCELLED, ProjectState.FAILED)) return true
        return false
    }

    fun isTerminal(state: ProjectState): Boolean = state in terminal

    fun transition(from: ProjectState, to: ProjectState): ProjectState {
        if (!canTransition(from, to)) throw IllegalProjectTransitionException(from, to)
        return to
    }
}
