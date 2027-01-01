package app.letsdive.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.letsdive.core.overlay.CursorPrimitive
import app.letsdive.data.AppSettings
import app.letsdive.overlay.FloatingAssistantService
import app.letsdive.overlay.OverlayPermission
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import app.letsdive.ui.designsystem.diveGrey
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.StatusChip

/**
 * Control pill + cursor settings (Phase 10). Pill is the only overlay
 * surface. Stop control reflects LIVE service state (bug 5): when the
 * pill is off, there is no stale "Stop floating assistant" button.
 */
@Composable
fun FloatingSettings(
    settings: AppSettings,
    onFloatingEnabled: (Boolean) -> Unit,
    onFloatingPaused: (Boolean) -> Unit,
    onIconSizeDp: (Int) -> Unit,
    onIconOpacity: (Float) -> Unit,
    onCursorEnabled: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    var overlayGranted by remember { mutableStateOf(OverlayPermission.canDraw(context)) }
    var showEducation by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    val serviceRunning by FloatingAssistantService.runningFlow.collectAsState()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = OverlayPermission.canDraw(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    // Start when enabled+granted. Never stop from here: pill Stop hides
    // the pill but keeps the bring-back notification; the explicit
    // "Stop pill & agent" button below is the full stop.
    LaunchedEffect(settings.floatingEnabled, overlayGranted) {
        if (settings.floatingEnabled && overlayGranted) {
            FloatingAssistantService.start(context)
        }
    }

    GlassSectionTitle("Control pill")
    GlassCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Floating control pill",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Ask, pause and stop from any app. Drag it anywhere.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusChip(
                when {
                    serviceRunning && settings.floatingPaused -> "Paused"
                    serviceRunning -> "On"
                    settings.floatingEnabled && !overlayGranted -> "Blocked"
                    else -> "Off"
                },
                when {
                    serviceRunning && !settings.floatingPaused ->
                        diveGreen(LocalIsDark.current)
                    serviceRunning -> diveAmber(LocalIsDark.current)
                    else -> diveGrey(LocalIsDark.current)
                },
            )
        }
        Spacer(Modifier.height(8.dp))
        SwitchRow(
            title = "Show control pill",
            detail = if (overlayGranted) {
                "Display-over-apps allowed."
            } else {
                "Needs Android's display-over-apps permission."
            },
            checked = settings.floatingEnabled,
            onCheckedChange = { enabled ->
                onFloatingEnabled(enabled)
                if (enabled) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    if (!OverlayPermission.canDraw(context)) showEducation = true
                }
            },
        )
        if (settings.floatingEnabled && !overlayGranted) {
            GlassButton("Allow in Android Settings", onClick = { showEducation = true })
            Spacer(Modifier.height(8.dp))
        }
        SwitchRow(
            title = "Pause everything",
            detail = "Pill stays, agent and cursor pause.",
            checked = settings.floatingPaused,
            onCheckedChange = onFloatingPaused,
        )
        if (serviceRunning) {
            Spacer(Modifier.height(8.dp))
            GradientButton(
                text = "Stop pill & agent",
                onClick = {
                    onFloatingEnabled(false)
                    FloatingAssistantService.stop(context)
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    GlassSectionTitle("Cursor")
    GlassCard(Modifier.fillMaxWidth()) {
        SwitchRow(
            title = "Show action cursor",
            detail = "Pointer + talking bubble while I work.",
            checked = settings.cursorEnabled,
            onCheckedChange = onCursorEnabled,
        )
        Spacer(Modifier.height(6.dp))
        GlassButton(
            text = if (showAdvanced) "Hide advanced" else "Advanced",
            onClick = { showAdvanced = !showAdvanced },
        )
        if (showAdvanced) {
        val demoReady = settings.floatingEnabled && overlayGranted &&
            settings.cursorEnabled
        Spacer(Modifier.height(6.dp))
        CursorPrimitive.entries.chunked(2).forEach { row ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { primitive ->
                    GlassButton(
                        text = primitive.label,
                        enabled = demoReady,
                        onClick = {
                            FloatingAssistantService.demoCursor(context, primitive)
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        GradientButton(
            text = "Play demo sequence",
            enabled = demoReady,
            onClick = { FloatingAssistantService.demoSequence(context) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (!demoReady) {
            Text(
                "Turn the pill on to try the demos.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        }
    }

    if (showEducation) {
        AlertDialog(
            onDismissRequest = { showEducation = false },
            title = { Text("Display over other apps") },
            text = {
                Text(
                    "Android needs your OK to show the control pill and cursor " +
                        "over other apps. It doesn't let LETSDIVE read or tap " +
                        "other apps — that's a separate permission. You can " +
                        "revoke it any time in Android Settings.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showEducation = false
                    context.startActivity(OverlayPermission.settingsIntent(context))
                }) { Text("Open Android Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showEducation = false }) { Text("Not now") }
            },
        )
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 8.dp)
            .semantics {
                contentDescription = "$title, ${if (checked) "on" else "off"}"
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
        )
    }
}

private val CursorPrimitive.label: String
    get() = when (this) {
        CursorPrimitive.TAP_PULSE -> "Tap"
        CursorPrimitive.SWIPE_TRAIL -> "Swipe"
        CursorPrimitive.LONG_PRESS_RING -> "Hold"
        CursorPrimitive.TARGET_HIGHLIGHT -> "Highlight"
        CursorPrimitive.ANNOTATION -> "Annotate"
        CursorPrimitive.FREEHAND_DRAW -> "Draw"
    }
