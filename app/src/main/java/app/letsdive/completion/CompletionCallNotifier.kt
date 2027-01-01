package app.letsdive.completion

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.letsdive.R
import app.letsdive.core.call.CallPresentation
import app.letsdive.core.call.CompletionCallMachine
import app.letsdive.core.call.CompletionCallPolicy
import app.letsdive.core.call.CompletionOutcome
import app.letsdive.core.call.CompletionSummary
import app.letsdive.data.AppSettings
import app.letsdive.data.SettingsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * Task-complete call notification (v2 owner add). Permission-honest:
 * full-screen incoming-call style only when Android allows the
 * full-screen intent (Android 14+ may require the owner to grant it
 * in Settings — see Settings → Task-complete call); otherwise a
 * heads-up/silent banner. Quiet mode + quiet-banner option = silent
 * banner. Decline/Snooze are real notification actions; snooze
 * re-rings after [CompletionCallPolicy.SNOOZE_MINUTES] minutes via
 * an inexact alarm window (no exact-alarm permission needed).
 */
object CompletionCallNotifier {
    const val NOTIFICATION_ID = 4201
    private const val CHANNEL_CALL = "task_complete_call"
    private const val CHANNEL_BANNER = "task_complete_banner"
    private const val PREFS = "completion_call"
    private const val KEY_PENDING = "pending_summary_json"
    const val ACTION_DECLINE = "app.letsdive.completion.DECLINE"
    const val ACTION_SNOOZE = "app.letsdive.completion.SNOOZE"
    const val ACTION_RERING = "app.letsdive.completion.RERING"

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager?.canUseFullScreenIntent() == true
    }

    fun notificationsAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context)
            .areNotificationsEnabled()
    }

    /** Ring/banner for a finished task. Returns what was shown. */
    fun notify(
        context: Context,
        settings: AppSettings,
        summary: CompletionSummary,
    ): CallPresentation {
        val presentation = CompletionCallPolicy.presentation(
            enabled = settings.completionCallEnabled,
            quietMode = settings.voiceMode != "VOICE",
            quietBanner = settings.completionCallQuietBanner,
            canUseFullScreenIntent = canUseFullScreenIntent(context),
            notificationsAllowed = notificationsAllowed(context),
        )
        if (presentation == CallPresentation.NONE) return presentation
        savePending(context, summary)
        show(context, summary, presentation)
        return presentation
    }

    private fun show(
        context: Context,
        summary: CompletionSummary,
        presentation: CallPresentation,
    ) {
        val manager = context.getSystemService(NotificationManager::class.java)
            ?: return
        val fullScreen = presentation == CallPresentation.FULL_SCREEN
        val channelId = if (fullScreen) CHANNEL_CALL else CHANNEL_BANNER
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_CALL, "Task-complete call",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description =
                        "Rings like a call when a task finishes, so you " +
                        "can answer and talk about what was done."
                },
            )
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_BANNER, "Task-complete banner",
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = "Silent banner when a task finishes (Quiet mode)."
                    setSound(null, null)
                },
            )
        }
        val answerIntent = Intent(context, CompletionCallActivity::class.java)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP,
            )
        val answerPi = PendingIntent.getActivity(
            context, 1, answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        fun actionPi(action: String, code: Int): PendingIntent =
            PendingIntent.getBroadcast(
                context, code,
                Intent(context, CompletionCallReceiver::class.java)
                    .setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE,
            )
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("LETSDIVE — ${summary.headline}")
            .setContentText(summary.task.take(120))
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(summary.summary.ifBlank { summary.task }),
            )
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setContentIntent(answerPi)
            .addAction(0, "Answer", answerPi)
            .addAction(0, "Decline", actionPi(ACTION_DECLINE, 2))
            .addAction(
                0, "Snooze ${CompletionCallPolicy.SNOOZE_MINUTES} min",
                actionPi(ACTION_SNOOZE, 3),
            )
            .setAutoCancel(false)
            .setOngoing(fullScreen)
            .setTimeoutAfter(90_000)
        if (fullScreen) {
            builder.setPriority(NotificationCompat.PRIORITY_MAX)
                .setFullScreenIntent(answerPi, true)
                .setSound(
                    RingtoneManager.getDefaultUri(
                        RingtoneManager.TYPE_RINGTONE,
                    ),
                )
        } else {
            builder.setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
        }
        val notification = builder.build().apply {
            if (fullScreen) {
                flags = flags or android.app.Notification.FLAG_INSISTENT
            }
        }
        runCatching { manager.notify(NOTIFICATION_ID, notification) }
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            ?.cancel(NOTIFICATION_ID)
    }

    fun snooze(context: Context) {
        cancel(context)
        val alarm = context.getSystemService(AlarmManager::class.java)
            ?: return
        val pi = PendingIntent.getBroadcast(
            context, 4,
            Intent(context, CompletionCallReceiver::class.java)
                .setAction(ACTION_RERING),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = CompletionCallMachine.snoozeUntilMillis(
            System.currentTimeMillis(),
        )
        // Inexact window: no exact-alarm permission, may ring a
        // little after the snooze time — honest, battery-friendly.
        runCatching {
            alarm.setWindow(AlarmManager.RTC_WAKEUP, at, 60_000, pi)
        }
    }

    fun rering(context: Context) {
        val summary = loadPending(context) ?: return
        val settings = runBlocking {
            runCatching {
                SettingsRepository(context).settings.first()
            }.getOrNull()
        } ?: return
        notify(context, settings, summary)
    }

    fun savePending(context: Context, summary: CompletionSummary) {
        val json = JSONObject().apply {
            put("task", summary.task)
            put("outcome", summary.outcome.name)
            put("summary", summary.summary)
            put("did", JSONArray(summary.didSteps))
            put("didNot", JSONArray(summary.didNotSteps))
            put("journal", JSONArray(summary.journalLines))
            put("provider", summary.providerId)
            put("model", summary.modelId)
            put("finishedAt", summary.finishedAtMillis)
            summary.taskId?.let { put("taskId", it) }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_PENDING, json.toString()).apply()
    }

    fun loadPending(context: Context): CompletionSummary? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PENDING, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            fun list(key: String): List<String> {
                val array = json.optJSONArray(key) ?: return emptyList()
                return (0 until array.length()).map { array.optString(it) }
                    .filter { it.isNotBlank() }
            }
            CompletionSummary(
                task = json.optString("task"),
                outcome = CompletionOutcome.valueOf(
                    json.optString("outcome", "DONE"),
                ),
                summary = json.optString("summary"),
                didSteps = list("did"),
                didNotSteps = list("didNot"),
                journalLines = list("journal"),
                providerId = json.optString("provider"),
                modelId = json.optString("model"),
                finishedAtMillis = json.optLong("finishedAt"),
                taskId = if (json.has("taskId")) {
                    json.optLong("taskId")
                } else {
                    null
                },
            )
        }.getOrNull()
    }

    fun clearPending(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_PENDING).apply()
    }
}

class CompletionCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CompletionCallNotifier.ACTION_DECLINE -> {
                CompletionCallNotifier.cancel(context)
                CompletionCallNotifier.clearPending(context)
            }
            CompletionCallNotifier.ACTION_SNOOZE ->
                CompletionCallNotifier.snooze(context)
            CompletionCallNotifier.ACTION_RERING ->
                CompletionCallNotifier.rering(context)
        }
    }
}
