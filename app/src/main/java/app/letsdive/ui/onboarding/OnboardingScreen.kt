package app.letsdive.ui.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import app.letsdive.ui.designsystem.DiveColors
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.StateRow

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

    fun refresh() {
        overlayGranted = OverlayPermission.canDraw(context)
        accessibilityGranted = AccessibilityBridge.isEnabledInSettings(context)
        notificationsGranted = notificationsGranted(context)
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

    val progress = OnboardingProgress(
        buildSet {
            if (overlayGranted) add(OnboardingPermission.OVERLAY)
            if (accessibilityGranted) add(OnboardingPermission.ACCESSIBILITY)
            if (notificationsGranted) add(OnboardingPermission.NOTIFICATIONS)
        },
    )

    Surface(
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = modifier.fillMaxSize(),
    ) {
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
                        "Silent by default · Zero-Spend on · Local first",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(DiveSpacing.xl))
            Text(
                "You give the assignment once.\nLETSDIVE owns the process.",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(DiveSpacing.sm))
            Text(
                "Grant what you're comfortable with — each card opens the real " +
                    "Android screen, and you can change your mind there any time. " +
                    "Skipping is fine; everything stays available in Settings.",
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
                detail = "The tiny floating icon, cursor and control pill over " +
                    "other apps. It cannot read or tap other apps by itself.",
                granted = overlayGranted,
                onEnable = { context.startActivity(OverlayPermission.settingsIntent(context)) },
            )
            PermissionCard(
                title = "Accessibility automation",
                detail = "Lets LETSDIVE read supported app screens and perform " +
                    "policy-approved taps, swipes and typing for your tasks. " +
                    "Password fields are never read or acted on.",
                granted = accessibilityGranted,
                onEnable = { context.startActivity(AccessibilityBridge.settingsIntent()) },
            )
            PermissionCard(
                title = "Notifications",
                detail = "The ongoing pause/stop notification while the floating " +
                    "assistant runs. No marketing, ever.",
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
                title = "Screen capture — later, per session",
                detail = "Not a toggle: Android asks for consent each session, " +
                    "only if semantic reading isn't enough. Frames stay on this phone.",
                granted = null,
                onEnable = null,
            )

            Spacer(Modifier.height(DiveSpacing.md))
            StateRow(
                DiveColors.Teal, "Honest limits",
                detail = "LETSDIVE cannot bypass Android permission prompts, " +
                    "biometrics, MFA or CAPTCHAs, and never asks for passwords " +
                    "or OTPs. Sending, posting, paying or deleting always stops " +
                    "for your review first.",
            )

            Spacer(Modifier.height(DiveSpacing.xl))
            Button(onClick = onFinish, modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (progress.allGranted) "Start using LETSDIVE"
                    else "Continue — I'll finish setup in Settings",
                )
            }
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
    Surface(
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large,
        tonalElevation = 1.dp,
        modifier = Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs),
    ) {
        Column(Modifier.padding(DiveSpacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    when (granted) {
                        true -> "Granted"
                        false -> "Not granted"
                        null -> "Per session"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = when (granted) {
                        true -> DiveColors.Green
                        false -> DiveColors.Amber
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = DiveSpacing.xs),
            )
            if (onEnable != null && granted != true) {
                OutlinedButton(
                    onClick = onEnable,
                    modifier = Modifier.padding(top = DiveSpacing.sm)
                        .semantics { contentDescription = "Enable $title" },
                ) { Text("Enable in Android") }
            }
        }
    }
}

private fun notificationsGranted(context: android.content.Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
