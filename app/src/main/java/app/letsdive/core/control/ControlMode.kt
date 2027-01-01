package app.letsdive.core.control

/**
 * Two control modes (v1.7.0).
 *
 * [NO_CURSOR] is the default: taps, swipes and holds happen seamlessly
 * with no travelling cursor. The speech bubble still shows what is
 * happening, and freehand/annotation ink appears only when the owner
 * asked LETSDIVE to explain or show something.
 *
 * [CURSOR] is the travelling-cursor mode: the cursor glides to each
 * target before the action lands, bubble below it.
 *
 * Auto-switch: when a step fails in No-Cursor mode, the cursor appears
 * for the retry of that same step so the owner can see where it lands.
 * As soon as that step finishes (worked or not), control returns to
 * the owner's chosen mode. The cursor is only ever borrowed for one
 * step; it never becomes the new default by itself.
 */
enum class ControlMode(val stored: String, val pillLabel: String) {
    NO_CURSOR("NO_CURSOR", "No cursor"),
    CURSOR("CURSOR", "Cursor"),
    ;

    companion object {
        /** Unknown/legacy values fall back to the seamless default. */
        fun fromStored(value: String?): ControlMode =
            entries.firstOrNull { it.stored == value } ?: NO_CURSOR
    }
}

/** What the overlay should draw for one action. */
data class ControlPresentation(
    /** Travelling cursor glides to the target before acting. */
    val showTravellingCursor: Boolean,
    /** Speech bubble with the plain-words caption. */
    val showBubble: Boolean,
    /** Freehand/annotation ink (explaining only, never routine). */
    val showAnnotation: Boolean,
    /** Small ripple/ring at the exact landing point. */
    val showLandingRipple: Boolean,
)

object ControlModePolicy {
    /**
     * Presentation for [effective] mode. Annotation ink is gated on
     * [explaining] in BOTH modes: routine work never draws on screen.
     */
    fun presentation(
        effective: ControlMode,
        explaining: Boolean,
        captionEnabled: Boolean = true,
    ): ControlPresentation = when (effective) {
        ControlMode.NO_CURSOR -> ControlPresentation(
            showTravellingCursor = false,
            showBubble = captionEnabled,
            showAnnotation = explaining,
            showLandingRipple = true,
        )
        ControlMode.CURSOR -> ControlPresentation(
            showTravellingCursor = true,
            showBubble = captionEnabled,
            showAnnotation = explaining,
            showLandingRipple = true,
        )
    }

    /** Gesture set each mode may use; identical power, different show. */
    fun gestureSet(mode: ControlMode): Set<String> = when (mode) {
        ControlMode.NO_CURSOR -> setOf(
            "tap", "long_press", "swipe", "scroll", "set_text",
            "back", "home", "submit", "open_app",
        )
        ControlMode.CURSOR -> setOf(
            "tap", "long_press", "swipe", "scroll", "set_text",
            "back", "home", "submit", "open_app",
        )
    }
}

/**
 * Mode state machine. [preferred] is the owner's remembered choice;
 * [effective] is what is on screen right now. They differ only while
 * the cursor is borrowed for one retry after a No-Cursor step failed.
 */
class ControlModeStateMachine(preferred: ControlMode = ControlMode.NO_CURSOR) {
    var preferred: ControlMode = preferred
        private set
    var effective: ControlMode = preferred
        private set

    /** True while the cursor is borrowed for a single retry step. */
    val cursorBorrowed: Boolean
        get() = effective == ControlMode.CURSOR &&
            preferred == ControlMode.NO_CURSOR

    /** Owner changed the setting: applies now and is remembered. */
    fun setPreferred(mode: ControlMode) {
        preferred = mode
        effective = mode
    }

    /**
     * A step failed. In No-Cursor mode the cursor appears for the
     * retry; in Cursor mode nothing changes. Returns true when the
     * mode actually switched (so the pill can say so once).
     */
    fun onStepFailed(): Boolean {
        if (preferred == ControlMode.NO_CURSOR &&
            effective == ControlMode.NO_CURSOR
        ) {
            effective = ControlMode.CURSOR
            return true
        }
        return false
    }

    /**
     * The borrowed-cursor step finished (worked or failed for good):
     * switch straight back to the owner's mode. Also called on task
     * end/stop so a borrowed cursor never lingers.
     */
    fun onStepFinished(): Boolean {
        if (cursorBorrowed) {
            effective = preferred
            return true
        }
        return false
    }

    /** Pill indicator text: always names the mode actually in use. */
    fun pillLabel(): String = when {
        cursorBorrowed -> "Cursor for this step"
        else -> effective.pillLabel
    }
}
