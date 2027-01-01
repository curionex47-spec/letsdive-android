package app.letsdive.helper

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import app.letsdive.core.helper.HelperPrimitive
import app.letsdive.core.helper.HelperValidation
import kotlin.math.roundToInt

/**
 * Shizuku UserService: runs in a separate process with shell identity
 * (UID 2000, or root 0) ONLY when the owner started Shizuku and
 * granted LETSDIVE. Fixed primitives only — every argument is
 * re-validated here with the same rules the app used, so even a
 * tampered caller cannot exceed them. No shell strings exist in
 * this class; input goes through UiAutomation.injectInputEvent
 * (reflectively connected, accessibility services NOT suppressed),
 * with InputManager injection as fallback. Hidden-API access is
 * unrestricted in this process but unstable across OEMs, so every
 * reflective call is guarded and failure returns false, never crash.
 */
class LetsdiveHelperService : ILetsdiveHelper.Stub {

    private val context: Context?

    constructor() {
        context = null
    }

    constructor(context: Context) {
        this.context = context
    }

    @Volatile
    private var uiAutomation: Any? = null

    override fun destroy() {
        runCatching {
            uiAutomation?.javaClass
                ?.getMethod("disconnect")
                ?.invoke(uiAutomation)
        }
        uiAutomation = null
        System.exit(0)
    }

    override fun ping(): IntArray =
        intArrayOf(android.os.Process.myUid(), HELPER_VERSION)

    override fun injectTap(
        x: Int, y: Int, screenWidth: Int, screenHeight: Int,
    ): Boolean {
        if (HelperValidation.refusal(
                HelperPrimitive.Tap(x, y), screenWidth, screenHeight,
            ) != null
        ) return false
        val now = SystemClock.uptimeMillis()
        return inject(motion(now, now, MotionEvent.ACTION_DOWN, x, y)) &&
            inject(
                motion(now, now + TAP_HOLD_MS, MotionEvent.ACTION_UP, x, y),
            )
    }

    override fun injectLongPress(
        x: Int, y: Int, holdMillis: Int,
        screenWidth: Int, screenHeight: Int,
    ): Boolean {
        if (HelperValidation.refusal(
                HelperPrimitive.LongPress(x, y, holdMillis),
                screenWidth, screenHeight,
            ) != null
        ) return false
        val now = SystemClock.uptimeMillis()
        if (!inject(motion(now, now, MotionEvent.ACTION_DOWN, x, y))) {
            return false
        }
        Thread.sleep(holdMillis.toLong())
        return inject(
            motion(
                now, SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP, x, y,
            ),
        )
    }

    override fun injectSwipe(
        fromX: Int, fromY: Int, toX: Int, toY: Int,
        durationMillis: Int, screenWidth: Int, screenHeight: Int,
    ): Boolean {
        if (HelperValidation.refusal(
                HelperPrimitive.Swipe(
                    fromX, fromY, toX, toY, durationMillis,
                ),
                screenWidth, screenHeight,
            ) != null
        ) return false
        val start = SystemClock.uptimeMillis()
        if (!inject(
                motion(start, start, MotionEvent.ACTION_DOWN, fromX, fromY),
            )
        ) return false
        val steps = (durationMillis / SWIPE_STEP_MS).coerceIn(4, 60)
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            val x = (fromX + (toX - fromX) * t).roundToInt()
            val y = (fromY + (toY - fromY) * t).roundToInt()
            Thread.sleep((durationMillis / steps).toLong().coerceAtLeast(1))
            if (!inject(
                    motion(
                        start, SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_MOVE, x, y,
                    ),
                )
            ) {
                inject(
                    motion(
                        start, SystemClock.uptimeMillis(),
                        MotionEvent.ACTION_CANCEL, x, y,
                    ),
                )
                return false
            }
        }
        return inject(
            motion(
                start, SystemClock.uptimeMillis(),
                MotionEvent.ACTION_UP, toX, toY,
            ),
        )
    }

    override fun injectKey(keyCode: Int): Boolean {
        if (HelperValidation.refusal(
                HelperPrimitive.Key(keyCode), 1, 1,
            ) != null
        ) return false
        val now = SystemClock.uptimeMillis()
        return inject(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)) &&
            inject(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    override fun screenshot(): Bitmap? = runCatching {
        val automation = automation() ?: return null
        automation.javaClass.getMethod("takeScreenshot")
            .invoke(automation) as? Bitmap
    }.getOrNull()

    override fun launchApp(packageName: String): Boolean {
        if (!HelperValidation.validPackage(packageName)) return false
        val ctx = context ?: return false
        return runCatching {
            val intent = ctx.packageManager
                .getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    // ---- injection plumbing -------------------------------------------

    private fun motion(
        downTime: Long, eventTime: Long, action: Int, x: Int, y: Int,
    ): MotionEvent = MotionEvent.obtain(
        downTime, eventTime, action, x.toFloat(), y.toFloat(), 0,
    ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }

    private fun inject(event: MotionEvent): Boolean = try {
        injectEvent(event)
    } finally {
        event.recycle()
    }

    private fun inject(event: KeyEvent): Boolean = injectEvent(event)

    private fun injectEvent(event: android.view.InputEvent): Boolean {
        // Preferred: UiAutomation.injectInputEvent(event, sync=true).
        automation()?.let { automation ->
            val ok = runCatching {
                automation.javaClass
                    .getMethod(
                        "injectInputEvent",
                        android.view.InputEvent::class.java,
                        Boolean::class.javaPrimitiveType,
                    )
                    .invoke(automation, event, true) as? Boolean
            }.getOrNull()
            if (ok == true) return true
        }
        // Fallback: InputManager.injectInputEvent(event, mode=0 async).
        return runCatching {
            val inputManagerClass = Class.forName("android.hardware.input.InputManager")
            val getInstance = inputManagerClass.getMethod("getInstance")
            val manager = getInstance.invoke(null)
            inputManagerClass
                .getMethod(
                    "injectInputEvent",
                    android.view.InputEvent::class.java,
                    Int::class.javaPrimitiveType,
                )
                .invoke(manager, event, 0) as? Boolean ?: false
        }.getOrDefault(false)
    }

    /**
     * Reflectively connect UiAutomation with
     * FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES (1 shl 1) so
     * LETSDIVE's own accessibility service keeps receiving events
     * while the helper is connected. Connected lazily, reused, and
     * disconnected in destroy(). Any failure = null (fallback path).
     */
    private fun automation(): Any? {
        uiAutomation?.let { return it }
        synchronized(this) {
            uiAutomation?.let { return it }
            val created = runCatching {
                val looperClass = Class.forName("android.os.Looper")
                val mainLooper = looperClass.getMethod("getMainLooper")
                    .invoke(null)
                val connectionClass =
                    Class.forName("android.app.UiAutomationConnection")
                val connection = connectionClass
                    .getDeclaredConstructor().newInstance()
                val automationClass = Class.forName("android.app.UiAutomation")
                val connectionInterface =
                    Class.forName("android.app.IUiAutomationConnection")
                val automation = automationClass
                    .getDeclaredConstructor(looperClass, connectionInterface)
                    .newInstance(mainLooper, connection)
                // connect(flags): 0x2 = don't suppress accessibility.
                runCatching {
                    automationClass
                        .getMethod(
                            "connect", Int::class.javaPrimitiveType,
                        )
                        .invoke(automation, FLAG_DONT_SUPPRESS_A11Y)
                }.onFailure {
                    automationClass.getMethod("connect").invoke(automation)
                }
                automation
            }.getOrNull()
            uiAutomation = created
            return created
        }
    }

    companion object {
        const val HELPER_VERSION = 1
        private const val TAP_HOLD_MS = 60L
        private const val SWIPE_STEP_MS = 16
        private const val FLAG_DONT_SUPPRESS_A11Y = 0x00000002
    }
}
