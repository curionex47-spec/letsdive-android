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

        SectionTitle("About")
        StateRow(DiveColors.Teal, "LETSDIVE 0.6.0-agent", detail = "Provider registry + Zero-Spend quota ledger, travelling cursor with captions, control pill, freehand drawing, redesigned first-launch setup, and the end-to-end agent loop. Live cross-app tasks need your free key in Provider Center; device re-test pending.")

        Spacer(Modifier.height(DiveSpacing.xl))
      }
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
