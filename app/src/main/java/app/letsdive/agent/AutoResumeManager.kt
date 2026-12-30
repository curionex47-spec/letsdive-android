package app.letsdive.agent

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import app.letsdive.MainActivity
import app.letsdive.accessibility.AccessibilityBridge
import app.letsdive.core.agent.AutoResumeDecision
import app.letsdive.core.agent.AutoResumePolicy
import app.letsdive.core.agent.ResumeGrants
import app.letsdive.core.project.ProjectState
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.MemoryRepository
import app.letsdive.data.ProjectRepository
import app.letsdive.data.ProviderRepository
import app.letsdive.data.SecureKeyStore
import app.letsdive.data.SettingsRepository
import app.letsdive.data.toAssignment
import app.letsdive.overlay.FloatingAssistantService
import app.letsdive.overlay.OverlayPermission
import app.letsdive.project.ProjectWorkerRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Auto-resume triggers (owner directive). Every Android-legal path funnels
 * here: app launch, AccessibilityService connected, overlay FGS start,
 * BOOT_COMPLETED / MY_PACKAGE_REPLACED, and an inexact AlarmManager
 * watchdog. Only RUNNING-interrupted checkpoints resume; owner pause/stop
 * never does ([AutoResumePolicy]). Missing grants/key/quota defer with an
 * exact notification; stale tasks are marked and notified, never dropped
 * silently. Force-stop blocks all of this until manual launch (Android
 * rule) — the launch trigger then fires immediately.
 */
object AutoResumeManager {

    enum class Trigger {
        APP_LAUNCH, ACCESSIBILITY_CONNECTED, OVERLAY_START,
        BOOT, PACKAGE_REPLACED, WATCHDOG, NOTIFICATION_TAP,
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private const val CHANNEL_ID = "letsdive_resume"
    private const val NOTIFICATION_ID = 4207

    fun trigger(context: Context, source: Trigger) {
        val appContext = context.applicationContext
        scope.launch { runCatching { evaluate(appContext, source) } }
    }

    private suspend fun evaluate(context: Context, source: Trigger) {
        val settings = SettingsRepository(context).settings.first()
        if (!settings.autoResumeEnabled) return
        val db = LetsdiveDatabase.get(context)
        val memory = MemoryRepository(db.memoryDao())
        val checkpoint = memory.latestCheckpoint()

        // Project Worker: resume active (not paused/blocked/waiting) projects
        // interrupted mid-pipeline, inside the same staleness window. The
        // pipeline itself blocks honestly if the provider is absent, and
        // its duplicate-submission guard prevents repeats.
        runCatching {
            val projects = ProjectRepository(db.projectDao())
                .observeAll().first()
            val now = System.currentTimeMillis()
            projects.map { it.toAssignment() }
                .filter { a ->
                    a.state !in setOf(
                        ProjectState.PAUSED, ProjectState.BLOCKED,
                        ProjectState.COMPLETED, ProjectState.CANCELLED,
                        ProjectState.FAILED, ProjectState.WAITING_FOR_USER,
                        ProjectState.WAITING_FOR_AUTH,
                        ProjectState.WAITING_FOR_PERMISSION,
                        ProjectState.WAITING_FOR_QUOTA_RESET,
                    ) && a.id !in ProjectWorkerRunner.running.value &&
                        now - a.lastProgressAtMillis <
                        settings.autoResumeWindowHours * 3_600_000L
                }
                .forEach { ProjectWorkerRunner.run(context, it.id) }
        }

        if (AgentRunner.isRunning) return
        val quotaAvailable = runCatching {
            val used = ProviderRepository(db.providerDao())
                .requestsToday(settings.selectedProviderId, System.currentTimeMillis())
            used < (settings.providerDailyCap - settings.providerReserveRequests)
                .coerceAtLeast(1)
        }.getOrDefault(false)
        val grants = ResumeGrants(
            overlayGranted = OverlayPermission.canDraw(context),
            accessibilityConnected = AccessibilityBridge.connected.value,
            providerKeyPresent = SecureKeyStore(context)
                .hasKey(settings.selectedProviderId),
            quotaAvailable = quotaAvailable,
        )
        // Uncertain external submission in history: inspect-only resume.
        val uncertain = checkpoint?.history?.any {
            it.contains("UNCERTAIN", ignoreCase = true)
        } == true

        when (val decision = AutoResumePolicy.decide(
            checkpoint = checkpoint,
            nowMillis = System.currentTimeMillis(),
            grants = grants,
            windowHours = settings.autoResumeWindowHours,
            uncertainSubmission = uncertain,
            enabled = settings.autoResumeEnabled,
        )) {
            AutoResumeDecision.InspectOnly -> {
                // An external submission may or may not have landed.
                // Never resume acting automatically: notify the owner
                // to inspect first, so nothing is ever duplicated.
                notify(
                    context,
                    "Check before resuming",
                    "\"${checkpoint!!.task.take(80)}\" was interrupted " +
                        "around a send/submit, so LETSDIVE will not " +
                        "resume it by itself. Open the app, check " +
                        "whether it went through, then resume manually.",
                )
            }
            AutoResumeDecision.Resume -> {
                // Pill + cursor need the overlay FGS; background-start may be
                // blocked (Android 12+) — fall back to a tap notification.
                val overlayStarted = if (settings.floatingEnabled) {
                    runCatching {
                        FloatingAssistantService.start(context); true
                    }.getOrDefault(false)
                } else true
                if (!overlayStarted &&
                    (source == Trigger.BOOT || source == Trigger.PACKAGE_REPLACED ||
                        source == Trigger.WATCHDOG)
                ) {
                    notify(
                        context,
                        "Tap to resume task",
                        "Android blocked background start. Tap and LETSDIVE " +
                            "resumes \"${checkpoint!!.task.take(80)}\" by itself.",
                    )
                    return
                }
                AgentRunner.captionHook?.invoke("Resuming task…")
                AgentRunner.autoResumeCheckpoint(context, checkpoint!!)
            }
            is AutoResumeDecision.Defer -> {
                val missing = decision.missing.joinToString(", ")
                AgentRunner.captionHook?.invoke("Task waiting: $missing")
                notify(
                    context,
                    "Task waiting to resume",
                    "\"${checkpoint!!.task.take(80)}\" will resume by itself " +
                        "once available: $missing.",
                )
            }
            is AutoResumeDecision.MarkStale -> {
                memory.saveCheckpoint(
                    checkpoint!!.copy(
                        status = "STALE",
                        updatedAtMillis = System.currentTimeMillis(),
                    ),
                )
                notify(
                    context,
                    "Task marked stale",
                    "\"${checkpoint.task.take(80)}\" was interrupted more than " +
                        "${settings.autoResumeWindowHours}h ago and was not " +
                        "auto-resumed. Open LETSDIVE to restart it manually.",
                )
            }
            is AutoResumeDecision.NoAutoResume -> Unit // owner pause/stop etc.
        }
    }

    fun notify(context: Context, title: String, body: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID, "Task auto-resume",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Interrupted task resume status" },
        )
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_AUTO_RESUME, true)
        }
        val pending = PendingIntent.getActivity(
            context, NOTIFICATION_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(pending)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    /** Inexact watchdog (no exact-alarm permission, no WorkManager dep). */
    fun scheduleWatchdog(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return
        val intent = Intent(context, WatchdogReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            context, WATCHDOG_REQUEST, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        runCatching {
            alarm.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + WATCHDOG_INTERVAL_MILLIS,
                WATCHDOG_INTERVAL_MILLIS,
                pending,
            )
        }
    }

    const val EXTRA_AUTO_RESUME = "letsdive_auto_resume"
    private const val WATCHDOG_REQUEST = 4208
    private const val WATCHDOG_INTERVAL_MILLIS = 30L * 60 * 1000
}

/** BOOT_COMPLETED + MY_PACKAGE_REPLACED (protected system broadcasts). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val source = when (intent?.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED ->
                AutoResumeManager.Trigger.PACKAGE_REPLACED
            else -> AutoResumeManager.Trigger.BOOT
        }
        AutoResumeManager.scheduleWatchdog(context)
        // Try overlay FGS restart first (may be blocked on Android 12+;
        // AutoResumeManager then posts the tap-to-resume fallback).
        AutoResumeManager.trigger(context, source)
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        AutoResumeManager.trigger(context, AutoResumeManager.Trigger.WATCHDOG)
    }
}

/** Referenced for SDK-gated FGS exception handling documentation. */
internal val fgsRestrictionSdk = Build.VERSION_CODES.S
