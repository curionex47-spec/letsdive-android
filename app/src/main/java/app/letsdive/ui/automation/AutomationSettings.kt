package app.letsdive.ui.automation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.letsdive.accessibility.AccessibilityBridge
import app.letsdive.core.automation.ScreenCapability
import app.letsdive.data.ActionJournalRepository
import app.letsdive.data.AppSettings
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.overlay.OverlayPermission
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassSectionTitle as SectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.StateRow
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full Autopilot readiness + Accessibility automation settings
 * (Prompt Phase 3, spec §4.2-§4.3). Every state shown is checked live
 * against Android on resume; nothing is
 * cached or faked. Education precedes the Android Settings handoff, and
 * denial/revocation leaves the rest of LETSDIVE fully usable.
 */
@Composable
fun AutomationSettings(
    settings: AppSettings,
    onOpenSelfTest: () -> Unit,
) {
    val context = LocalContext.current
    var accessibilityEnabled by remember {
        mutableStateOf(AccessibilityBridge.isEnabledInSettings(context))
    }
    var overlayGranted by remember { mutableStateOf(OverlayPermission.canDraw(context)) }
    var notificationsGranted by remember { mutableStateOf(notificationsGranted(context)) }
    var lastVerifiedAt by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showEducation by remember { mutableStateOf(false) }
    var showInspect by remember { mutableStateOf(false) }
    var showJournal by remember { mutableStateOf(false) }

    fun refresh() {
        accessibilityEnabled = AccessibilityBridge.isEnabledInSettings(context)
        overlayGranted = OverlayPermission.canDraw(context)
        notificationsGranted = notificationsGranted(context)
        lastVerifiedAt = System.currentTimeMillis()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // No polling: state refreshes on resume (returning from Android
    // Settings) only. A 2 s poll caused visible Settings lag on device.

    val connected by AccessibilityBridge.connected.collectAsState()
    val latest by AccessibilityBridge.latestSnapshot.collectAsState()
    val latestExternal by AccessibilityBridge.latestExternalSnapshot.collectAsState()

    SectionTitle("Can I control other apps?")
    Text(
        "Each permission below is given by you in Android and can be " +
            "taken back there any time. Passwords, codes and risky " +
            "actions always stop for you. Checked " +
            formatTime(lastVerifiedAt) + ".",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    StateRow(
        dotColor = if (accessibilityEnabled && connected) {
            diveGreen(LocalIsDark.current)
        } else {
            diveAmber(LocalIsDark.current)
        },
        label = when {
            accessibilityEnabled && connected -> "Controlling other apps — on"
            accessibilityEnabled -> "Allowed in Android — connecting…"
            else -> "Controlling other apps — off"
        },
        detail = "Reads screen labels and taps, scrolls and types for you. " +
            "Password fields are never read or touched. Try the check below first.",
    )
    StateRow(
        dotColor = if (overlayGranted) diveGreen(LocalIsDark.current)
        else diveAmber(LocalIsDark.current),
        label = if (overlayGranted) "Showing over other apps — allowed"
        else "Showing over other apps — not allowed",
        detail = "Control pill and cursor over other apps.",
    )
    StateRow(
        dotColor = if (notificationsGranted) diveGreen(LocalIsDark.current)
        else diveAmber(LocalIsDark.current),
        label = if (notificationsGranted) "Notifications — allowed"
        else "Notifications — not allowed",
        detail = "Pause/stop notification while the pill runs.",
    )

    if (!accessibilityEnabled) {
        GradientButton(
            "Enable in Android Settings",
            onClick = { showEducation = true },
            modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
        )
    } else {
        GlassButton(
            "Manage in Android Settings",
            onClick = { showEducation = true },
            modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
        )
    }

    SectionTitle("Checks")
    GradientButton(
        "Check it works",
        onClick = onOpenSelfTest,
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        "A safe practice run on this app's own screen: I tap a button, " +
            "type in a box, and check it worked. No other app is touched.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = DiveSpacing.sm),
    )
    Row(Modifier.fillMaxWidth()) {
        GlassButton(
            if (showInspect) "Hide check" else "See screen",
            onClick = {
                AccessibilityBridge.snapshotNow()
                showInspect = !showInspect
            },
            modifier = Modifier.weight(1f).padding(end = DiveSpacing.sm),
        )
        GlassButton(
            if (showJournal) "Hide journal" else "What I did",
            onClick = { showJournal = !showJournal },
            modifier = Modifier.weight(1f),
        )
    }

    if (showInspect) {
        InspectPanel(
            connected = connected,
            latestPackage = latest?.packageName,
            latestNodes = latest?.nodes?.size ?: 0,
            latestCapability = latest?.capability,
            latestAt = latest?.capturedAtMillis ?: 0L,
            latestLabels = latest?.nodes.orEmpty()
                .filter { it.visible && (it.clickable || it.editable || !it.text.isNullOrBlank()) }
                .take(25)
                .map { node ->
                    buildString {
                        append("• ")
                        append(node.label)
                        if (node.clickable) append(" [tap]")
                        if (node.editable) append(" [text field]")
                        if (!node.enabled) append(" [disabled]")
                    }
                },
            externalPackage = latestExternal?.packageName,
            externalAt = latestExternal?.capturedAtMillis ?: 0L,
            keyboardVisible = latest?.keyboardVisible == true,
            truncated = latest?.truncated == true,
        )
    }
    if (showJournal) JournalPanel()

    if (showEducation) {
        AlertDialog(
            onDismissRequest = { showEducation = false },
            title = { Text("Controlling other apps") },
            text = {
                Text(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    text = "Android will show LETSDIVE in Accessibility settings. " +
                        "Only you can turn it on or off there.\n\n" +
                        "What it enables: reading the labels, text, controls " +
                        "and layout of the app in front of you, and performing " +
                        "taps, long-presses, swipes, scrolling and text entry " +
                        "that LETSDIVE's risk policy allows.\n\n" +
                        "What it never does: read or store password contents, " +
                        "tap or type into password fields, or bypass biometrics, " +
                        "MFA or CAPTCHAs. Screen labels are sent to the AI " +
                        "provider you chose, using your own API key, so it " +
                        "can decide the next step.\n\n" +
                        "Everything I do is saved on this phone with its " +
                        "risk level and verification result. Medium-risk " +
                        "actions ask first; high-risk actions are manual-only " +
                        "by default. If you decline or later revoke access, " +
                        "LETSDIVE keeps working without automation.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showEducation = false
                    context.startActivity(AccessibilityBridge.settingsIntent())
                }) { Text("Open Android Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showEducation = false }) { Text("Not now") }
            },
        )
    }
}

@Composable
private fun InspectPanel(
    connected: Boolean,
    latestPackage: String?,
    latestNodes: Int,
    latestCapability: ScreenCapability?,
    latestAt: Long,
    latestLabels: List<String>,
    externalPackage: String?,
    externalAt: Long,
    keyboardVisible: Boolean,
    truncated: Boolean,
) {
    Column(Modifier.fillMaxWidth().padding(top = DiveSpacing.md)) {
        Text("Current screen (just looking)", style = MaterialTheme.typography.titleSmall)
        if (!connected) {
            Text(
                "I am not connected yet, so there is nothing to see. Turn it on above.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Text(
            "App in front: ${latestPackage ?: "unknown"} · $latestNodes things on screen · " +
                "capability ${latestCapability?.name ?: "UNKNOWN"}" +
                (if (keyboardVisible) " · keyboard visible" else "") +
                (if (truncated) " · tree truncated at cap" else "") +
                "\nCaptured " + formatTime(latestAt) +
                (externalPackage?.let {
                    "\nLast other app seen: $it at " + formatTime(externalAt)
                } ?: ""),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(DiveSpacing.sm))
        if (latestLabels.isEmpty()) {
            Text(
                "Nothing labelled to tap on this screen. It may be protected; I will say so, not guess.",
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            latestLabels.forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { contentDescription = line },
                )
            }
        }
        Text(
            "Password contents are redacted before display and never stored.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = DiveSpacing.sm),
        )
    }
}

@Composable
private fun JournalPanel() {
    val context = LocalContext.current
    val repository = remember {
        ActionJournalRepository(LetsdiveDatabase.get(context).actionJournalDao())
    }
    val entries by repository.observeRecent(30).collectAsState(initial = null)
    Column(Modifier.fillMaxWidth().padding(top = DiveSpacing.md)) {
        Text("What I did (on this phone)", style = MaterialTheme.typography.titleSmall)
        val list = entries
        when {
            list == null -> Text("Loading…", style = MaterialTheme.typography.bodySmall)
            list.isEmpty() -> Text(
                "Nothing yet. Run the check above; everything I try — " +
                    "including refusals — is saved here and survives restart.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> list.forEach { entry ->
                Text(
                    "${formatTime(entry.createdAtMillis)} · ${entry.verb} · ${entry.risk} · " +
                        "${entry.outcome}\n${entry.selectorSummary} → ${entry.verification}" +
                        (entry.targetPackage?.let { "\n$it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(vertical = DiveSpacing.xs),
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

internal fun formatTime(millis: Long): String =
    if (millis <= 0L) "never"
    else SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(millis))
