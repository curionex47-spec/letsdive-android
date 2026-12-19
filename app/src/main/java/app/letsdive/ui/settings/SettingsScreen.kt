package app.letsdive.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import app.letsdive.data.AppSettings
import app.letsdive.data.ThemeChoice
import app.letsdive.ui.automation.AutomationSettings
import app.letsdive.ui.designsystem.DiveColors
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.SectionTitle
import app.letsdive.ui.designsystem.StateRow

/**
 * Settings (spec §2.9M), grouped. Only settings that do something real are switches; future categories state their phase honestly
 * instead of presenting dead controls.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onThemeChoice: (ThemeChoice) -> Unit,
    onZeroSpend: (Boolean) -> Unit,
    onSilentMode: (Boolean) -> Unit,
    onReducedMotion: (Boolean) -> Unit,
    onFloatingEnabled: (Boolean) -> Unit,
    onFloatingPaused: (Boolean) -> Unit,
    onIconSizeDp: (Int) -> Unit,
    onIconOpacity: (Float) -> Unit,
    onCursorEnabled: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSelfTest: () -> Unit = {},
    onOpenObservation: () -> Unit = {},
    onOpenProviders: () -> Unit = {},
) {
    var confirmZeroSpendOff by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var wipeMessage by remember { mutableStateOf<String?>(null) }
    val settingsContext = androidx.compose.ui.platform.LocalContext.current
    val settingsScope = androidx.compose.runtime.rememberCoroutineScope()
    // LazyColumn: only visible sections compose (Settings lag fix).
    LazyColumn(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.lg),
    ) {
      item {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        SectionTitle("Appearance")
        ThemeChoice.entries.forEach { choice ->
            Row(
                modifier = Modifier.fillMaxWidth()
                    .selectable(
                        selected = settings.themeChoice == choice,
                        onClick = { onThemeChoice(choice) },
                        role = Role.RadioButton,
                    )
                    .padding(vertical = DiveSpacing.sm)
                    .semantics { contentDescription = "Theme: ${choice.label}" },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = settings.themeChoice == choice, onClick = null)
                Text(choice.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = DiveSpacing.md))
            }
        }
        SwitchRow(
            title = "Reduced motion",
            detail = "Replaces non-essential animation with instant state changes.",
            checked = settings.reducedMotion,
            onCheckedChange = onReducedMotion,
        )

      }
      item {
        SectionTitle("Zero-Spend")
        SwitchRow(
            title = "Zero-Spend Firewall",
            detail = if (settings.zeroSpendEnabled) {
                "ON — paid and unknown-price AI routes are blocked. Exhausted free quota pauses work; there is no paid fallback."
            } else {
                "OFF — paid routes may be used when providers are added. Unknown-price routes stay blocked."
            },
            checked = settings.zeroSpendEnabled,
            onCheckedChange = { enabled ->
                if (enabled) onZeroSpend(true) else confirmZeroSpendOff = true
            },
        )

        SectionTitle("Voice")
        SwitchRow(
            title = "Silent mode",
            detail = "Default. LETSDIVE works quietly with no speech output. Voice arrives in a later phase and stays optional.",
            checked = settings.silentMode,
            onCheckedChange = onSilentMode,
        )

      }
      item {
        FloatingSettings(
            settings = settings,
            onFloatingEnabled = onFloatingEnabled,
            onFloatingPaused = onFloatingPaused,
            onIconSizeDp = onIconSizeDp,
            onIconOpacity = onIconOpacity,
            onCursorEnabled = onCursorEnabled,
        )

      }
      item {
        AutomationSettings(settings = settings, onOpenSelfTest = onOpenSelfTest)

        SectionTitle("Automation & permissions")
        StateRow(DiveColors.Teal, "Screen observation", detail = "Phase 4: per-session Android consent, frames stay on this device, accessibility-first with vision fallback, real latency diagnostics.")
        androidx.compose.material3.Button(onClick = onOpenObservation, modifier = Modifier.fillMaxWidth()) {
            Text("Open screen observation & diagnostics")
        }
        StateRow(DiveColors.Green, "Permissions in this build", detail = "Display-over-apps and Accessibility automation (only if you grant them in Android Settings), foreground services and notifications for the floating icon and consented capture sessions, and internet for owner-keyed provider calls to pinned official hosts only (Phase 5). Screen content and capture frames are never uploaded. The document picker grants access only to files you choose.")

      }
      item {
        SectionTitle("Providers")
        StateRow(DiveColors.Teal, "Provider Center", detail = "Verified-free routes only under Zero-Spend. Your API key is entered in the app, Keystore-encrypted, and sent only to the provider's official host. Unknown-price routes stay disabled.")
        androidx.compose.material3.Button(onClick = onOpenProviders, modifier = Modifier.fillMaxWidth()) {
            Text("Open Provider Center")
        }

      }
      item {
        AgentSettingsSection(settings)
      }
      item {
        SectionTitle("Privacy & security")
        StateRow(DiveColors.Green, "Local-first storage", detail = "Tasks are stored in an on-device database; settings in on-device preferences. No analytics or tracking SDKs are included.")
        StateRow(DiveColors.Green, "Secrets", detail = "LETSDIVE never asks for passwords, OTPs or payment details, and never sends them to a model.")

        SectionTitle("Reliability")
        BatteryGuidance()

        SectionTitle("Danger zone")
        StateRow(
            DiveColors.Amber, "Delete all LETSDIVE data on this phone",
            detail = "Wipes tasks, memory, journal, checkpoints, projects, skills, " +
                "provider API keys, settings and the LETSDIVE_HOME pointer, and " +
                "releases the folder permission. Files inside your LETSDIVE_HOME " +
                "folder itself are yours and are NOT deleted. Export a backup " +
                "first (Memory tab) if you want to keep anything. This cannot be undone.",
        )
        wipeMessage?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        androidx.compose.material3.OutlinedButton(
            onClick = { confirmWipe = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Delete all data…", color = MaterialTheme.colorScheme.error)
        }

        SectionTitle("About")
        StateRow(DiveColors.Teal, "LETSDIVE 1.0.0-rc1", detail = "Release candidate: agent loop, Project Worker with auto-resume, memory, skills, security hardening. Live provider and full device regression are still owner-verified steps — see README checklist.")

        Spacer(Modifier.height(DiveSpacing.xl))
      }
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Delete all LETSDIVE data?") },
            text = {
                Text(
                    "Tasks, memory, projects, skills, journal, API keys and settings " +
                        "on this phone will be permanently deleted and automation stopped. " +
                        "Your LETSDIVE_HOME folder files stay untouched. " +
                        "First-launch setup will show again next launch.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmWipe = false
                    settingsScope.launch {
                        wipeMessage = runCatching {
                            val r = app.letsdive.data.DataWiper.wipeAll(settingsContext)
                            "Deleted. ${r.keysDeleted} API key(s) removed" +
                                if (r.workspacePermissionReleased) "; workspace permission released." else "."
                        }.getOrElse { "Delete failed: ${it.message}" }
                    }
                }) {
                    Text("Delete everything", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWipe = false }) { Text("Keep my data") }
            },
        )
    }

    if (confirmZeroSpendOff) {
        AlertDialog(
            onDismissRequest = { confirmZeroSpendOff = false },
            title = { Text("Turn Zero-Spend off?") },
            text = {
                Text(
                    "Paid AI routes would become usable once providers are connected, " +
                        "which can create real charges. Unknown-price routes remain blocked " +
                        "either way. You can turn Zero-Spend back on at any time.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmZeroSpendOff = false; onZeroSpend(false) }) {
                    Text("Turn off", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmZeroSpendOff = false }) { Text("Keep Zero-Spend on") }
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
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = "$title, ${if (checked) "on" else "off"}" },
        )
    }
}

private val ThemeChoice.label: String
    get() = when (this) {
        ThemeChoice.SYSTEM -> "Follow system"
        ThemeChoice.LIGHT -> "Light"
        ThemeChoice.DARK -> "Dark"
    }


@Composable
private fun AgentSettingsSection(settings: AppSettings) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val repository = remember { app.letsdive.data.SettingsRepository(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var stepLimit by remember(settings.agentStepLimit) {
        mutableStateOf(settings.agentStepLimit.toFloat())
    }
    SectionTitle("Agent")
    StateRow(
        DiveColors.Teal, "Step limit: ${stepLimit.toInt()}",
        detail = "Maximum model steps per task before the agent pauses and " +
            "reports. Lower saves free quota; higher suits long tasks.",
    )
    androidx.compose.material3.Slider(
        value = stepLimit,
        onValueChange = { stepLimit = it },
        onValueChangeFinished = {
            scope.launch { repository.setAgentStepLimit(stepLimit.toInt()) }
        },
        valueRange = 5f..60f,
        steps = 10,
        modifier = Modifier.semantics { contentDescription = "Agent step limit" },
    )
    SwitchRow(
        title = "Caption narration",
        detail = "Visual step captions near the cursor. Text only — silent " +
            "mode stays on and nothing is spoken.",
        checked = settings.captionEnabled,
        onCheckedChange = { scope.launch { repository.setCaptionEnabled(it) } },
    )
}

/**
 * Battery-restriction guidance (Phase 9 interruption hardening). LETSDIVE
 * declares no battery-exemption permission and never requests exemption
 * directly; it only opens Android's battery-optimisation settings list so
 * the owner can decide. Honest copy: OEM killers may still stop background
 * work; auto-resume + watchdog recover on next trigger.
 */
@Composable
private fun BatteryGuidance() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    val exempt = remember(refresh) {
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE)
            as android.os.PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    StateRow(
        if (exempt) DiveColors.Green else DiveColors.Amber,
        if (exempt) "Battery: unrestricted" else "Battery: optimised by Android",
        detail = if (exempt) {
            "Android will not defer LETSDIVE background work for battery saving. " +
                "Auto-resume and the watchdog can run promptly."
        } else {
            "Android/OEM battery saving may delay auto-resume and the watchdog " +
                "while the app is backgrounded. Nothing is lost — checkpoints " +
                "persist and resume fires on launch/accessibility/overlay — but " +
                "for prompt unattended resume, set LETSDIVE to Unrestricted in " +
                "Android battery settings. LETSDIVE cannot change this itself."
        },
    )
    androidx.compose.material3.OutlinedButton(
        onClick = {
            runCatching {
                context.startActivity(
                    android.content.Intent(
                        android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            refresh++
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Open Android battery settings") }
}
