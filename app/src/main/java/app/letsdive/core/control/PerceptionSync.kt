package app.letsdive.core.control

import app.letsdive.core.helper.HelperStatus

/**
 * Owner design: 3-4 ways LETSDIVE sees/works, synced on one task.
 * 1 Accessibility tree (exact labels/bounds, main screen)
 * 2 Live vision (streaming frames to vision model, not one screenshot)
 * 3 Background virtual second screen (same phone/apps, agent works
 *   there while owner uses main screen) — feasibility-gated
 * 4 Shizuku helper (privileged input/screenshot/launch)
 * Routes share task state/checkpoint; losing one route falls back
 * within the allowed set, never silently moving a detached
 * background task onto the owner's real screen.
 */
enum class PerceptionRoute {
    ACCESSIBILITY_TREE, LIVE_VISION, VIRTUAL_BACKGROUND, SHIZUKU_HELPER,
}

data class PerceptionPlan(
    val primary: PerceptionRoute,
    val synced: List<PerceptionRoute>,
    val plainWords: String,
    val virtualDisplayRequested: Boolean,
)

object PerceptionSync {
    fun plan(
        autopilotOn: Boolean,
        backgroundScreenEnabled: Boolean,
        helperStatus: HelperStatus,
        accessibilityReady: Boolean,
        visionReady: Boolean,
        virtualProbePassed: Boolean,
    ): PerceptionPlan {
        val helperReady = helperStatus == HelperStatus.READY
        if (autopilotOn && backgroundScreenEnabled && helperReady &&
            virtualProbePassed
        ) {
            return PerceptionPlan(
                PerceptionRoute.VIRTUAL_BACKGROUND,
                listOfNotNull(
                    PerceptionRoute.VIRTUAL_BACKGROUND,
                    PerceptionRoute.LIVE_VISION.takeIf { visionReady },
                    PerceptionRoute.SHIZUKU_HELPER,
                    PerceptionRoute.ACCESSIBILITY_TREE.takeIf { accessibilityReady },
                ),
                "Working on a background screen. Your main screen is yours.",
                virtualDisplayRequested = true,
            )
        }
        if (autopilotOn && backgroundScreenEnabled && helperReady) {
            // Auto-create attempt on Autopilot ON; until the device
            // probe passes, work stays on the main screen (fallback),
            // and the attempt result updates the probe honestly.
            return PerceptionPlan(
                if (accessibilityReady) PerceptionRoute.ACCESSIBILITY_TREE
                else PerceptionRoute.LIVE_VISION,
                listOfNotNull(
                    PerceptionRoute.ACCESSIBILITY_TREE.takeIf { accessibilityReady },
                    PerceptionRoute.LIVE_VISION.takeIf { visionReady },
                    PerceptionRoute.SHIZUKU_HELPER,
                ),
                "Trying a background screen; until this phone proves " +
                    "it, LETSDIVE works on your main screen.",
                virtualDisplayRequested = true,
            )
        }
        return PerceptionPlan(
            if (accessibilityReady) PerceptionRoute.ACCESSIBILITY_TREE
            else PerceptionRoute.LIVE_VISION,
            listOfNotNull(
                PerceptionRoute.ACCESSIBILITY_TREE.takeIf { accessibilityReady },
                PerceptionRoute.LIVE_VISION.takeIf { visionReady },
                PerceptionRoute.SHIZUKU_HELPER.takeIf { helperReady },
            ),
            "Working on your main screen" +
                if (helperReady) " with helper help." else ".",
            virtualDisplayRequested = false,
        )
    }
}
