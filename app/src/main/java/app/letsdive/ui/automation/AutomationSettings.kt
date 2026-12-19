package app.letsdive.ui.automation

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import app.letsdive.ui.designsystem.DiveColors
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.SectionTitle
import app.letsdive.ui.designsystem.StateRow
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full Autopilot readiness + Accessibility automation settings
 * (Prompt Phase 3, spec §4.2-§4.3). Every state shown is checked live
 * against Android (on resume and every 2 s while visible); nothing is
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
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000)
            refresh()
        }
    }

    val connected by AccessibilityBridge.connected.collectAsState()
    val latest by AccessibilityBridge.latestSnapshot.collectAsState()
    val latestExternal by AccessibilityBridge.latestExternalSnapshot.collectAsState()

    SectionTitle("Full Autopilot readiness")
    Text(
        "Full Autopilot is a guided configuration, not a magic switch: each " +
            "capability below is granted by you in Android, checked live, and " +
            "revocable there at any time. Authentication, MFA, CAPTCHAs and " +
            "high-risk actions will always stop for you. Last verified " +
            formatTime(lastVerifiedAt) + ".",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    StateRow(
        dotColor = if (accessibilityEnabled && connected) DiveColors.Green else DiveColors.Amber,
        label = when {
            accessibilityEnabled && connected -> "Accessibility automation — on"
            accessibilityEnabled -> "Accessibility enabled in Android — connecting…"
            else -> "Accessibility automation — off"
        },
        detail = "Reads supported app screens semantically and performs " +
            "policy-approved taps, swipes, scrolls and text entry. Password " +
            "fields are never read or acted on. Cross-app control is not yet " +
            "device-proven; validate with the self-test below first.",
    )
    StateRow(
        dotColor = if (overlayGranted) DiveColors.Green else DiveColors.Amber,
        label = if (overlayGranted) "Display over other apps — granted"
        else "Display over other apps — not granted",
        detail = "Floating icon and cursor layer. Managed in Floating assistant above.",
    )
    StateRow(
        dotColor = if (notificationsGranted) DiveColors.Green else DiveColors.Amber,
        label = if (notificationsGranted) "Notifications — allowed"
        else "Notifications — not allowed",
        detail = "Ongoing pause/stop notification while the floating icon runs.",
    )
    StateRow(
        dotColor = if (settings.zeroSpendEnabled) DiveColors.Green else DiveColors.Amber,
        label = if (settings.zeroSpendEnabled) "Zero-Spend Firewall — on"
        else "Zero-Spend Firewall — off",
        detail = "Paid/unknown-price AI routes blocked. No provider is connected yet (Phase 5).",
    )
    StateRow(
        dotColor = DiveColors.Green,
        label = if (settings.silentMode) "Silent mode — on (default)" else "Silent mode — off",
        detail = "No speech output. Voice remains optional and unimplemented.",
    )

    if (!accessibilityEnabled) {
        Button(
            onClick = { showEducation = true },
            modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
        ) { Text("Review disclosure and open Android Settings") }
    } else {
        OutlinedButton(
            onClick = { showEducation = true },
            modifier = Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
        ) { Text("Review disclosure / turn off in Android Settings") }
    }

    SectionTitle("Automation checks")
    Button(
        onClick = onOpenSelfTest,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Open automation self-test") }
    Text(
        "Controlled workflow inside LETSDIVE's own screen: automation taps a " +
            "button and types into a field, then verifies the change on a " +
            "re-observed screen. No third-party app is touched.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = DiveSpacing.sm),
    )
    Row(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = {
                AccessibilityBridge.snapshotNow()
                showInspect = !showInspect
            },
            modifier = Modifier.weight(1f).padding(end = DiveSpacing.sm),
        ) { Text(if (showInspect) "Hide screen inspect" else "Inspect current screen") }
        OutlinedButton(
            onClick = { showJournal = !showJournal },
            modifier = Modifier.weight(1f),
        ) { Text(if (showJournal) "Hide action journal" else "Action journal") }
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
            title = { Text("Accessibility automation disclosure") },
            text = {
                Text(
                    "Android will show LETSDIVE in Accessibility settings. " +
                        "Only you can turn it on or off there.\n\n" +
                        "What it enables: reading the labels, text, controls " +
                        "and layout of the app in front of you, and performing " +
                        "taps, long-presses, swipes, scrolling and text entry " +
                        "that LETSDIVE's risk policy allows.\n\n" +
                        "What it never does: read or store password contents, " +
                        "tap or type into password fields, bypass biometrics, " +
                        "MFA or CAPTCHAs, or send screen content anywhere — " +
                        "this build has no internet permission.\n\n" +
                        "Every action is journalled on this phone with its " +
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
        Text("Screen inspect (read-only)", style = MaterialTheme.typography.titleSmall)
        if (!connected) {
            Text(
                "Accessibility service is not connected, so there is nothing to " +
                    "inspect. Enable it above; LETSDIVE will not pretend to see a screen it cannot read.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Text(
            "Foreground: ${latestPackage ?: "unknown"} · $latestNodes semantic nodes · " +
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
                "No labelled interactive nodes in the latest snapshot. This screen " +
                    "may be protected or custom-rendered; it is reported honestly, not guessed.",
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
        Text("Action journal (on-device, redacted)", style = MaterialTheme.typography.titleSmall)
        val list = entries
        when {
            list == null -> Text("Loading…", style = MaterialTheme.typography.bodySmall)
            list.isEmpty() -> Text(
                "No automation actions yet. Run the self-test; every attempt — " +
                    "including refusals — is recorded here and survives restart.",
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
