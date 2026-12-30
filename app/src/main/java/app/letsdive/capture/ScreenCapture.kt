package app.letsdive.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import app.letsdive.MainActivity
import app.letsdive.R
import app.letsdive.core.automation.ScreenSnapshot
import app.letsdive.core.observation.AdaptiveSamplingController
import app.letsdive.core.observation.BoundedFrameQueue
import app.letsdive.core.observation.CaptureSessionMachine
import app.letsdive.core.observation.CaptureSessionState
import app.letsdive.core.observation.FrameSaveGuard
import app.letsdive.core.observation.FrameScaler
import app.letsdive.core.observation.MetricNames
import app.letsdive.core.observation.ObservationUncertainty
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.ObservationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream

/**
 * Phase 4 screen observation (spec §4.4, §5, §16 Phase 4). Clean-room.
 *
 * Privacy contract, enforced by construction:
 * - Capture exists only inside a user-consented MediaProjection session.
 *   Consent is requested fresh for every session (the platform token is
 *   single-use); there is no background or idle capture.
 * - Frames stay in memory (bounded queue, downscaled). Phase 13:
 *   the only frame that ever leaves the phone is one downscaled
 *   frame sent to the owner's keyed vision provider while sharing
 *   is active and the accessibility tree is empty, to ground a tap.
 *   Never on password screens, never stored.
 * - Saving one frame to app-private storage is an explicit owner action
 *   and is refused when a password field is on screen.
 * - A visible ongoing notification with Stop is shown for the whole
 *   session, in addition to Android's own capture indicators.
 */
object ScreenCaptureController {
    val machine = CaptureSessionMachine()
    val sampling = AdaptiveSamplingController()

    private val _state = MutableStateFlow(machine.state)
    val state: StateFlow<CaptureSessionState> = _state
    private val _reason = MutableStateFlow(machine.lastReason)
    val reason: StateFlow<String> = _reason
    private val _latestFrame = MutableStateFlow<Bitmap?>(null)
    val latestFrame: StateFlow<Bitmap?> = _latestFrame
    private val _frameInfo = MutableStateFlow<String?>(null)
    val frameInfo: StateFlow<String?> = _frameInfo
    private val _droppedFrames = MutableStateFlow(0L)
    val droppedFrames: StateFlow<Long> = _droppedFrames
    private val _savedFramePath = MutableStateFlow<String?>(null)
    val savedFramePath: StateFlow<String?> = _savedFramePath

    internal val frameQueue = BoundedFrameQueue<Bitmap>(capacity = 2)
    @Volatile internal var oneShotRequestedAtElapsed: Long? = null
    @Volatile internal var lastAcceptedAtMillis: Long? = null

    internal fun publishState() {
        _state.value = machine.state
        _reason.value = machine.lastReason
    }

    @Volatile private var latestFrameAtMillis: Long = 0L

    /** Age of the newest captured frame; Long.MAX_VALUE if none. */
    fun frameAgeMillis(nowMillis: Long = System.currentTimeMillis()): Long =
        if (latestFrameAtMillis == 0L) Long.MAX_VALUE
        else nowMillis - latestFrameAtMillis

    internal fun publishFrame(bitmap: Bitmap, info: String) {
        latestFrameAtMillis = System.currentTimeMillis()
        frameQueue.offer(bitmap)?.let { evicted ->
            if (evicted !== bitmap && !evicted.isRecycled) evicted.recycle()
        }
        _latestFrame.value = bitmap
        _frameInfo.value = info
    }

    internal fun noteDropped() { _droppedFrames.value += 1 }

    fun requestOneFrame(context: Context) {
        if (!machine.isActive) return
        oneShotRequestedAtElapsed = SystemClock.elapsedRealtime()
        context.startService(
            Intent(context, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_CAPTURE_ONE),
        )
    }

    fun setSampling(context: Context, enabled: Boolean, uncertainty: ObservationUncertainty, semanticSufficient: Boolean) {
        sampling.setEnabled(enabled)
        sampling.setUncertainty(uncertainty)
        sampling.setSemanticSufficient(semanticSufficient)
        if (machine.isActive) {
            context.startService(
                Intent(context, ScreenCaptureService::class.java)
                    .setAction(ScreenCaptureService.ACTION_SAMPLING_CHANGED),
            )
        }
    }

    fun stop(context: Context) {
        machine.stopByUser(); publishState()
        context.startService(
            Intent(context, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP),
        )
    }

    /** Explicit owner save of the current in-memory frame; guarded. */
    fun saveLatestFrame(context: Context, snapshot: ScreenSnapshot?): Pair<Boolean, String> {
        val frame = _latestFrame.value
            ?: return false to "No frame captured yet. Capture one frame first."
        val (allowed, why) = FrameSaveGuard.canSave(snapshot)
        if (!allowed) return false to why
        return runCatching {
            val dir = File(context.filesDir, "captures").apply { mkdirs() }
            val file = File(dir, "frame-${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { out ->
                check(frame.compress(Bitmap.CompressFormat.PNG, 100, out)) { "PNG encode failed" }
            }
            _savedFramePath.value = file.absolutePath
            true to "Saved one frame to app-private storage (${file.name}). It never leaves the device."
        }.getOrElse { false to "Save failed: ${it.message}" }
    }

    fun deleteSavedFrame(): Pair<Boolean, String> {
        val path = _savedFramePath.value ?: return false to "No saved frame."
        val deleted = runCatching { File(path).delete() }.getOrDefault(false)
        if (deleted) _savedFramePath.value = null
        return deleted to if (deleted) "Saved frame deleted." else "Could not delete saved frame."
    }

    internal fun clearFrames() {
        frameQueue.clear().forEach { if (!it.isRecycled) it.recycle() }
        _latestFrame.value = null
        latestFrameAtMillis = 0L
        _frameInfo.value = null
        oneShotRequestedAtElapsed = null
        lastAcceptedAtMillis = null
    }
}

class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var handler: Handler? = null
    @Volatile private var userStopping = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val metrics by lazy { ObservationRepository(LetsdiveDatabase.get(this).observationDao()) }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            // Android ended the session (revoked, single-app capture ended,
            // or projection.stop()). Honest expiry; new consent required.
            if (!userStopping) {
                ScreenCaptureController.machine.systemStopped()
                ScreenCaptureController.publishState()
            }
            cleanupProjection()
            stopSelf()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width > 0 && height > 0) resizeCapture(width, height)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startSession(intent)
            ACTION_STOP -> {
                userStopping = true
                runCatching { projection?.stop() }
                cleanupProjection()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            ACTION_CAPTURE_ONE, ACTION_SAMPLING_CHANGED -> Unit // state lives in controller
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startSession(intent: Intent) {
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (data == null) {
            ScreenCaptureController.machine.failed("Consent data missing; nothing captured.")
            ScreenCaptureController.publishState()
            stopSelf(); return
        }
        // Foreground service (mediaProjection type) must be running before
        // the projection is used on Android 14+ / targetSdk 36.
        startForegroundWithType()
        val manager = getSystemService(MediaProjectionManager::class.java)
        val proj = runCatching { manager.getMediaProjection(resultCode, data) }.getOrNull()
        if (proj == null) {
            ScreenCaptureController.machine.failed("Android refused the capture session; nothing captured.")
            ScreenCaptureController.publishState()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(); return
        }
        projection = proj
        userStopping = false
        // Callback must be registered before createVirtualDisplay.
        proj.registerCallback(projectionCallback, handler())
        val metricsDisplay = resources.displayMetrics
        createCapture(metricsDisplay.widthPixels, metricsDisplay.heightPixels, metricsDisplay.densityDpi)
        ScreenCaptureController.machine.consentGranted()
        ScreenCaptureController.publishState()
    }

    private fun handler(): Handler {
        handlerThread?.let { return handler!! }
        val thread = HandlerThread("letsdive-capture").apply { start() }
        handlerThread = thread
        return Handler(thread.looper).also { handler = it }
    }

    private fun createCapture(width: Int, height: Int, densityDpi: Int) {
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r -> onImage(r) }, handler())
        imageReader = reader
        virtualDisplay = projection?.createVirtualDisplay(
            "letsdive-observation", width, height, densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler(),
        )
    }

    private fun resizeCapture(width: Int, height: Int) {
        val density = resources.displayMetrics.densityDpi
        val oldReader = imageReader
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ r -> onImage(r) }, handler())
        imageReader = reader
        virtualDisplay?.resize(width, height, density)
        virtualDisplay?.surface = reader.surface
        oldReader?.close()
    }

    private fun onImage(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        val started = SystemClock.elapsedRealtime()
        val oneShotAt = ScreenCaptureController.oneShotRequestedAtElapsed
        val now = System.currentTimeMillis()
        val sampling = ScreenCaptureController.sampling
        val accept = oneShotAt != null ||
            sampling.shouldAcceptFrame(now, ScreenCaptureController.lastAcceptedAtMillis)
        if (!accept) {
            // Idle/over-rate frames are dropped immediately, never stored.
            image.close()
            ScreenCaptureController.noteDropped()
            return
        }
        try {
            val bitmap = imageToDownscaledBitmap(image) ?: return
            ScreenCaptureController.oneShotRequestedAtElapsed = null
            ScreenCaptureController.lastAcceptedAtMillis = now
            val cost = if (oneShotAt != null) started - oneShotAt
                else SystemClock.elapsedRealtime() - started
            ScreenCaptureController.publishFrame(
                bitmap,
                "${bitmap.width}×${bitmap.height} downscaled frame, in memory only, " +
                    "captured ${java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date(now))}",
            )
            scope.launch {
                metrics.record(MetricNames.CAPTURE_COST, cost.coerceAtLeast(0))
                metrics.record(MetricNames.SCREENSHOT_COUNT, 1)
            }
        } finally {
            image.close()
        }
    }

    private fun imageToDownscaledBitmap(image: Image): Bitmap? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val paddedWidth = image.width + if (pixelStride > 0) rowPadding / pixelStride else 0
        val full = createBitmap(paddedWidth, image.height)
        buffer.rewind()
        full.copyPixelsFromBuffer(buffer)
        val cropped = if (paddedWidth != image.width) {
            Bitmap.createBitmap(full, 0, 0, image.width, image.height).also { full.recycle() }
        } else full
        val (tw, th) = FrameScaler.scaledSize(cropped.width, cropped.height)
        if (tw == cropped.width && th == cropped.height) return cropped
        return cropped.scale(tw, th).also { cropped.recycle() }
    }

    private fun cleanupProjection() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        projection?.let { runCatching { it.unregisterCallback(projectionCallback) } }
        projection = null
        ScreenCaptureController.sampling.setEnabled(false)
        ScreenCaptureController.clearFrames()
    }

    override fun onDestroy() {
        cleanupProjection()
        handlerThread?.quitSafely()
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundWithType() {
        val channelId = "letsdive_capture"
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(channelId, "Screen observation", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown only while you have consented to a screen-capture session."
            },
        )
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("LETSDIVE is observing the screen")
            .setContentText(
                "Consented session. A frame may go to your chosen " +
                    "vision AI to find a tap. Tap Stop to end.",
            )
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(openIntent)
            .addAction(0, "Stop", stopIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 29) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    companion object {
        const val ACTION_START = "app.letsdive.capture.START"
        const val ACTION_STOP = "app.letsdive.capture.STOP"
        const val ACTION_CAPTURE_ONE = "app.letsdive.capture.ONE"
        const val ACTION_SAMPLING_CHANGED = "app.letsdive.capture.SAMPLING"
        private const val EXTRA_RESULT_CODE = "result_code"
        private const val EXTRA_RESULT_DATA = "result_data"
        private const val NOTIFICATION_ID = 4204

        /** Start after Android consent returned OK. Token is single-use. */
        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
