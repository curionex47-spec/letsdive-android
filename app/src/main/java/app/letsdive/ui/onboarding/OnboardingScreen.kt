package app.letsdive.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.app.role.RoleManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.letsdive.accessibility.AccessibilityBridge
import app.letsdive.core.onboarding.OnboardingPermission
import app.letsdive.core.onboarding.OnboardingProgress
import app.letsdive.overlay.OverlayPermission
import app.letsdive.ui.designsystem.BrandMark
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.StateRow
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen

/**
 * Premium first-launch flow (owner device feedback). Shown once: the gate
 * in AppShell only routes here until completion is persisted; finishing
 * or skipping persists it and later launches go straight to Home.
 * Permission cards launch the real Android flows and re-check live on
 * return (resume), never by polling. Correct contrast in light and dark:
 * everything sits on a themed Surface with onBackground/onSurface text.
 */
@Composable
fun OnboardingScreen(onFinish: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var overlayGranted by remember { mutableStateOf(OverlayPermission.canDraw(context)) }
    var accessibilityGranted by remember {
        mutableStateOf(AccessibilityBridge.isEnabledInSettings(context))
    }
    var notificationsGranted by remember { mutableStateOf(notificationsGranted(context)) }
    var micGranted by remember { mutableStateOf(micGranted(context)) }
    var assistantHeld by remember { mutableStateOf(assistantRoleHeld(context)) }
    var batteryOk by remember { mutableStateOf(batteryUnrestricted(context)) }

    fun refresh() {
        overlayGranted = OverlayPermission.canDraw(context)
        accessibilityGranted = AccessibilityBridge.isEnabledInSettings(context)
        notificationsGranted = notificationsGranted(context)
        micGranted = micGranted(context)
        assistantHeld = assistantRoleHeld(context)
        batteryOk = batteryUnrestricted(context)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh() }
    val micLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh() }

    val progress = OnboardingProgress(
        buildSet {
            if (overlayGranted) add(OnboardingPermission.OVERLAY)
            if (accessibilityGranted) add(OnboardingPermission.ACCESSIBILITY)
            if (notificationsGranted) add(OnboardingPermission.NOTIFICATIONS)
        },
    )

    Box(modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.xl),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(Modifier.size(48.dp), routeColor = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = DiveSpacing.md)) {
                    Text(
                        "LETSDIVE",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        "Your phone, on autopilot",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(DiveSpacing.xl))
            Text(
                "Give the assignment once.\nI handle the rest.",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(DiveSpacing.sm))
            Text(
                "A few quick permissions. Skip any — change them later in Settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(DiveSpacing.lg))
            Text(
                "${progress.grantedCount} of ${progress.total} permissions granted",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            LinearProgressIndicator(
                progress = { progress.fraction },
                modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm)
                    .semantics {
                        contentDescription =
                            "Onboarding progress ${progress.grantedCount} of ${progress.total}"
                    },
            )

            Spacer(Modifier.height(DiveSpacing.lg))
            PermissionCard(
                title = "Display over other apps",
                detail = "The control pill and cursor over other apps.",
                granted = overlayGranted,
                onEnable = { context.startActivity(OverlayPermission.settingsIntent(context)) },
            )
            PermissionCard(
                title = "Accessibility automation",
                detail = "Lets me read screens and tap/type for your tasks. Passwords are never read.",
                granted = accessibilityGranted,
                onEnable = { context.startActivity(AccessibilityBridge.settingsIntent()) },
            )
            PermissionCard(
                title = "Notifications",
                detail = "Pause/stop controls while I work. No marketing.",
                granted = notificationsGranted,
                onEnable = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        refresh()
                    }
                },
            )
            PermissionCard(
                title = "Microphone — tap once, talk",
                detail = "Only while you tap Talk. Hear whole command first. No audio saved. Skip = typing still works.",
                granted = micGranted,
                onEnable = { micLauncher.launch(Manifest.permission.RECORD_AUDIO) },
            )
            PermissionCard(
                title = "Default assistant (optional)",
                detail = "Lets Android summon LETSDIVE as assistant. Optional; everything works without it.",
                granted = assistantHeld,
                onEnable = {
                    runCatching {
                        val roles = if (Build.VERSION.SDK_INT >= 29) {
                            context.getSystemService(RoleManager::class.java)
                        } else null
                        if (Build.VERSION.SDK_INT >= 29 && roles != null && roles.isRoleAvailable(RoleManager.ROLE_ASSISTANT) &&
                            !roles.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                        ) {
                            context.startActivity(
                                roles.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT),
                            )
                        } else {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
                        }
                    }
                },
            )
            PermissionCard(
                title = "Battery — don't kill LETSDIVE (optional)",
                detail = "Stops Android killing long tasks. Optional; tasks still run, may pause sooner on some phones.",
                granted = batteryOk,
                onEnable = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:" + context.packageName),
                            ),
                        )
                    }.onFailure {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                            )
                        }
                    }
                },
            )
            PermissionCard(
                title = "Screen capture — later, per session",
                detail = "Android asks each session, only if needed. Only while you share your screen, one frame may go to your chosen vision AI to find a tap. Never on password screens.",
                granted = null,
                onEnable = null,
            )

            Spacer(Modifier.height(DiveSpacing.md))
            StateRow(
                MaterialTheme.colorScheme.primary, "You're always in control",
                detail = "Sending, posting, paying or deleting always waits for your review.",
            )

            Spacer(Modifier.height(DiveSpacing.xl))
            app.letsdive.ui.designsystem.GradientButton(
                text = if (progress.allGranted) "Start using LETSDIVE" else "Continue",
                onClick = onFinish,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
                Text("Skip for now")
            }
            Text(
                "This setup screen appears once. Later changes live in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = DiveSpacing.sm),
            )
        }
    }
}

@Composable
private fun PermissionCard(
    title: String,
    detail: String,
    granted: Boolean?,
    onEnable: (() -> Unit)?,
) {
    app.letsdive.ui.designsystem.GlassCard(
        Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    when (granted) {
                        true -> "✓ Granted"
                        false -> "Not granted"
                        null -> "Per session"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    // Deep green/amber sank into the dark card (~3.3:1).
                    color = when (granted) {
                        true -> diveGreen(LocalIsDark.current)
                        false -> diveAmber(LocalIsDark.current)
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    modifier = Modifier.padding(start = DiveSpacing.sm),
                )
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = DiveSpacing.xs),
            )
            if (onEnable != null && granted != true) {
                GlassButton(
                    text = "Enable in Android",
                    onClick = onEnable,
                    modifier = Modifier.padding(top = DiveSpacing.sm)
                        .semantics { contentDescription = "Enable $title" },
                )
            }
        }
    }
}

private fun notificationsGranted(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED


private fun micGranted(context: android.content.Context): Boolean =
    ContextCompat.checkSelfPermission(
        context, Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED

private fun assistantRoleHeld(context: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT < 29) false else runCatching {
        context.getSystemService(RoleManager::class.java)
            ?.isRoleHeld(RoleManager.ROLE_ASSISTANT) == true
    }.getOrDefault(false)

private fun batteryUnrestricted(context: android.content.Context): Boolean =
    runCatching {
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)
