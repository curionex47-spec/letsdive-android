package app.letsdive.core.onboarding

/**
 * First-launch onboarding gate (owner device feedback: premium first-launch
 * flow, shown once). Pure logic, JVM-tested.
 *
 * Rules:
 * - Until persisted settings have loaded, show neither onboarding nor Home
 *   (a loading surface) — defaulting to "not completed" flashed the
 *   onboarding screen on every launch.
 * - Onboarding shows only when settings loaded AND completion was never
 *   persisted. Completing or skipping persists completion; later launches
 *   go straight to Home.
 * - A permission revoked later is surfaced in Settings/readiness only;
 *   it never re-opens the first-launch flow.
 */
object OnboardingGate {
    enum class Destination { LOADING, ONBOARDING, HOME }

    fun destination(settingsLoaded: Boolean, onboardingComplete: Boolean): Destination =
        when {
            !settingsLoaded -> Destination.LOADING
            !onboardingComplete -> Destination.ONBOARDING
            else -> Destination.HOME
        }
}

/** The three grantable first-launch permissions + explained-only capture. */
enum class OnboardingPermission { OVERLAY, ACCESSIBILITY, NOTIFICATIONS }

data class OnboardingProgress(
    val granted: Set<OnboardingPermission>,
) {
    val total: Int = OnboardingPermission.entries.size
    val grantedCount: Int = granted.size
    val fraction: Float = if (total == 0) 1f else grantedCount.toFloat() / total
    val allGranted: Boolean = grantedCount == total
}
