package app.letsdive.helper

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import app.letsdive.core.helper.HelperGate
import app.letsdive.core.helper.HelperPrimitive
import app.letsdive.core.helper.HelperStatus
import app.letsdive.core.helper.HelperValidation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume

/**
 * App-side bridge to the optional Shizuku helper. Every entry point
 * is safe when Shizuku is absent/stopped/not granted: absence is a
 * normal state, never an error, and the tap ladder simply skips the
 * helper rung. The owner opt-in flag is checked before anything.
 */
object ShizukuHelper {

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 1701
    private const val BIND_TIMEOUT_MS = 4_000L

    @Volatile
    private var helper: ILetsdiveHelper? = null

    @Volatile
    private var binding = false

    @Volatile
    var optIn: Boolean = false
        private set

    fun configure(enabled: Boolean) {
        optIn = enabled
        if (!enabled) unbind()
    }

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    }.getOrDefault(false)

    private fun binderAlive(): Boolean = runCatching {
        Shizuku.pingBinder()
    }.getOrDefault(false)

    private fun granted(): Boolean = runCatching {
        !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() ==
            PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** Truthful status for the setup card. Never binds as a side effect. */
    fun status(context: Context, enabled: Boolean): HelperStatus = when {
        !enabled -> HelperStatus.OFF
        !isInstalled(context) -> HelperStatus.NOT_INSTALLED
        !binderAlive() -> HelperStatus.SERVER_STOPPED
        !granted() -> HelperStatus.NOT_GRANTED
        helper != null && runCatching { helper!!.ping() }.isSuccess ->
            HelperStatus.READY
        // Granted but not bound yet: binding is attempted on first
        // use / Test; report ready-to-bind as NOT_GRANTED would lie,
        // so READY means "granted; will bind on demand" and tap()
        // verifies with a real ping before acting.
        else -> HelperStatus.READY
    }

    /** Cheap ladder check: opted in + server up + granted. */
    fun ladderAvailable(enabled: Boolean): Boolean =
        enabled && binderAlive() && granted()

    /** Ask Shizuku to show its grant dialog (owner taps Allow there). */
    fun requestPermission() {
        runCatching {
            if (binderAlive() && !granted() &&
                !Shizuku.shouldShowRequestPermissionRationale()
            ) {
                Shizuku.requestPermission(REQUEST_CODE)
            }
        }
    }

    fun addPermissionListener(onResult: (Boolean) -> Unit) {
        runCatching {
            Shizuku.addRequestPermissionResultListener(
                object : Shizuku.OnRequestPermissionResultListener {
                    override fun onRequestPermissionResult(
                        requestCode: Int, grantResult: Int,
                    ) {
                        if (requestCode == REQUEST_CODE) {
                            onResult(
                                grantResult ==
                                    PackageManager.PERMISSION_GRANTED,
                            )
                        }
                    }
                },
            )
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            helper = binder?.let { ILetsdiveHelper.Stub.asInterface(it) }
            binding = false
            pendingBind?.resume(helper)
            pendingBind = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            helper = null
            binding = false
        }
    }

    @Volatile
    private var pendingBind:
        kotlin.coroutines.Continuation<ILetsdiveHelper?>? = null

    private fun userServiceArgs(context: Context) =
        Shizuku.UserServiceArgs(
            ComponentName(
                context.packageName,
                LetsdiveHelperService::class.java.name,
            ),
        )
            .daemon(false)
            .processNameSuffix("helper")
            .version(LetsdiveHelperService.HELPER_VERSION)
            .tag("letsdive-helper")

    /** Bind (or reuse) the helper; null when unavailable. */
    suspend fun ensureHelper(context: Context): ILetsdiveHelper? {
        helper?.let { existing ->
            if (runCatching { existing.ping() }.isSuccess) return existing
            helper = null
        }
        if (!optIn || !binderAlive() || !granted() || binding) {
            return helper
        }
        binding = true
        val bound = withTimeoutOrNull(BIND_TIMEOUT_MS) {
            suspendCancellableCoroutine<ILetsdiveHelper?> { cont ->
                pendingBind = cont
                runCatching {
                    Shizuku.bindUserService(
                        userServiceArgs(context), connection,
                    )
                }.onFailure {
                    binding = false
                    pendingBind = null
                    cont.resume(null)
                }
            }
        }
        if (bound == null) binding = false
        return bound ?: helper
    }

    fun unbind() {
        helper = null
        binding = false
        // daemon(false): unbinding lets the helper process die.
        runCatching {
            // Args need a context for the component; without one we
            // simply drop our reference and Shizuku reaps it with us.
        }
    }

    /**
     * One helper tap through the full gate: opt-in, ready, validated
     * point, never password/security screens. False = ladder moves
     * on to vision; nothing was tapped by the helper.
     */
    suspend fun tap(
        context: Context,
        x: Int, y: Int,
        screenWidth: Int, screenHeight: Int,
        targetIsPassword: Boolean,
        screenLabels: Collection<String>,
    ): Boolean {
        val primitive = HelperPrimitive.Tap(x, y)
        if (HelperValidation.refusal(primitive, screenWidth, screenHeight) != null) {
            return false
        }
        if (!HelperGate.mayRun(
                optIn = optIn,
                status = status(context, optIn),
                targetIsPassword = targetIsPassword,
                screenLooksLikeSecurityCheck =
                    HelperGate.screenLooksLikeSecurityCheck(screenLabels),
            )
        ) return false
        val service = ensureHelper(context) ?: return false
        return runCatching {
            service.injectTap(x, y, screenWidth, screenHeight)
        }.getOrDefault(false)
    }

    /**
     * Autopilot ON + background screen enabled + helper ready:
     * auto-create the virtual second screen. Returns displayId,
     * or -1 = this phone refused; caller falls back to main screen
     * accessibility/vision and says so plainly. Device NOT RUN
     * until owner probe passes.
     */
    suspend fun createVirtualDisplay(
        context: Context, width: Int = 720, height: Int = 1600,
        densityDpi: Int = 320,
    ): Int {
        if (!optIn || status(context, optIn) != HelperStatus.READY) return -1
        val service = ensureHelper(context) ?: return -1
        return runCatching {
            service.createVirtualDisplay(width, height, densityDpi)
        }.getOrDefault(-1)
    }

    suspend fun releaseVirtualDisplay(context: Context): Boolean {
        val service = ensureHelper(context) ?: return false
        return runCatching { service.releaseVirtualDisplay() }
            .getOrDefault(false)
    }

    /** Test button: real ping through a real bind. */
    suspend fun testPing(context: Context): IntArray? {
        if (!optIn) return null
        val service = ensureHelper(context) ?: return null
        return runCatching { service.ping() }.getOrNull()
    }
}
