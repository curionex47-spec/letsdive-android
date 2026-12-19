package app.letsdive.core

import app.letsdive.core.risk.ActionKind
import app.letsdive.core.risk.RiskClassifier
import app.letsdive.core.risk.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskClassifierTest {
    @Test fun lowRiskExamples() {
        assertEquals(RiskLevel.LOW, RiskClassifier.classify(ActionKind.NAVIGATE))
        assertEquals(RiskLevel.LOW, RiskClassifier.classify(ActionKind.SCROLL))
        assertEquals(RiskLevel.LOW, RiskClassifier.classify(ActionKind.SEARCH_PUBLIC))
        assertEquals(RiskLevel.LOW, RiskClassifier.classify(ActionKind.PREPARE_LOCAL_DRAFT))
    }

    @Test fun mediumRiskExamples() {
        assertEquals(RiskLevel.MEDIUM, RiskClassifier.classify(ActionKind.SEND_MESSAGE))
        assertEquals(RiskLevel.MEDIUM, RiskClassifier.classify(ActionKind.POST_CONTENT))
        assertEquals(RiskLevel.MEDIUM, RiskClassifier.classify(ActionKind.SUBMIT_PUBLIC_FORM))
    }

    @Test fun highRiskExamples() {
        assertEquals(RiskLevel.HIGH, RiskClassifier.classify(ActionKind.PAYMENT))
        assertEquals(RiskLevel.HIGH, RiskClassifier.classify(ActionKind.DELETE_IMPORTANT_DATA))
        assertEquals(RiskLevel.HIGH, RiskClassifier.classify(ActionKind.CHANGE_SECURITY_SETTINGS))
        assertEquals(RiskLevel.HIGH, RiskClassifier.classify(ActionKind.DISCLOSE_CREDENTIALS))
    }

    @Test fun unknownActionIsHighRiskNeverLow() {
        assertEquals(RiskLevel.HIGH, RiskClassifier.classify(ActionKind.UNKNOWN))
    }

    @Test fun confirmationPolicy() {
        assertFalse(RiskClassifier.requiresConfirmation(RiskLevel.LOW))
        assertTrue(RiskClassifier.requiresConfirmation(RiskLevel.MEDIUM))
        assertFalse(RiskClassifier.requiresConfirmation(RiskLevel.MEDIUM, mediumRiskAutoApproved = true))
        assertTrue(RiskClassifier.requiresConfirmation(RiskLevel.HIGH))
        assertTrue(RiskClassifier.requiresConfirmation(RiskLevel.HIGH, mediumRiskAutoApproved = true))
    }
}
