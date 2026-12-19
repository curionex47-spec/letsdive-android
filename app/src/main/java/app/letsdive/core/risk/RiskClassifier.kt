package app.letsdive.core.risk

/**
 * Action risk classification (spec §4.7). Pure Kotlin and deliberately
 * conservative: an action kind that is not explicitly known is HIGH risk,
 * never low. No model or workflow may override this policy.
 */
enum class RiskLevel { LOW, MEDIUM, HIGH }

/** What the automation engine is about to do, in policy terms. */
enum class ActionKind {
    // Low: reversible, local or read-only.
    NAVIGATE, SCROLL, SEARCH_PUBLIC, READ_CONTENT, OPEN_FILE,
    PREPARE_LOCAL_DRAFT, COPY_NON_SENSITIVE_TEXT, ORGANISE_LOCAL_FILES_REVERSIBLE,

    // Medium: visible to other people or hard to fully undo.
    SEND_MESSAGE, POST_CONTENT, SUBMIT_PUBLIC_FORM, EDIT_SHARED_FILE,
    CHANGE_COLLABORATIVE_SETTINGS,

    // High: money, deletion, security, credentials, irreversible publication.
    MONEY_TRANSFER, PURCHASE, PAYMENT, FINANCIAL_TRADE, DELETE_IMPORTANT_DATA,
    CLOSE_ACCOUNT, CHANGE_SECURITY_SETTINGS, PUBLISH_IRREVERSIBLE,
    SIGN_AGREEMENT, DISCLOSE_CREDENTIALS, GRANT_BROAD_ACCESS,
    MEDICAL_LEGAL_FINANCIAL_DECISION,

    /** Anything the classifier has not been taught. Always HIGH. */
    UNKNOWN,
}

object RiskClassifier {

    fun classify(kind: ActionKind): RiskLevel = when (kind) {
        ActionKind.NAVIGATE, ActionKind.SCROLL, ActionKind.SEARCH_PUBLIC,
        ActionKind.READ_CONTENT, ActionKind.OPEN_FILE, ActionKind.PREPARE_LOCAL_DRAFT,
        ActionKind.COPY_NON_SENSITIVE_TEXT, ActionKind.ORGANISE_LOCAL_FILES_REVERSIBLE,
        -> RiskLevel.LOW

        ActionKind.SEND_MESSAGE, ActionKind.POST_CONTENT, ActionKind.SUBMIT_PUBLIC_FORM,
        ActionKind.EDIT_SHARED_FILE, ActionKind.CHANGE_COLLABORATIVE_SETTINGS,
        -> RiskLevel.MEDIUM

        ActionKind.MONEY_TRANSFER, ActionKind.PURCHASE, ActionKind.PAYMENT,
        ActionKind.FINANCIAL_TRADE, ActionKind.DELETE_IMPORTANT_DATA,
        ActionKind.CLOSE_ACCOUNT, ActionKind.CHANGE_SECURITY_SETTINGS,
        ActionKind.PUBLISH_IRREVERSIBLE, ActionKind.SIGN_AGREEMENT,
        ActionKind.DISCLOSE_CREDENTIALS, ActionKind.GRANT_BROAD_ACCESS,
        ActionKind.MEDICAL_LEGAL_FINANCIAL_DECISION, ActionKind.UNKNOWN,
        -> RiskLevel.HIGH
    }

    /**
     * Whether point-of-action user confirmation is required before executing.
     * LOW: no (autonomous under configured permissions). MEDIUM: yes by
     * default until reliable controls exist; the owner may relax it in
     * settings later. HIGH: always; a plan containing a high-risk action
     * must stop before it.
     */
    fun requiresConfirmation(level: RiskLevel, mediumRiskAutoApproved: Boolean = false): Boolean =
        when (level) {
            RiskLevel.LOW -> false
            RiskLevel.MEDIUM -> !mediumRiskAutoApproved
            RiskLevel.HIGH -> true
        }
}
