package app.letsdive.core.helper

/**
 * Optional Shizuku helper — pure rules (v1.7.0).
 *
 * The helper is OFF by default and only ever runs when the owner
 * turned it on, started Shizuku themselves, and granted LETSDIVE in
 * Shizuku's own dialog. It exposes fixed primitives only: there is
 * no shell command, no text injection and no settings change anywhere
 * in this surface, so nothing a model (or injected screen text) says
 * can turn into a command. Every argument is validated here in the
 * app AND again inside the helper process before it acts.
 *
 * The helper is one rung of the tap ladder (after accessibility
 * gestures, before vision). When it is absent, stopped, not granted
 * or dead, the ladder skips it silently and work continues exactly
 * as before.
 */
enum class HelperStatus(val plainWords: String) {
    /** Owner has not turned the helper on. Default. */
    OFF("Off. LETSDIVE works without it."),
    /** Turned on, but the Shizuku app is not installed. */
    NOT_INSTALLED("Shizuku app not found on this phone."),
    /** Shizuku installed but its server is not running. */
    SERVER_STOPPED("Shizuku is not running. Open Shizuku and tap Start."),
    /** Running, but LETSDIVE has not been granted yet. */
    NOT_GRANTED("Shizuku is running. Allow LETSDIVE in Shizuku."),
    /** Granted and the helper answered a ping. */
    READY("Helper ready. It helps only when a tap does not land."),
    /** Was ready, then the helper/Shizuku process died. */
    DEAD("Helper stopped. Taps use the normal way again."),
}

/** Fixed primitives. Deliberately no shell, no text, no settings. */
sealed interface HelperPrimitive {
    data class Tap(val x: Int, val y: Int) : HelperPrimitive
    data class LongPress(val x: Int, val y: Int, val holdMillis: Int) :
        HelperPrimitive
    data class Swipe(
        val fromX: Int, val fromY: Int,
        val toX: Int, val toY: Int,
        val durationMillis: Int,
    ) : HelperPrimitive
    data class Key(val keyCode: Int) : HelperPrimitive
    data object Screenshot : HelperPrimitive
    data class LaunchApp(val packageName: String) : HelperPrimitive
}

object HelperValidation {
    const val MAX_HOLD_MILLIS = 3_000
    const val MIN_HOLD_MILLIS = 350
    const val MAX_SWIPE_MILLIS = 2_000
    const val MIN_SWIPE_MILLIS = 60

    /**
     * Key allowlist (Android KeyEvent codes): Back, Home, Enter,
     * Delete, Tab, D-pad, App switch. No power, no volume, no
     * credential/IME keys — the helper can never type a password.
     */
    val ALLOWED_KEY_CODES: Set<Int> = setOf(
        4,    // KEYCODE_BACK
        3,    // KEYCODE_HOME
        66,   // KEYCODE_ENTER
        67,   // KEYCODE_DEL
        61,   // KEYCODE_TAB
        19, 20, 21, 22, 23, // DPAD up/down/left/right/center
        187,  // KEYCODE_APP_SWITCH
    )

    private val packagePattern =
        Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun validPoint(x: Int, y: Int, screenWidth: Int, screenHeight: Int): Boolean =
        screenWidth > 0 && screenHeight > 0 &&
            x in 2 until screenWidth - 1 && y in 2 until screenHeight - 1

    fun validPackage(packageName: String): Boolean =
        packageName.length in 3..255 && packagePattern.matches(packageName)

    /**
     * Validate one primitive against the live screen size. Returns a
     * plain-words refusal, or null when the primitive may run. Used
     * app-side before the call and helper-side before acting, so a
     * tampered caller still cannot exceed these bounds.
     */
    fun refusal(
        primitive: HelperPrimitive,
        screenWidth: Int,
        screenHeight: Int,
    ): String? = when (primitive) {
        is HelperPrimitive.Tap ->
            if (validPoint(primitive.x, primitive.y, screenWidth, screenHeight)) null
            else "tap point is off the screen"
        is HelperPrimitive.LongPress -> when {
            !validPoint(primitive.x, primitive.y, screenWidth, screenHeight) ->
                "hold point is off the screen"
            primitive.holdMillis !in MIN_HOLD_MILLIS..MAX_HOLD_MILLIS ->
                "hold time out of range"
            else -> null
        }
        is HelperPrimitive.Swipe -> when {
            !validPoint(primitive.fromX, primitive.fromY, screenWidth, screenHeight) ||
                !validPoint(primitive.toX, primitive.toY, screenWidth, screenHeight) ->
                "swipe point is off the screen"
            primitive.durationMillis !in MIN_SWIPE_MILLIS..MAX_SWIPE_MILLIS ->
                "swipe time out of range"
            else -> null
        }
        is HelperPrimitive.Key ->
            if (primitive.keyCode in ALLOWED_KEY_CODES) null
            else "that key is not allowed"
        HelperPrimitive.Screenshot -> null
        is HelperPrimitive.LaunchApp ->
            if (validPackage(primitive.packageName)) null
            else "that app name is not valid"
    }
}

/**
 * Safety gate in front of every helper action. The helper never
 * helps on password, one-time-code, CAPTCHA or security screens —
 * those stay with the owner, exactly like the accessibility path.
 */
object HelperGate {
    fun mayRun(
        optIn: Boolean,
        status: HelperStatus,
        targetIsPassword: Boolean,
        screenLooksLikeSecurityCheck: Boolean,
    ): Boolean =
        optIn && status == HelperStatus.READY &&
            !targetIsPassword && !screenLooksLikeSecurityCheck

    private val securityWords = listOf(
        "captcha", "i'm not a robot", "i am not a robot",
        "one-time code", "one time code", "verification code",
        "enter otp", "otp code", "two-step verification",
        "2-step verification", "confirm your identity",
        "verify it's you", "verify it is you", "security check",
        "enter your pin", "unlock pattern", "fingerprint to continue",
    )

    /** True when visible labels suggest a security/MFA/CAPTCHA screen. */
    fun screenLooksLikeSecurityCheck(labels: Collection<String>): Boolean {
        val joined = labels.joinToString(" ").lowercase()
        return securityWords.any { it in joined }
    }
}
