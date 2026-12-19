package app.letsdive.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.letsdive.core.overlay.CursorPrimitive
import app.letsdive.core.overlay.OverlayGeometry
import app.letsdive.data.AppSettings
import app.letsdive.overlay.FloatingAssistantService
import app.letsdive.overlay.OverlayPermission
import app.letsdive.ui.designsystem.DiveColors
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.SectionTitle
import app.letsdive.ui.designsystem.StateRow
import kotlin.math.roundToInt

/**
 * Floating assistant + cursor settings (Prompt Phase 2, §2.9E/F, §4.2-4.3).
 * Permission education comes before the Android settings handoff; the
 * grant state is re-checked live on every resume, never cached. Denial
 * or revocation leaves the rest of LETSDIVE fully usable.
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
    ) { /* Denial is fine: the icon still works; Android may hide the
           ongoing notification, which the copy below states honestly. */ }

    fun requestNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Start/stop the service to match the owner's choice + live grant.
    LaunchedEffect(settings.floatingEnabled, overlayGranted) {
        if (settings.floatingEnabled && overlayGranted) {
            FloatingAssistantService.start(context)
        } else if (!settings.floatingEnabled) {
            FloatingAssistantService.stop(context)
        }
    }

    SectionTitle("Floating assistant")
    StateRow(
        dotColor = when {
            settings.floatingEnabled && overlayGranted && !settings.floatingPaused -> DiveColors.Green
            settings.floatingEnabled && !overlayGranted -> DiveColors.Amber
            else -> DiveColors.Amber
        },
        label = when {
            settings.floatingEnabled && overlayGranted && settings.floatingPaused ->
                "Floating icon on — paused"
            settings.floatingEnabled && overlayGranted -> "Floating icon on"
            settings.floatingEnabled && !overlayGranted ->
                "Floating icon waiting for Android permission"
            else -> "Floating icon off"
        },
        detail = "A tiny LETSDIVE icon over other apps. Tap it for a compact " +
            "control surface; drag it to move; it docks to the nearest edge. " +
            "The icon itself cannot read or tap other apps; automation is " +
            "the separate Accessibility service below, with its own consent.",
    )
    SwitchRow(
        title = "Show floating icon",
        detail = if (overlayGranted) {
            "Android display-over-apps access is granted. Turning this off " +
                "removes the icon immediately; your tasks are unaffected."
        } else {
            "Needs Android's \"Display over other apps\" access, which only " +
                "you can grant in Android Settings. LETSDIVE works fully without it."
        },
        checked = settings.floatingEnabled,
        onCheckedChange = { enabled ->
            onFloatingEnabled(enabled)
            if (enabled) {
                requestNotificationsIfNeeded()
                if (!OverlayPermission.canDraw(context)) showEducation = true
            }
        },
    )
    if (settings.floatingEnabled && !overlayGranted) {
        OutlinedButton(onClick = { showEducation = true }) {
            Text("Review permission and open Android Settings")
        }
    }
    SwitchRow(
        title = "Global pause",
        detail = "Keeps the icon visible but paused, and hides the cursor. " +
            "Also available from the icon and its notification.",
        checked = settings.floatingPaused,
        onCheckedChange = onFloatingPaused,
    )

    // Local slider state; persist only when the drag finishes (lag fix:
    // no DataStore write + full recomposition per slider tick).
    var iconSize by remember(settings.iconSizeDp) {
        mutableStateOf(OverlayGeometry.clampIconDp(settings.iconSizeDp).toFloat())
    }
    var iconOpacity by remember(settings.iconOpacity) {
        mutableStateOf(OverlayGeometry.clampOpacity(settings.iconOpacity))
    }
    Text(
        "Icon size: ${iconSize.roundToInt()} dp",
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(top = DiveSpacing.sm),
    )
    Slider(
        value = iconSize,
        onValueChange = { iconSize = it },
        onValueChangeFinished = { onIconSizeDp(iconSize.roundToInt()) },
        valueRange = OverlayGeometry.MIN_ICON_DP.toFloat()..OverlayGeometry.MAX_ICON_DP.toFloat(),
        steps = 5,
        modifier = Modifier.semantics { contentDescription = "Floating icon size" },
    )
    Text(
        "Icon opacity: ${(iconOpacity * 100).roundToInt()}%",
        style = MaterialTheme.typography.bodyLarge,
    )
    Slider(
        value = iconOpacity,
        onValueChange = { iconOpacity = it },
        onValueChangeFinished = { onIconOpacity(iconOpacity) },
        valueRange = OverlayGeometry.MIN_OPACITY..OverlayGeometry.MAX_OPACITY,
        modifier = Modifier.semantics { contentDescription = "Floating icon opacity" },
    )

    SectionTitle("Cursor")
    SwitchRow(
        title = "Show action cursor",
        detail = "A separate pointer layer shown only while an action is " +
            "being visualised, then it fades away. In this phase it is " +
            "driven only by the labelled demo below in this phase.",
        checked = settings.cursorEnabled,
        onCheckedChange = onCursorEnabled,
    )
    Text(
        "Test cursor (demo only — touches nothing in other apps)",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = DiveSpacing.sm),
    )
    val demoReady = settings.floatingEnabled && overlayGranted && settings.cursorEnabled &&
        !settings.floatingPaused
    CursorPrimitive.entries.chunked(2).forEach { pair ->
        Row(Modifier.fillMaxWidth()) {
            pair.forEach { primitive ->
                OutlinedButton(
                    onClick = { FloatingAssistantService.demoCursor(context, primitive) },
                    enabled = demoReady,
                    modifier = Modifier.weight(1f).padding(end = DiveSpacing.sm),
                ) { Text(primitive.label) }
            }
            if (pair.size == 1) Column(Modifier.weight(1f)) {}
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Button(
            onClick = { FloatingAssistantService.demoSequence(context) },
            enabled = demoReady,
            modifier = Modifier.weight(1f).padding(end = DiveSpacing.sm),
        ) { Text("Demo sequence") }
        OutlinedButton(
            onClick = { FloatingAssistantService.togglePill(context) },
            enabled = settings.floatingEnabled && overlayGranted,
            modifier = Modifier.weight(1f),
        ) { Text("Control pill") }
    }
    if (!demoReady) {
        Text(
            "Enable the floating icon, grant the Android permission, unpause " +
                "and keep the cursor on to run the demo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    SectionTitle("Global stop")
    Button(
        onClick = {
            onFloatingEnabled(false)
            FloatingAssistantService.stop(context)
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Stop floating assistant") }
    Text(
        "Stops the icon and cursor immediately. You can also stop from the " +
            "ongoing notification, or revoke \"Display over other apps\" in " +
            "Android Settings at any time — LETSDIVE detects that and stops.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = DiveSpacing.sm),
    )

    if (showEducation) {
        AlertDialog(
            onDismissRequest = { showEducation = false },
            title = { Text("Display over other apps") },
            text = {
                Text(
                    "To show the tiny floating icon, Android requires you to " +
                        "allow LETSDIVE to display over other apps.\n\n" +
                        "What it enables: the icon, its compact control " +
                        "surface, and the cursor layer.\n" +
                        "What it does not enable: reading other apps' " +
                        "screens, tapping for you, or capturing the screen. " +
                        "Those need separate Android consent in later phases.\n\n" +
                        "Android Settings will open next. If you decline, " +
                        "LETSDIVE keeps working normally without the icon. " +
                        "You can revoke this access there at any time.",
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
private fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = DiveSpacing.md)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics {
                contentDescription = "$title, ${if (checked) "on" else "off"}"
            },
        )
    }
}

private val CursorPrimitive.label: String
    get() = when (this) {
        CursorPrimitive.TAP_PULSE -> "Tap pulse"
        CursorPrimitive.SWIPE_TRAIL -> "Swipe trail"
        CursorPrimitive.LONG_PRESS_RING -> "Long-press ring"
        CursorPrimitive.TARGET_HIGHLIGHT -> "Target highlight"
        CursorPrimitive.ANNOTATION -> "Annotation"
        CursorPrimitive.FREEHAND_DRAW -> "Freehand draw"
    }
