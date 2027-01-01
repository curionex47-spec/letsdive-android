package app.letsdive.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.letsdive.core.control.ControlMode
import app.letsdive.core.helper.HelperStatus
import app.letsdive.data.AppSettings
import app.letsdive.data.SettingsRepository
import app.letsdive.helper.ShizukuHelper
import app.letsdive.overlay.ControlModeController
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.StatusChip
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import app.letsdive.ui.designsystem.diveGrey
import kotlinx.coroutines.launch

/**
 * v1.7.0 Settings: control mode (No cursor default / Cursor) and the
 * optional Shizuku helper setup card. Simple words throughout; the
 * helper is off until the owner turns it on here AND grants LETSDIVE
 * inside Shizuku. Nothing here starts Shizuku or grants anything.
 */
@Composable
fun ControlModeSettings(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { SettingsRepository(context) }
    val selected = ControlMode.fromStored(settings.controlMode)
    GlassSectionTitle("How I tap")
    GlassCard(Modifier.fillMaxWidth()) {
        ModeRow(
            title = "No cursor (seamless)",
            detail = "Taps just happen. A small bubble says what I am " +
                "doing. If a step fails, the cursor appears for that " +
                "one retry, then goes away.",
            selected = selected == ControlMode.NO_CURSOR,
        ) {
            scope.launch {
                repository.setControlMode(ControlMode.NO_CURSOR.stored)
            }
            ControlModeController.syncPreferred(ControlMode.NO_CURSOR)
        }
        ModeRow(
            title = "Cursor",
            detail = "You see a cursor travel to each button before " +
                "I tap it, with the bubble below it.",
            selected = selected == ControlMode.CURSOR,
        ) {
            scope.launch {
                repository.setControlMode(ControlMode.CURSOR.stored)
            }
            ControlModeController.syncPreferred(ControlMode.CURSOR)
        }
        Text(
            "The pill always shows which mode is on. Your choice is " +
                "remembered.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ModeRow(
    title: String,
    detail: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clickable(role = Role.RadioButton) { onSelect() }
            .padding(vertical = 8.dp)
            .semantics { contentDescription = title },
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ShizukuHelperSettings(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { SettingsRepository(context) }
    val dark = LocalIsDark.current
    var refresh by remember { mutableStateOf(0) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var showSteps by remember { mutableStateOf(false) }

    // Status is live: re-check whenever the owner returns here
    // (e.g. after starting Shizuku or granting in its dialog).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val status = remember(refresh, settings.shizukuHelperEnabled) {
        ShizukuHelper.status(context, settings.shizukuHelperEnabled)
    }

    GlassSectionTitle("Tap helper (optional)")
    GlassCard(Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Shizuku helper",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            StatusChip(
                text = when (status) {
                    HelperStatus.OFF -> "Off"
                    HelperStatus.READY -> "Ready"
                    HelperStatus.NOT_INSTALLED -> "Not installed"
                    HelperStatus.SERVER_STOPPED -> "Not running"
                    HelperStatus.NOT_GRANTED -> "Needs your OK"
                    HelperStatus.DEAD -> "Stopped"
                },
                dotColor = when (status) {
                    HelperStatus.READY -> diveGreen(dark)
                    HelperStatus.OFF -> diveGrey(dark)
                    else -> diveAmber(dark)
                },
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Some buttons ignore normal taps. This helper can tap " +
                "them another way. It is off unless you turn it on. " +
                "LETSDIVE works fully without it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            status.plainWords,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SwitchRow(
            title = "Use the helper when a tap does not land",
            detail = "Only fixed taps, swipes and keys. Never on " +
                "password, code or security screens. It cannot run " +
                "commands or change settings.",
            checked = settings.shizukuHelperEnabled,
            onCheckedChange = { enabled ->
                scope.launch {
                    repository.setShizukuHelperEnabled(enabled)
                }
                ShizukuHelper.configure(enabled)
                testResult = null
                refresh++
            },
        )
        SwitchRow(
            title = "Background screen",
            detail = "When Autopilot starts and the helper is ready, " +
                "LETSDIVE tries to work on a second screen in the " +
                "background, so your main screen stays yours. If " +
                "this phone does not allow it, LETSDIVE works on " +
                "your main screen as before. Not yet proved on " +
                "every phone.",
            checked = settings.backgroundScreenEnabled,
            onCheckedChange = { enabled ->
                scope.launch {
                    repository.setBackgroundScreenEnabled(enabled)
                }
            },
        )
        Text(
            "How LETSDIVE sees, all synced: screen labels + live " +
                "vision + background screen + helper. One way " +
                "stops, another continues the same task.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (settings.shizukuHelperEnabled) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassButton(
                    text = if (showSteps) "Hide steps" else "Setup steps",
                    onClick = { showSteps = !showSteps },
                )
                if (status == HelperStatus.NOT_INSTALLED) {
                    GlassButton("Get Shizuku", onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                    Uri.parse(
                                        "https://shizuku.rikka.app/download/",
                                    ),
                                ),
                            )
                        }
                    })
                } else {
                    GlassButton("Open Shizuku", onClick = {
                        runCatching {
                            val intent = context.packageManager
                                .getLaunchIntentForPackage(
                                    ShizukuHelper.SHIZUKU_PACKAGE,
                                )
                            if (intent != null) {
                                context.startActivity(intent)
                            }
                        }
                        refresh++
                    })
                }
            }
            if (status == HelperStatus.NOT_GRANTED) {
                Spacer(Modifier.height(8.dp))
                GlassButton("Allow LETSDIVE in Shizuku", onClick = {
                    ShizukuHelper.addPermissionListener { refresh++ }
                    ShizukuHelper.requestPermission()
                })
            }
            if (status == HelperStatus.READY) {
                Spacer(Modifier.height(8.dp))
                GlassButton("Test helper", onClick = {
                    scope.launch {
                        val ping = ShizukuHelper.testPing(context)
                        testResult = if (ping != null) {
                            "Helper answered. It is ready."
                        } else {
                            "Helper did not answer. Open Shizuku, " +
                                "tap Start, then test again."
                        }
                        refresh++
                    }
                })
            }
            testResult?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (showSteps) {
                Spacer(Modifier.height(10.dp))
                Text(
                    SETUP_STEPS,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

private const val SETUP_STEPS =
    "One-time setup (no computer needed):\n" +
        "1. Install Shizuku and open it. Allow its notifications.\n" +
        "2. Turn on Developer options: Settings, About phone, tap " +
        "Build number 7 times.\n" +
        "3. In Developer options, turn on USB debugging. Tap the " +
        "words \"Wireless debugging\" (not just its switch), turn " +
        "it on. Stay on your home Wi-Fi.\n" +
        "4. In Shizuku, tap \"Start via Wireless debugging\", then " +
        "\"Pairing\".\n" +
        "5. Back in Wireless debugging, tap \"Pair device with " +
        "pairing code\". Do not leave that code screen.\n" +
        "6. Pull down the notification shade over the code, tap " +
        "\"Enter pairing code\" in Shizuku's notification, type " +
        "the 6 digits, send.\n" +
        "7. Open Shizuku and tap Start. Wait for \"Shizuku is " +
        "running\".\n" +
        "8. Come back here and tap \"Allow LETSDIVE in Shizuku\".\n\n" +
        "After every restart: turn Wireless debugging on, open " +
        "Shizuku, tap Start. Pairing stays saved.\n\n" +
        "Stay safe: only pair on Wi-Fi you trust. You can turn " +
        "Wireless debugging off after Shizuku starts. To stop " +
        "everything, stop Shizuku in its app and turn this helper " +
        "off here. You can also remove LETSDIVE inside Shizuku."
