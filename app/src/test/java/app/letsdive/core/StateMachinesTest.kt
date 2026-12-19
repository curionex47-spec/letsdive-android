package app.letsdive.core

import app.letsdive.core.automation.AutomationState
import app.letsdive.core.automation.AutomationStateMachine
import app.letsdive.core.automation.IllegalTransitionException
import app.letsdive.core.project.IllegalProjectTransitionException
import app.letsdive.core.project.ProjectState
import app.letsdive.core.project.ProjectWorkerStateMachine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StateMachinesTest {

    @Test fun automationHappyPathRequiresVerification() {
        var s = AutomationState.IDLE
        for (next in listOf(
            AutomationState.OBSERVING, AutomationState.PLANNING,
            AutomationState.TARGET_VALIDATION, AutomationState.RISK_CHECK,
            AutomationState.EXECUTING, AutomationState.WAITING_FOR_STATE_CHANGE,
            AutomationState.VERIFYING, AutomationState.CHECKPOINTING,
            AutomationState.COMPLETED,
        )) {
            s = AutomationStateMachine.transition(s, next)
        }
        assertEquals(AutomationState.COMPLETED, s)
        assertTrue(AutomationStateMachine.isTerminal(s))
    }

    @Test fun dispatchAloneCannotCompleteAnAction() {
        assertFalse(
            AutomationStateMachine.canTransition(
                AutomationState.EXECUTING, AutomationState.COMPLETED,
            ),
        )
        assertThrows(IllegalTransitionException::class.java) {
            AutomationStateMachine.transition(AutomationState.EXECUTING, AutomationState.COMPLETED)
        }
    }

    @Test fun uncertainOutcomeMustInspectBeforeRetry() {
        assertFalse(
            AutomationStateMachine.canTransition(
                AutomationState.UNCERTAIN_OUTCOME, AutomationState.EXECUTING,
            ),
        )
        assertTrue(
            AutomationStateMachine.canTransition(
                AutomationState.UNCERTAIN_OUTCOME, AutomationState.OBSERVING,
            ),
        )
    }

    @Test fun approvalGateIsReachableAndSkippableOnlyFromRiskCheck() {
        assertTrue(
            AutomationStateMachine.canTransition(
                AutomationState.RISK_CHECK, AutomationState.AWAITING_APPROVAL,
            ),
        )
        assertFalse(
            AutomationStateMachine.canTransition(
                AutomationState.PLANNING, AutomationState.EXECUTING,
            ),
        )
    }

    @Test fun terminalAutomationStatesRejectEverything() {
        for (terminal in listOf(
            AutomationState.COMPLETED, AutomationState.CANCELLED, AutomationState.FAILED_PERMANENT,
        )) {
            for (target in AutomationState.entries) {
                assertFalse("$terminal -> $target", AutomationStateMachine.canTransition(terminal, target))
            }
        }
    }

    @Test fun projectPipelineHappyPath() {
        var s = ProjectState.RECEIVED
        for (next in listOf(
            ProjectState.INTAKE, ProjectState.FILE_INVENTORY,
            ProjectState.REQUIREMENTS_MODEL, ProjectState.RESEARCH, ProjectState.PLAN,
            ProjectState.WORK_PACKAGE, ProjectState.PROVIDER_SELECTION,
            ProjectState.SUBMISSION, ProjectState.MONITORING,
            ProjectState.RESULT_RETRIEVAL, ProjectState.INDEPENDENT_QA,
            ProjectState.FINAL_PACKAGING, ProjectState.REPORT, ProjectState.COMPLETED,
        )) {
            s = ProjectWorkerStateMachine.transition(s, next)
        }
        assertEquals(ProjectState.COMPLETED, s)
    }

    @Test fun projectCannotSkipQaOrReport() {
        assertFalse(
            ProjectWorkerStateMachine.canTransition(
                ProjectState.RESULT_RETRIEVAL, ProjectState.COMPLETED,
            ),
        )
        assertFalse(
            ProjectWorkerStateMachine.canTransition(
                ProjectState.INDEPENDENT_QA, ProjectState.COMPLETED,
            ),
        )
        assertFalse(
            ProjectWorkerStateMachine.canTransition(
                ProjectState.CORRECTION, ProjectState.COMPLETED,
            ),
        )
        assertThrows(IllegalProjectTransitionException::class.java) {
            ProjectWorkerStateMachine.transition(ProjectState.MONITORING, ProjectState.COMPLETED)
        }
    }

    @Test fun correctionLoopReentersThroughWorkPackage() {
        assertTrue(
            ProjectWorkerStateMachine.canTransition(
                ProjectState.INDEPENDENT_QA, ProjectState.CORRECTION,
            ),
        )
        assertTrue(
            ProjectWorkerStateMachine.canTransition(
                ProjectState.CORRECTION, ProjectState.WORK_PACKAGE,
            ),
        )
    }

    @Test fun quotaWaitAndPauseAreReachable() {
        assertTrue(
            ProjectWorkerStateMachine.canTransition(
                ProjectState.PROVIDER_SELECTION, ProjectState.WAITING_FOR_QUOTA_RESET,
            ),
        )
        assertTrue(
            ProjectWorkerStateMachine.canTransition(ProjectState.MONITORING, ProjectState.PAUSED),
        )
        assertTrue(
            ProjectWorkerStateMachine.canTransition(ProjectState.PAUSED, ProjectState.CANCELLED),
        )
    }

    @Test fun terminalProjectStatesRejectEverything() {
        for (terminal in listOf(ProjectState.COMPLETED, ProjectState.CANCELLED, ProjectState.FAILED)) {
            for (target in ProjectState.entries) {
                assertFalse("$terminal -> $target", ProjectWorkerStateMachine.canTransition(terminal, target))
            }
        }
    }
}
