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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.ui.designsystem.BrandMark
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.Entrance
import app.letsdive.ui.designsystem.GlassButton
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import app.letsdive.ui.designsystem.GradientButton
import app.letsdive.ui.designsystem.GradientText
import app.letsdive.ui.designsystem.LocalIsDark
import app.letsdive.ui.designsystem.ListeningBars
import app.letsdive.ui.designsystem.StatusChip
import app.letsdive.ui.designsystem.WorkingDots
import app.letsdive.ui.designsystem.diveAmber
import app.letsdive.ui.designsystem.diveGreen
import android.app.Activity
import android.media.projection.MediaProjectionManager
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import app.letsdive.overlay.FloatingAssistantService
import app.letsdive.overlay.OverlayPermission
import app.letsdive.voice.VoiceController
import app.letsdive.core.ui.ConversationalDispatch
import app.letsdive.voice.ListeningSession

/**
 * Home: gradient hero, one clear ask composer, continuous voice
 * (tap once, listening stays open; whole command heard first;
 * replies are text), recent talking sessions as boxes. No modes,
 * no voice replies (Phase 13).
 */
@Composable
fun HomeScreen(
    tasks: List<TaskItem>,
    hasApiKey: Boolean,
    onCreateTask: (title: String, objective: String, attachments: List<AttachmentRef>) -> Unit,
    onOpenTask: (Long) -> Unit,
    onRunAgent: (title: String, objective: String, attachments: List<AttachmentRef>) -> Unit = { _, _, _ -> },
    onRunExistingTask: (TaskItem) -> Unit = {},
    onDeleteTask: (TaskItem) -> Unit = {},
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
        // Tap once: listening stays open. Whole command heard first;
        // partials only fill the box, never start work (Phase 13).
        val problem = voice.startContinuous(
            onLiveText = { live ->
                if (live.isNotBlank()) {
                    objective = live
                    voiceNote = live
                } else {
                    voiceNote = "Listening… speak now"
                }
            },
            onCommand = { text ->
                objective = text
                val plan = ConversationalDispatch.plan(
                    text,
                    app.letsdive.agent.AgentRunner.isRunning,
                )
                when {
                    plan.stopRequested -> {
                        app.letsdive.agent.AgentRunner.stop()
                        voiceNote = plan.reply
                    }
                    plan.amendment != null -> {
                        app.letsdive.agent.AgentRunner.amend(
                            plan.amendment,
                        )
                        voiceNote = plan.reply
                    }
                    plan.dispatchTask != null -> {
                        voiceNote = plan.reply +
                            " (still listening — keep talking)"
                        submit(run = true)
                    }
                    plan.reply.isNotBlank() -> voiceNote = plan.reply
                    else -> voiceNote =
                        "Ask me to do something, or tap Run."
                }
            },
            onProblem = { problemText -> voiceNote = problemText },
            onStateChange = { active ->
                listening = active
                ListeningSession.setListening(active)
                if (active) voiceNote = "Listening… speak now"
            },
        )
        if (problem != null) voiceNote = problem
    }

    fun stopListening() {
        voice.stopContinuous()
        listening = false
        ListeningSession.setListening(false)
        voiceNote = null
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
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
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
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(26.dp))
        Entrance(1) {
            Column {
                Text(
                    "What should I do?",
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                )
                GradientText("Bolo kaam — bas.")
            }
        }
        Spacer(Modifier.height(18.dp))
        Entrance(2) {
            Column {
                GradientButton(
                    text = when {
                        agentStatus.running -> "Autopilot is working…"
                        pillRunning -> "Start autopilot again"
                        else -> "Start autopilot"
                    },
                    onClick = { startAutopilot() },
                    enabled = !agentStatus.running,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "One tap: allow screen sharing, then LETSDIVE goes to " +
                        "your home screen with its pill ready.",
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
                        Text("e.g. YouTube kholo, lofi search karo, pehla video chalao…")
                    },
                    minLines = 3,
                    isError = formError != null,
                    supportingText = formError?.let { error -> { Text(error) } },
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        // Visible focus ring; transparent borders gave no
                        // indication the composer was active.
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = Color.Transparent,
                        errorBorderColor = MaterialTheme.colorScheme.error,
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
                            attachment.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        IconButton(
                            onClick = { attachments = attachments - attachment },
                            modifier = Modifier.size(48.dp).semantics {
                                contentDescription = "Remove ${attachment.displayName}"
                            },
                        ) {
                            Icon(
                                Icons.Filled.Close, contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                // FlowRow (Phase 13): buttons wrap instead of
                // squeezing "Run" into a vertical letter strip.
                androidx.compose.foundation.layout.FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GlassButton(
                        text = if (listening) "● Listening — tap to stop"
                        else "Talk",
                        onClick = {
                            if (listening) {
                                stopListening()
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
                    GlassButton(text = "Save", onClick = { submit(run = false) })
                    GradientButton(text = "Run  →", onClick = { submit(run = true) })
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Entrance(3) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusChip(
                    when {
                        agentStatus.running -> "Working…"
                        hasApiKey -> "Ready"
                        else -> "Add free key"
                    },
                    when {
                        agentStatus.running -> diveGreen(LocalIsDark.current)
                        hasApiKey -> diveGreen(LocalIsDark.current)
                        else -> diveAmber(LocalIsDark.current)
                    },
                    live = agentStatus.running || listening,
                )
                StatusChip(
                    app.letsdive.core.agent.CommandMode.stateLabel(
                        listening = listening,
                        running = agentStatus.running,
                    ) + if (agentStatus.routingMillis > 0) {
                        " · routed ${agentStatus.routingMillis}ms"
                    } else {
                        ""
                    },
                    diveGreen(LocalIsDark.current),
                    live = listening || agentStatus.running,
                )
                // AI working / listening state, tied to real state only.
                androidx.compose.animation.AnimatedVisibility(
                    visible = agentStatus.running || listening,
                    enter = androidx.compose.animation.fadeIn(
                        app.letsdive.ui.designsystem.DiveMotion.effects(
                            app.letsdive.ui.designsystem.rememberReducedMotion(),
                        ),
                    ),
                    exit = androidx.compose.animation.fadeOut(
                        app.letsdive.ui.designsystem.DiveMotion.effects(
                            app.letsdive.ui.designsystem.rememberReducedMotion(), 140,
                        ),
                    ),
                ) {
                    if (listening) ListeningBars() else WorkingDots()
                }
            }
        }

        // Starter ideas fill the box only — nothing runs until Run.
        if (!agentStatus.running && objective.isBlank()) {
            Spacer(Modifier.height(12.dp))
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    "Open YouTube and search for…",
                    "Check my messages and sum them up",
                    "Open Settings and turn on…",
                ).forEach { idea ->
                    GlassButton(text = idea, onClick = { objective = idea })
                }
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
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassButton("Pause", onClick = { app.letsdive.agent.AgentRunner.pause() })
                GlassButton("Resume", onClick = { app.letsdive.agent.AgentRunner.resume() })
                GradientButton("Stop", onClick = { app.letsdive.agent.AgentRunner.stop() })
            }
        }

        GlassSectionTitle("Recent sessions")
        if (tasks.isEmpty()) {
            EmptyState(
                title = "Nothing here yet",
                body = "Ask for something above — it will show up here.",
            )
        } else {
            // One box per talking session; tap expands the commands.
            val sessions = app.letsdive.core.session.SessionGrouping
                .group(tasks) { it.sessionId }
            sessions.take(5).forEachIndexed { index, session ->
                Entrance(index) {
                    app.letsdive.ui.designsystem.SessionCard(
                        session = session,
                        hasApiKey = hasApiKey,
                        onOpenTask = onOpenTask,
                        onRunTask = onRunExistingTask,
                        onDeleteTask = onDeleteTask,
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
                Text("Projects", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold)
                Text(
                    "Bigger jobs, researched & checked",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GlassCard(Modifier.weight(1f), onClick = onOpenSkills) {
                Text("Skills", style = MaterialTheme.typography.titleMedium,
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
            Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(24.dp))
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
