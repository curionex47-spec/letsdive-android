package app.letsdive.ui.home

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.letsdive.core.ui.TaskFix
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.ui.designsystem.BrandMark
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.Entrance
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.GradientText
import app.letsdive.ui.designsystem.StatusChip
import app.letsdive.ui.designsystem.TaskCard
import android.app.Activity
import android.media.projection.MediaProjectionManager
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import app.letsdive.overlay.FloatingAssistantService
import app.letsdive.overlay.OverlayPermission
import app.letsdive.voice.VoiceController
import app.letsdive.core.ui.AssistantMode
import app.letsdive.core.ui.ConversationalDispatch
import app.letsdive.voice.ModeState
import app.letsdive.voice.Speaker

/**
 * Home (Phase 10): gradient hero, one clear ask composer, live status
 * chips, recent tasks with plain reasons + one-tap fixes. Minimal text.
 */
@Composable
fun HomeScreen(
    tasks: List<TaskItem>,
    voiceMode: String = "SILENT",
    speakReplies: Boolean = false,
    onVoiceMode: (String) -> Unit = {},
    hasApiKey: Boolean,
    onCreateTask: (title: String, objective: String, attachments: List<AttachmentRef>) -> Unit,
    onOpenTask: (Long) -> Unit,
    onRunAgent: (title: String, objective: String, attachments: List<AttachmentRef>) -> Unit = { _, _, _ -> },
    onRunExistingTask: (TaskItem) -> Unit = {},
    onOpenProviders: () -> Unit = {},
    onOpenProjects: () -> Unit = {},
    onOpenSkills: () -> Unit = {},
    onOpenActivity: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var objective by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf<List<AttachmentRef>>(emptyList()) }
    var formError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val agentStatus by app.letsdive.agent.AgentRunner.status
        .collectAsState(initial = app.letsdive.agent.AgentRunner.Status())
    val pillRunning by FloatingAssistantService.runningFlow.collectAsState()
    var listening by remember { mutableStateOf(false) }
    var voiceNote by remember { mutableStateOf<String?>(null) }
    var showMicEducation by remember { mutableStateOf(false) }
    val voice = remember { VoiceController(context.applicationContext) }

fun submit(run: Boolean) {
        val text = objective.trim()
        if (text.isEmpty() && attachments.isEmpty()) {
            formError = "Tell me what to do — one sentence is enough."
            return
        }
        val title = text.lineSequence().firstOrNull()?.take(80)
            ?.ifBlank { "Attached files" } ?: "Attached files"
        if (run) onRunAgent(title, text, attachments)
        else onCreateTask(title, text, attachments)
        objective = ""
        attachments = emptyList()
        formError = null
    }

    fun startListening() {
        listening = true
        voiceNote = "Listening… speak now"
        voice.startListening(
            onPartial = { partial ->
                if (partial.isNotBlank()) {
                    objective = partial
                    voiceNote = partial
                }
            },
            onFinal = { text ->
                listening = false
                objective = text
                // Talk AND do: reply shown/spoken while the task
                // dispatches immediately; stop/correction adapt it.
                val plan = ConversationalDispatch.plan(
                    text, AssistantMode.fromName(voiceMode),
                    app.letsdive.agent.AgentRunner.isRunning,
                )
                when {
                    plan.stopRequested -> {
                        Speaker.stopNow()
                        app.letsdive.agent.AgentRunner.stop()
                        voiceNote = plan.reply
                    }
                    plan.amendment != null -> {
                        app.letsdive.agent.AgentRunner.amend(plan.amendment)
                        voiceNote = plan.reply
                    }
                    plan.dispatchTask != null -> {
                        voiceNote = plan.reply
                        if (AssistantMode.fromName(voiceMode)
                                .spokenRepliesAllowed(speakReplies)
                        ) {
                            Speaker.speak(context, plan.reply)
                        }
                        submit(run = true)
                    }
                    plan.reply.isNotBlank() -> {
                        voiceNote = plan.reply
                        if (AssistantMode.fromName(voiceMode)
                                .spokenRepliesAllowed(speakReplies)
                        ) {
                            Speaker.speak(context, plan.reply)
                        }
                    }
                    else -> voiceNote = "Ask me to do something, or tap Run."
                }
            },
            onProblem = { problem ->
                listening = false
                voiceNote = problem
            },
        )
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) startListening()
        else voiceNote = "Microphone is off. Typing works fully."
    }
    // Start autopilot: screen-share OK -> pill+cursor -> phone home.
    val captureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            app.letsdive.capture.ScreenCaptureService.start(
                context, result.resultCode, data,
            )
        }
        if (OverlayPermission.canDraw(context)) {
            FloatingAssistantService.start(context)
        }
        (context as? Activity)?.moveTaskToBack(true)
    }
    fun startAutopilot() {
        if (!OverlayPermission.canDraw(context)) {
            voiceNote = "First allow LETSDIVE to show over other apps (Settings)."
            return
        }
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        captureLauncher.launch(manager.createScreenCaptureIntent())
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        val picked = uris.map { uri ->
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            var name = uri.lastPathSegment ?: "Attached file"
            var size: Long? = null
            runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            size = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }
            AttachmentRef(
                uri = uri.toString(),
                displayName = name,
                mimeType = runCatching { context.contentResolver.getType(uri) }.getOrNull(),
                sizeBytes = size,
            )
        }
        attachments = (attachments + picked).distinctBy { it.uri }
    }


    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Entrance(0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(Modifier.size(38.dp), routeColor = MaterialTheme.colorScheme.primary)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(
                        "LETSDIVE",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        if (agentStatus.running) agentStatus.message else "Your phone, on autopilot",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(26.dp))
        Entrance(1) {
            Column {
                Text(
                    "What should I",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                GradientText("do for you?")
            }
        }
        Spacer(Modifier.height(18.dp))
        Entrance(2) {
            Column {
                GradientButton(
                    text = when {
                        agentStatus.running -> "Autopilot is working…"
                        pillRunning -> "Start autopilot again"
                        else -> "▶  Start autopilot"
                    },
                    onClick = { startAutopilot() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "One tap: allow screen sharing, then LETSDIVE goes to " +
                        "your home screen with its pill and cursor ready.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                voiceNote?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        Entrance(2) {
            GlassCard(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = objective,
                    onValueChange = { objective = it; formError = null },
                    modifier = Modifier.fillMaxWidth()
                        .semantics { contentDescription = "Ask LETSDIVE" },
                    placeholder = {
                        Text("e.g. Open X, search skydive, draft a reply…")
                    },
                    minLines = 3,
                    isError = formError != null,
                    supportingText = { formError?.let { Text(it) } },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        errorBorderColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                )
                attachments.forEach { attachment ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "📎 ${attachment.displayName}",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        IconButton(
                            onClick = { attachments = attachments - attachment },
                            modifier = Modifier.size(36.dp).semantics {
                                contentDescription = "Remove ${attachment.displayName}"
                            },
                        ) {
                            Icon(
                                Icons.Filled.Close, contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (AssistantMode.fromName(voiceMode).micVisible) GlassButton(
                        text = if (listening) "● Listening" else "🎤 Talk",
                        onClick = {
                            if (listening) {
                                voice.stopListening(); listening = false
                                voiceNote = null
                            } else if (voice.hasMicPermission) {
                                startListening()
                            } else {
                                showMicEducation = true
                            }
                        },
                    )
                    GlassButton(
                        text = "Attach",
                        onClick = { picker.launch(arrayOf("*/*")) },
                    )
                    Spacer(Modifier.weight(1f))
                    GlassButton(text = "Save", onClick = { submit(run = false) })
                    GradientButton(text = "Run  →", onClick = { submit(run = true) })
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Entrance(3) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Mode chip: tap to switch Quiet / Talk with me /
                // Tell me as you work (mid-task safe).
                GlassButton(
                    text = "Mode: ${AssistantMode.fromName(voiceMode).label} ›",
                    onClick = {
                        val next = AssistantMode.fromName(voiceMode).next()
                        ModeState.set(next)
                        onVoiceMode(next.name)
                        voiceNote = "${next.label} — ${next.detail}"
                    },
                )
                StatusChip(
                    when {
                        agentStatus.running -> "Working…"
                        hasApiKey -> "Ready"
                        else -> "Add free key"
                    },
                    when {
                        agentStatus.running -> Color(0xFF34D399)
                        hasApiKey -> Color(0xFF34D399)
                        else -> Color(0xFFF59E0B)
                    },
                )
            }
        }

        if (!hasApiKey && !agentStatus.running) {
            Spacer(Modifier.height(14.dp))
            Entrance(4) {
                GlassCard(Modifier.fillMaxWidth(), onClick = onOpenProviders) {
                    Text(
                        "Add your free key to go live",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "2 minutes, no card. Tap to add it.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (agentStatus.running) {
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton("Pause", onClick = { app.letsdive.agent.AgentRunner.pause() })
                GlassButton("Resume", onClick = { app.letsdive.agent.AgentRunner.resume() })
                GradientButton("Stop", onClick = { app.letsdive.agent.AgentRunner.stop() })
            }
        }

        GlassSectionTitle("Recent tasks")
        if (tasks.isEmpty()) {
            EmptyState(
                title = "Nothing here yet",
                body = "Ask for something above — it will show up here.",
            )
        } else {
            tasks.take(5).forEachIndexed { index, task ->
                Entrance(index) {
                    TaskCard(
                        task = task,
                        hasApiKey = hasApiKey,
                        agentRunning = agentStatus.running,
                        onClick = { onOpenTask(task.id) },
                        onFix = { fix ->
                            when (fix) {
                                TaskFix.ADD_KEY -> onOpenProviders()
                                TaskFix.RUN_NOW, TaskFix.RESUME, TaskFix.RETRY ->
                                    onRunExistingTask(task)
                                TaskFix.NONE -> Unit
                            }
                        },
                    )
                }
            }
        }

        GlassSectionTitle("More")
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCard(Modifier.weight(1f), onClick = onOpenProjects) {
                Text("🗂  Projects", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text(
                    "Bigger jobs, researched & checked",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassCard(Modifier.weight(1f), onClick = onOpenSkills) {
                Text("✦  Skills", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text(
                    "What I've learned to do",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassCard(Modifier.weight(1f), onClick = onOpenActivity) {
                Text("◷  Activity", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text(
                    "What I did, step by step",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(110.dp))
    }
    if (showMicEducation) {
        AlertDialog(
            onDismissRequest = { showMicEducation = false },
            title = { Text("Talk to LETSDIVE") },
            text = { Text(VoiceController.MIC_EDUCATION) },
            confirmButton = {
                TextButton(onClick = {
                    showMicEducation = false
                    micPermissionLauncher.launch(
                        android.Manifest.permission.RECORD_AUDIO,
                    )
                }) { Text("Allow microphone") }
            },
            dismissButton = {
                TextButton(onClick = { showMicEducation = false }) {
                    Text("Not now")
                }
            },
        )
    }
}

fun formatBytes(bytes: Long): String =
    app.letsdive.core.ui.humanSize(bytes)
