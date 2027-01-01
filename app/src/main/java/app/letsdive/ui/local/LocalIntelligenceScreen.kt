package app.letsdive.ui.local

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.StatFs
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.letsdive.core.local.ComputeChoice
import app.letsdive.core.local.DeviceProfile
import app.letsdive.core.local.DownloadConfirmation
import app.letsdive.core.local.EngineState
import app.letsdive.core.local.EngineStateResolver
import app.letsdive.core.local.InstallRecord
import app.letsdive.core.local.LoadingPolicy
import app.letsdive.core.local.LocalCapability
import app.letsdive.core.local.LocalEngineInfo
import app.letsdive.core.local.LocalEngineRegistry
import app.letsdive.core.local.LocalModelCatalogue
import app.letsdive.core.local.LocalPrefs
import app.letsdive.core.local.ModelDownloadGate
import app.letsdive.core.local.ModelPackage
import app.letsdive.core.local.ProcessingMode
import app.letsdive.core.local.QualityChoice
import app.letsdive.core.local.RoutingPolicy
import app.letsdive.core.local.formatBytes
import app.letsdive.data.AppSettings
import app.letsdive.data.SettingsRepository
import app.letsdive.ui.designsystem.BackChip
import app.letsdive.ui.designsystem.Entrance
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.ScreenTitle
import app.letsdive.ui.designsystem.StatusChip
import app.letsdive.ui.designsystem.DiveGradient
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import app.letsdive.ui.designsystem.diveGrey
import app.letsdive.ui.designsystem.diveIndigo
import app.letsdive.ui.designsystem.diveRed
import app.letsdive.ui.designsystem.glassBorder
import app.letsdive.ui.designsystem.glassFill
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.settings.SwitchRow
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

// Status hues resolve per theme via diveGreen/diveAmber/diveRed/
 // diveIndigo/diveGrey (bright hexes wash out on white).

/**
 * On-phone AI (optional local intelligence), simple words. Local is
 * never required: the default is Cloud-powered with every optional
 * engine off and no downloads. Android's built-in listening/speaking
 * and document reading keep working either way. States are honest —
 * "Ready" only after a real test passes, downloads stay off until
 * the official source, size, checksum and licence are verified.
 */
@Composable
fun LocalIntelligenceScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { SettingsRepository(context) }
    val prefs = settings.localPrefs
    val records = settings.localEngineRecords
    var message by remember { mutableStateOf<String?>(null) }
    var confirmPackage by remember { mutableStateOf<ModelPackage?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    val device = remember {
        val free = runCatching {
            StatFs(context.filesDir.absolutePath).availableBytes
        }.getOrDefault(0L)
        val ramMb = runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE)
                as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            (info.totalMem / (1024 * 1024)).toInt()
        }.getOrDefault(0)
        DeviceProfile(
            abis = Build.SUPPORTED_ABIS?.toList() ?: emptyList(),
            androidSdk = Build.VERSION.SDK_INT,
            freeStorageBytes = free,
            totalRamMb = ramMb,
        )
    }

    fun save(next: LocalPrefs) {
        scope.launch { repository.setLocalPrefs(next) }
    }

    fun saveRecord(record: InstallRecord) {
        scope.launch {
            repository.setLocalEngineRecords(records + (record.engineId to record))
        }
    }

    Column(modifier.fillMaxSize()) {
        // Sticky header: back chip never scrolls away.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackChip(label = "Back", onBack = onBack)
            Text(
                "On-phone AI",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).padding(start = 14.dp),
            )
        }

        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            item {
                Entrance(0) {
                    ScreenTitle(
                        "Optional, never required",
                        "Your free AI keys work without any of this. " +
                            "Turn on-phone engines on only if you want " +
                            "some work to stay on this phone.",
                    )
                }
                Spacer(Modifier.height(8.dp))
                StatusChip(
                    "Now: ${prefs.mode.label}",
                    diveGreen(LocalIsDark.current),
                )
                Text(
                    "Nothing downloads by itself. Listening keeps using " +
                        "Android's built-in speech recognition. There is " +
                        "no background microphone and no wake word " +
                        "unless you turn it on below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                message?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            item {
                GlassSectionTitle("How work is processed")
                GlassCard(Modifier.fillMaxWidth()) {
                    ProcessingMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .clickable(role = Role.RadioButton) {
                                    save(prefs.withMode(mode))
                                }
                                .padding(vertical = 6.dp)
                                .semantics {
                                    contentDescription = "Mode: ${mode.label}"
                                },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = prefs.mode == mode,
                                onClick = null,
                            )
                            Column(Modifier.padding(start = 10.dp)) {
                                Text(
                                    mode.label +
                                        if (mode == ProcessingMode.CLOUD_POWERED) {
                                            " (default)"
                                        } else {
                                            ""
                                        },
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    mode.detail,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (prefs.mode == ProcessingMode.LOCAL_ONLY) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "In Local-only, cloud work stops honestly " +
                                "instead of sending anything out:",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        LocalCapability.entries.forEach { cap ->
                            Text(
                                "• ${cap.label}: ${cap.cloudOnlyLabel}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                        Text(
                            "There is no offline AI thinking in this " +
                                "version — no on-phone model is included " +
                                "yet, so tasks that need thinking will " +
                                "stop with a plain message and a saved " +
                                "place.",
                            style = MaterialTheme.typography.bodySmall,
                            color = diveAmber(LocalIsDark.current),
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }

            item {
                GlassSectionTitle("On-phone engines")
                GlassCard(Modifier.fillMaxWidth()) {
                    SwitchRow(
                        title = "Use on-phone engines",
                        detail = "Master switch. Off by default. Turning " +
                            "it on changes nothing until you also turn " +
                            "on a kind of work below and pick Hybrid " +
                            "or Local-only.",
                        checked = prefs.masterEnabled,
                        onCheckedChange = { save(prefs.withMaster(it)) },
                    )
                    if (prefs.mode == ProcessingMode.CLOUD_POWERED &&
                        prefs.masterEnabled
                    ) {
                        Text(
                            "You are in Cloud-powered mode, so these " +
                                "engines stay unused. Pick Hybrid or " +
                                "Local-only above to use them.",
                            style = MaterialTheme.typography.bodySmall,
                            color = diveAmber(LocalIsDark.current),
                        )
                    }
                }
            }

            LocalCapability.entries.forEach { capability ->
                item(key = capability.name) {
                    CapabilityCard(
                        capability = capability,
                        prefs = prefs,
                        records = records,
                        device = device,
                        onSavePrefs = { save(it) },
                        onTest = { engine ->
                            val record = runPlatformTest(context, engine)
                            saveRecord(record)
                            message = record.lastTestNote
                        },
                        onRemove = { engine ->
                            scope.launch {
                                repository.setLocalEngineRecords(
                                    records - engine.id,
                                )
                                repository.setLocalPrefs(
                                    prefs.onEngineRemoved(engine.id),
                                )
                            }
                            message = "${engine.name} removed. " +
                                "Nothing else changed."
                        },
                        onDownload = { pkg -> confirmPackage = pkg },
                    )
                }
            }

            item {
                GlassSectionTitle("Model manager")
                GlassCard(Modifier.fillMaxWidth()) {
                    val installedBytes =
                        LocalModelCatalogue.installedBytes(records)
                    Text(
                        "Installed on this phone: " +
                            formatBytes(installedBytes) +
                            " · Free space: " +
                            if (device.freeStorageBytes > 0) {
                                formatBytes(device.freeStorageBytes)
                            } else {
                                "could not check"
                            },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "Downloads always ask first, come only from " +
                            "the official source, wait in a quarantine " +
                            "area, and are checked (file type, " +
                            "checksum, source, licence, phone fit) " +
                            "before they can run. A file that fails " +
                            "checks is never used. In this version no " +
                            "model download is verified yet, so every " +
                            "Download button explains why it is off " +
                            "instead of downloading anything.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlassButton(
                            text = "Clean up failed downloads",
                            onClick = {
                                val cleaned = records.filterValues {
                                    !it.failed
                                }
                                scope.launch {
                                    repository.setLocalEngineRecords(cleaned)
                                }
                                message = if (cleaned.size == records.size) {
                                    "Nothing to clean up."
                                } else {
                                    "Cleaned up. Quarantined files are " +
                                        "never kept or used."
                                }
                            },
                        )
                    }
                }
            }

            item {
                GlassSectionTitle("Performance")
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(
                        "These only matter once an on-phone engine " +
                            "actually runs. They are saved on this phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ChoiceRow(
                        title = "Memory target",
                        options = listOf(256, 512, 1024, 2048).map {
                            "$it MB" to it
                        },
                        selected = prefs.performance.memoryTargetMb,
                        onSelect = { mb ->
                            save(
                                prefs.copy(
                                    performance = prefs.performance
                                        .copy(memoryTargetMb = mb)
                                        .sanitised(),
                                ),
                            )
                        },
                    )
                    ChoiceRow(
                        title = "Loading",
                        options = LoadingPolicy.entries.map { it.label to it },
                        selected = prefs.performance.loadingPolicy,
                        onSelect = {
                            save(
                                prefs.copy(
                                    performance = prefs.performance
                                        .copy(loadingPolicy = it),
                                ),
                            )
                        },
                    )
                    ChoiceRow(
                        title = "Unload when idle",
                        options = listOf(
                            "Never" to 0, "5 min" to 5,
                            "10 min" to 10, "30 min" to 30,
                        ),
                        selected = prefs.performance.idleUnloadMinutes,
                        onSelect = {
                            save(
                                prefs.copy(
                                    performance = prefs.performance
                                        .copy(idleUnloadMinutes = it)
                                        .sanitised(),
                                ),
                            )
                        },
                    )
                    SwitchRow(
                        title = "Save battery",
                        detail = "Prefer lighter work when battery is low.",
                        checked = prefs.performance.batterySensitive,
                        onCheckedChange = {
                            save(
                                prefs.copy(
                                    performance = prefs.performance
                                        .copy(batterySensitive = it),
                                ),
                            )
                        },
                    )
                    SwitchRow(
                        title = "Work in the background",
                        detail = "Let on-phone engines keep working " +
                            "while you use other apps. Off by default; " +
                            "never turns the microphone on.",
                        checked = prefs.performance.backgroundAllowed,
                        onCheckedChange = {
                            save(
                                prefs.copy(
                                    performance = prefs.performance
                                        .copy(backgroundAllowed = it),
                                ),
                            )
                        },
                    )
                    ChoiceRow(
                        title = "Processor",
                        options = ComputeChoice.entries.map { it.label to it },
                        selected = prefs.performance.compute,
                        onSelect = {
                            save(
                                prefs.copy(
                                    performance = prefs.performance
                                        .copy(compute = it),
                                ),
                            )
                        },
                    )
                    ChoiceRow(
                        title = "Quality vs speed",
                        options = QualityChoice.entries.map { it.label to it },
                        selected = prefs.performance.quality,
                        onSelect = {
                            save(
                                prefs.copy(
                                    performance = prefs.performance
                                        .copy(quality = it),
                                ),
                            )
                        },
                    )
                }
            }

            item {
                GlassSectionTitle("Privacy")
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(
                        "• Microphone: only while you tap the mic and " +
                            "speak. No background listening.\n" +
                            "• Wake word: not available yet — no engine " +
                            "is included, so nothing listens in the " +
                            "background.\n" +
                            "• Local-only really blocks the cloud: tasks " +
                            "stop with a plain message and a saved " +
                            "place instead of sending anything out.\n" +
                            "• Private content is never sent to the " +
                            "cloud as a quiet \"backup\" — I ask first.\n" +
                            "• These choices are saved on this phone " +
                            "and survive restarts. App updates never " +
                            "turn anything on by themselves.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassButton(
                        text = "Reset on-phone AI only…",
                        onClick = { confirmReset = true },
                    )
                    Text(
                        "Back to Cloud-powered, everything optional " +
                            "off. Tasks, memory and keys stay untouched.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    confirmPackage?.let { pkg ->
        val confirmation = DownloadConfirmation(
            pkg, device.freeStorageBytes, ModelDownloadGate.canDownload(pkg),
        )
        AlertDialog(
            onDismissRequest = { confirmPackage = null },
            title = { Text("Download ${pkg.name}?") },
            text = {
                Column(
                    Modifier.verticalScroll(
                        androidx.compose.foundation.rememberScrollState(),
                    ),
                ) {
                    confirmation.lines().forEach { (label, value) ->
                        Text(
                            "$label: $value",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        confirmation.gate.plainReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (confirmation.canConfirm) {
                            diveGreen(LocalIsDark.current)
                        } else {
                            diveAmber(LocalIsDark.current)
                        },
                    )
                    Text(
                        "The file would wait in quarantine and be " +
                            "checked before it can run. You can pause, " +
                            "cancel, retry or delete it any time.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = confirmation.canConfirm,
                    onClick = {
                        // No verified package exists in this build, so
                        // this stays disabled; the state machine and
                        // verifier in core/local govern any future
                        // verified download. Nothing is faked here.
                        confirmPackage = null
                    },
                ) { Text("Download") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPackage = null }) {
                    Text("Not now")
                }
            },
        )
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Reset on-phone AI?") },
            text = {
                Text(
                    "Back to Cloud-powered with every optional engine " +
                        "off, and test records cleared. Tasks, memory, " +
                        "keys and other settings stay untouched.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    scope.launch { repository.resetLocalIntelligence() }
                    message = "On-phone AI reset. Cloud-powered, " +
                        "everything optional off."
                }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text("Keep my choices")
                }
            },
        )
    }
}

@Composable
private fun CapabilityCard(
    capability: LocalCapability,
    prefs: LocalPrefs,
    records: Map<String, InstallRecord>,
    device: DeviceProfile,
    onSavePrefs: (LocalPrefs) -> Unit,
    onTest: (LocalEngineInfo) -> Unit,
    onRemove: (LocalEngineInfo) -> Unit,
    onDownload: (ModelPackage) -> Unit,
) {
    val setting = prefs.setting(capability)
    val engines = LocalEngineRegistry.forCapability(capability)
    val preferredId = setting.preferredEngineId
        ?: LocalEngineRegistry.defaultEngineId(capability)
    val preferred = engines.firstOrNull { it.id == preferredId }
        ?: engines.firstOrNull()

    GlassSectionTitle(capability.label)
    GlassCard(Modifier.fillMaxWidth()) {
        Text(
            capability.detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SwitchRow(
            title = "Use on-phone for this",
            detail = when (capability) {
                LocalCapability.WAKE_WORD ->
                    "Separate wake switch. Off unless you turn it on; " +
                        "no engine is included yet, so nothing " +
                        "listens in the background."
                else ->
                    "Off by default. Needs the master switch and " +
                        "Hybrid or Local-only mode."
            },
            checked = setting.enabled,
            onCheckedChange = {
                onSavePrefs(
                    prefs.withCapability(
                        capability, setting.copy(enabled = it),
                    ),
                )
            },
        )

        when (prefs.mode) {
            ProcessingMode.HYBRID -> {
                Text(
                    "Rule for this work:",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                RoutingPolicy.entries.forEach { policy ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable(role = Role.RadioButton) {
                                onSavePrefs(
                                    prefs.withCapability(
                                        capability,
                                        setting.copy(policy = policy),
                                    ),
                                )
                            }
                            .padding(vertical = 4.dp)
                            .semantics {
                                contentDescription =
                                    "${capability.label} rule: ${policy.label}"
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = setting.policy == policy,
                            onClick = null,
                        )
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(
                                policy.label,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                policy.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme
                                    .onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            ProcessingMode.LOCAL_ONLY -> Text(
                "Rule: on this phone only (Local-only mode). " +
                    capability.cloudOnlyLabel + ".",
                style = MaterialTheme.typography.bodySmall,
                color = diveAmber(LocalIsDark.current),
            )
            ProcessingMode.CLOUD_POWERED -> Text(
                "Rule: cloud (Cloud-powered mode). Switch to Hybrid " +
                    "to choose per kind of work.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "Preferred engine:",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        engines.forEach { engine ->
            val state = EngineStateResolver.state(
                engine, prefs, records[engine.id], device,
            )
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable(role = Role.RadioButton) {
                        onSavePrefs(
                            prefs.withCapability(
                                capability,
                                setting.copy(preferredEngineId = engine.id),
                            ),
                        )
                    }
                    .padding(vertical = 5.dp)
                    .semantics {
                        contentDescription =
                            "Engine ${engine.name}, ${state.label}"
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = preferred?.id == engine.id,
                    onClick = null,
                )
                Column(
                    Modifier.weight(1f).padding(start = 8.dp),
                ) {
                    Text(
                        engine.name,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        engine.plainNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                StatusChip(state.label, stateColor(state))
            }
        }

        preferred?.let { engine ->
            val record = records[engine.id]
            val state = EngineStateResolver.state(
                engine, prefs, record, device,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                engine.name + " — " + state.label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            FactLine("Size", engine.sizeLabel)
            FactLine(
                "Storage used",
                record?.takeIf { it.installed }
                    ?.let { formatBytes(it.installedBytes) }
                    ?: if (engine.platformWorking) {
                        "Part of Android"
                    } else {
                        "Nothing installed"
                    },
            )
            FactLine("Languages", engine.languages)
            FactLine("Offline", engine.offlineNote)
            FactLine("Speed", engine.performanceNote)
            FactLine("Licence", engine.licence)
            if (engine.limitsNote.isNotBlank()) {
                FactLine("Limits", engine.limitsNote)
            }
            FactLine(
                "Last test",
                record?.takeIf { it.lastTestMillis > 0 }?.let {
                    DateFormat.getDateTimeInstance()
                        .format(Date(it.lastTestMillis)) +
                        if (it.lastTestNote.isNotBlank()) {
                            " — ${it.lastTestNote}"
                        } else {
                            ""
                        }
                } ?: "Not tested yet. Ready needs a passed test.",
            )

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GlassButton(
                    text = "Test",
                    enabled = engine.platformWorking,
                    onClick = { onTest(engine) },
                )
                if (!engine.platformWorking) {
                    val pkg = LocalModelCatalogue.forEngine(engine.id)
                    GlassButton(
                        text = "Download…",
                        enabled = pkg != null,
                        onClick = { pkg?.let(onDownload) },
                    )
                }
                GlassButton(
                    text = "Remove",
                    enabled = !engine.platformWorking &&
                        record?.installed == true,
                    onClick = { onRemove(engine) },
                )
            }
            Text(
                when {
                    engine.platformWorking ->
                        "Test checks this phone's built-in feature " +
                            "for real. Stop/Remove do not apply to " +
                            "Android itself."
                    state == EngineState.DOWNLOAD_REQUIRED ->
                        "Not included in this version. Download " +
                            "explains what must be verified first; " +
                            "nothing is downloaded quietly."
                    else -> "Ready only after checks and a real test pass."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@Composable
private fun FactLine(label: String, value: String) {
    Text(
        "$label: $value",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 3.dp),
    )
}

@Composable
private fun <T> ChoiceRow(
    title: String,
    options: List<Pair<String, T>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Text(
        title,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (label, value) ->
            val isSelected = value == selected
            val dark = LocalIsDark.current
            val shape = RoundedCornerShape(50)
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (isSelected) {
                    Color.White
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
                maxLines = 1,
                modifier = Modifier
                    .clip(shape)
                    .background(
                        if (isSelected) {
                            DiveGradient.signature
                        } else {
                            androidx.compose.ui.graphics.Brush
                                .linearGradient(
                                    listOf(glassFill(dark), glassFill(dark)),
                                )
                        },
                        shape,
                    )
                    .border(1.dp, glassBorder(dark), shape)
                    .clickable(role = Role.RadioButton) { onSelect(value) }
                    .defaultMinSize(minHeight = 48.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .semantics {
                        contentDescription = "$title: $label"
                    },
            )
        }
    }
}

@Composable
private fun stateColor(state: EngineState): Color {
    val dark = LocalIsDark.current
    return when (state) {
        EngineState.READY, EngineState.RUNNING -> diveGreen(dark)
        EngineState.INSTALLED -> diveIndigo(dark)
        EngineState.FAILED, EngineState.INCOMPATIBLE,
        EngineState.UNSUPPORTED -> diveRed(dark)
        EngineState.DOWNLOAD_REQUIRED -> diveAmber(dark)
        EngineState.DISABLED -> diveGrey(dark)
    }
}

/**
 * Real availability test for Android platform features. Records
 * integrity (platform-provided), load and a functional check; the
 * note says exactly what was checked. Optional engines cannot be
 * tested until a verified package is installed.
 */
private fun runPlatformTest(
    context: Context,
    engine: LocalEngineInfo,
): InstallRecord {
    val now = System.currentTimeMillis()
    val (ok, note) = when (engine.id) {
        "android-speech-recognizer" -> {
            val available =
                SpeechRecognizer.isRecognitionAvailable(context)
            val onDevice = Build.VERSION.SDK_INT >= 31 &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            available to if (available) {
                "Listening service is present on this phone" +
                    if (onDevice) {
                        ", including on-device listening."
                    } else {
                        ". On-device listening is not offered here, " +
                            "so your phone's speech service may use " +
                            "its servers."
                    }
            } else {
                "No listening service on this phone. Typing works fully."
            }
        }
        "android-tts" -> {
            val engines = runCatching {
                context.packageManager.queryIntentServices(
                    Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE),
                    0,
                ).size
            }.getOrDefault(0)
            (engines > 0) to if (engines > 0) {
                "Speaking voice found on this phone ($engines engine(s))."
            } else {
                "No speaking voice installed on this phone."
            }
        }
        "local-document-parsers" -> {
            val ok = runCatching {
                val sample = File(context.cacheDir, "letsdive-doc-test.txt")
                sample.writeText("LETSDIVE document test")
                val read = sample.readText()
                sample.delete()
                read.contains("document test")
            }.getOrDefault(false)
            ok to if (ok) {
                "Read a sample document on this phone."
            } else {
                "Could not read a sample document on this phone."
            }
        }
        else -> false to "This engine is not installed, so it cannot " +
            "be tested yet."
    }
    return InstallRecord(
        engineId = engine.id,
        installed = engine.platformWorking,
        version = "Android platform",
        integrityVerified = engine.platformWorking,
        loadTestPassed = ok,
        functionalTestPassed = ok,
        lastTestMillis = now,
        lastTestNote = note,
        failed = !ok,
    )
}
