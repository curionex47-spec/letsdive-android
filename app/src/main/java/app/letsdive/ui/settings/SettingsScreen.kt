package app.letsdive.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import app.letsdive.data.AppSettings
import app.letsdive.data.ThemeChoice
import app.letsdive.ui.automation.AutomationSettings
import app.letsdive.ui.designsystem.DangerButton
import app.letsdive.ui.designsystem.Entrance
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.ScreenTitle
import app.letsdive.ui.designsystem.StatusChip
import kotlinx.coroutines.launch

/**
 * Settings (Phase 10): grouped glass cards, icons in labels, one-line
 * descriptions. Nothing here is a dead control.
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onThemeChoice: (ThemeChoice) -> Unit,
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
    onOpenProjects: () -> Unit = {},
    onOpenSkills: () -> Unit = {},
    onOpenLocal: () -> Unit = {},
) {
    var showAdvanced by remember { mutableStateOf(false) }
    var confirmWipe by remember { mutableStateOf(false) }
    var wipeMessage by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    LazyColumn(
        modifier = modifier.fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        item {
            Entrance(0) { ScreenTitle("Settings") }
        }
        item {
            Entrance(1) {
                Column {
                    GlassSectionTitle("AI providers")
                    GlassCard(Modifier.fillMaxWidth(), onClick = onOpenProviders) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "AI providers & free keys",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "Add a free key once, use it everywhere",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                "›",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    GlassCard(Modifier.fillMaxWidth(), onClick = onOpenLocal) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "On-phone AI (optional)",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "Now: " + settings.localPrefs.mode.label +
                                        ". Never required; nothing " +
                                        "downloads by itself",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                            Text(
                                "›",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GlassCard(Modifier.weight(1f), onClick = onOpenProjects) {
                            Text("Projects", fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyLarge)
                        }
                        GlassCard(Modifier.weight(1f), onClick = onOpenSkills) {
                            Text("Skills", fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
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
            ControlModeSettings(settings = settings)
            ShizukuHelperSettings(settings = settings)
        }
        item {
            GlassSectionTitle("Advanced")
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    "Checks and details most people never need.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                GlassButton(
                    text = if (showAdvanced) "Hide advanced" else "Show advanced",
                    onClick = { showAdvanced = !showAdvanced },
                )
            }
            if (showAdvanced) {
            AutomationSettings(settings = settings, onOpenSelfTest = onOpenSelfTest)
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    "Screen watching",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Only with your per-session OK. Only while you share your screen, one frame may go to your chosen vision AI to find a tap. Never on password screens.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                GlassButton("Open", onClick = onOpenObservation)
            }
            AgentSettingsSection(settings)
            }
        }
        item {
            GlassSectionTitle("Voice")
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    "Tap the mic once — listening stays open until " +
                        "you tap it again. I hear your whole command " +
                        "first, then work. Replies are text in the " +
                        "bubble; Quiet is the default and " +
                        "no modes to switch.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        item {
            GlassSectionTitle("Look & feel")
            GlassCard(Modifier.fillMaxWidth()) {
                ThemeChoice.entries.forEach { choice ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable(role = Role.RadioButton) { onThemeChoice(choice) }
                            .padding(vertical = 6.dp)
                            .semantics { contentDescription = "Theme: ${choice.label}" },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = settings.themeChoice == choice,
                            onClick = null,
                        )
                        Text(
                            choice.label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 10.dp),
                        )
                    }
                }
                SwitchRow(
                    title = "Reduced motion",
                    detail = "Calmer, instant transitions.",
                    checked = settings.reducedMotion,
                    onCheckedChange = onReducedMotion,
                )
            }
        }
        item {
            GlassSectionTitle("Privacy")
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "Local-first",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Tasks & memory stay on this phone. No tracking.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusChip("On device", diveGreen(LocalIsDark.current))
                }
                Spacer(Modifier.height(10.dp))
                BatteryGuidance()
            }
        }
        item {
            GlassSectionTitle("Danger zone")
            GlassCard(Modifier.fillMaxWidth()) {
                Text(
                    "Delete everything on this phone",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Tasks, memory, keys, settings. Files in your chosen folder stay.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                wipeMessage?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(12.dp))
                DangerButton("Delete all data…", onClick = { confirmWipe = true })
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "LETSDIVE 1.6.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (confirmWipe) {
        AlertDialog(
            onDismissRequest = { confirmWipe = false },
            title = { Text("Delete all LETSDIVE data?") },
            text = {
                Text(
                    "Everything on this phone goes, and setup shows again next " +
                        "launch. Files in your chosen folder stay untouched.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmWipe = false
                    scope.launch {
                        wipeMessage = runCatching {
                            val r = app.letsdive.data.DataWiper.wipeAll(context)
                            "Deleted. ${r.keysDeleted} key(s) removed."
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

}

private val ThemeChoice.label: String
    get() = when (this) {
        ThemeChoice.SYSTEM -> "Follow system"
        ThemeChoice.LIGHT -> "Light"
        ThemeChoice.DARK -> "Dark"
    }

@Composable
private fun AgentSettingsSection(settings: AppSettings) {
    val context = LocalContext.current
    val repository = remember { app.letsdive.data.SettingsRepository(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val agentStatus by app.letsdive.agent.AgentRunner.status
        .collectAsState(initial = app.letsdive.agent.AgentRunner.Status())
    GlassSectionTitle("Working style")
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            "No step limit — I keep working until it's done, truly " +
                "blocked, or you stop me.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SwitchRow(
            title = "Talking bubble",
            detail = "Speech bubble under the cursor while I work.",
            checked = settings.captionEnabled,
            onCheckedChange = { scope.launch { repository.setCaptionEnabled(it) } },
        )
        SwitchRow(
            title = "Voice replies",
            detail = if (settings.voiceMode == "VOICE")
                "Voice mode: replies are spoken aloud."
            else "Quiet mode: silent text bubble only.",
            checked = settings.voiceMode == "VOICE",
            onCheckedChange = { scope.launch { repository.setVoiceReplyMode(it) } },
        )
        SwitchRow(
            title = "Task-complete call",
            detail = "When a task finishes, LETSDIVE rings like a " +
                "call. Answer to talk about what it did and didn't " +
                "do; Decline or Snooze 5 minutes. Android may ask " +
                "you to allow full-screen calls in its Settings — " +
                "without that, you get a banner instead.",
            checked = settings.completionCallEnabled,
            onCheckedChange = {
                scope.launch { repository.setCompletionCallEnabled(it) }
            },
        )
        SwitchRow(
            title = "Quiet mode: silent banner",
            detail = "In Quiet mode, a finished task shows a silent " +
                "banner instead of ringing. Turn off to ring even " +
                "in Quiet mode (it stays silent until you Answer).",
            checked = settings.completionCallQuietBanner,
            onCheckedChange = {
                scope.launch {
                    repository.setCompletionCallQuietBanner(it)
                }
            },
        )
        if (settings.completionCallEnabled &&
            !app.letsdive.completion.CompletionCallNotifier
                .canUseFullScreenIntent(context)
        ) {
            GlassButton(
                "Allow full-screen task calls",
                onClick = {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.provider.Settings
                                    .ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                android.net.Uri.parse(
                                    "package:" + context.packageName,
                                ),
                            ).addFlags(
                                android.content.Intent.FLAG_ACTIVITY_NEW_TASK,
                            ),
                        )
                    }
                },
            )
        }
        SwitchRow(
            title = "Restart interrupted work",
            detail = "If Android stops me mid-task, I pick it back up.",
            checked = settings.autoResumeEnabled,
            onCheckedChange = { scope.launch { repository.setAutoResumeEnabled(it) } },
        )
        if (agentStatus.lastModelMillis > 0 || agentStatus.lastExecuteMillis > 0) {
            Text(
                "Last step timing (measured): AI ${agentStatus.lastModelMillis} ms · " +
                    "action ${agentStatus.lastExecuteMillis} ms",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BatteryGuidance() {
    val context = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    val exempt = remember(refresh) {
        val pm = context.getSystemService(android.content.Context.POWER_SERVICE)
            as android.os.PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                if (exempt) "Battery: unrestricted" else "Battery: optimised",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                if (exempt) {
                    "Auto-resume can run promptly."
                } else {
                    "Android may delay auto-resume. Set LETSDIVE to Unrestricted for prompt restarts."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StatusChip(
            if (exempt) "Good" else "Check",
            if (exempt) diveGreen(LocalIsDark.current)
            else diveAmber(LocalIsDark.current),
        )
    }
    if (!exempt) {
        Spacer(Modifier.height(10.dp))
        GlassButton(
            "Open battery settings",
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
        )
    }
}
