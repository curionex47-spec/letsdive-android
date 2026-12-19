package app.letsdive.ui.home

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.letsdive.domain.AttachmentRef
import app.letsdive.domain.TaskItem
import app.letsdive.ui.designsystem.BrandMark
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.EmptyState
import app.letsdive.ui.designsystem.SectionTitle
import app.letsdive.ui.designsystem.StatusPill
import java.text.DateFormat
import java.util.Date

/**
 * Home / command center (spec §2.9B): one dominant outcome-oriented task
 * composer, a discreet attachment affordance (Android document picker;
 * inventory only in Phase 1 — files are listed, not yet inspected),
 * recent real tasks, and truthful Zero-Spend / Silent state. No fake
 * activity, quota or graphs.
 */
@Composable
fun HomeScreen(
    tasks: List<TaskItem>,
    zeroSpendEnabled: Boolean,
    silentMode: Boolean,
    onCreateTask: (title: String, objective: String, attachments: List<AttachmentRef>) -> Unit,
    onOpenTask: (Long) -> Unit,
    onRunAgent: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var objective by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf<List<AttachmentRef>>(emptyList()) }
    var formError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        val picked = uris.map { uri ->
            // Persist read access so the reference survives process death.
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            var name = uri.lastPathSegment ?: "Attached file"
            var size: Long? = null
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.let { name = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
                }
            }
            AttachmentRef(
                uri = uri.toString(),
                displayName = name,
                mimeType = context.contentResolver.getType(uri),
                sizeBytes = size,
            )
        }
        attachments = (attachments + picked).distinctBy { it.uri }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = DiveSpacing.screenMargin, vertical = DiveSpacing.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(Modifier.size(34.dp), routeColor = MaterialTheme.colorScheme.primary)
            Column(Modifier.padding(start = DiveSpacing.md)) {
                Text("LETSDIVE", style = MaterialTheme.typography.titleLarge)
                Text(
                    buildString {
                        append(if (silentMode) "Silent mode on" else "Voice mode (not yet available)")
                        append(" · ")
                        append(if (zeroSpendEnabled) "Zero-Spend on" else "Zero-Spend OFF")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(DiveSpacing.xl))
        Text("What should be done?", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(DiveSpacing.sm))
        Text(
            "Describe the outcome once. Run it now with the agent (cursor, " +
                "captions and control pill over other apps), or save it for later.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(DiveSpacing.md))

        OutlinedTextField(
            value = objective,
            onValueChange = { objective = it; formError = null },
            modifier = Modifier.fillMaxWidth()
                .semantics { contentDescription = "Task objective" },
            placeholder = { Text("e.g. Research three free options and prepare a comparison report") },
            minLines = 3,
            isError = formError != null,
            supportingText = { formError?.let { Text(it) } },
        )

        if (attachments.isNotEmpty()) {
            Spacer(Modifier.height(DiveSpacing.sm))
            attachments.forEach { attachment ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs),
                ) {
                    Row(
                        Modifier.padding(start = DiveSpacing.md, end = DiveSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f).padding(vertical = DiveSpacing.sm)) {
                            Text(attachment.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                listOfNotNull(
                                    attachment.mimeType,
                                    attachment.sizeBytes?.let { formatBytes(it) },
                                    "inventoried, not yet inspected",
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(
                            onClick = { attachments = attachments - attachment },
                            modifier = Modifier.semantics {
                                contentDescription = "Remove attachment ${attachment.displayName}"
                            },
                        ) { Icon(Icons.Filled.Close, contentDescription = null) }
                    }
                }
            }
        }

        Spacer(Modifier.height(DiveSpacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { picker.launch(arrayOf("*/*")) },
                modifier = Modifier.semantics { contentDescription = "Attach files" },
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Attach", Modifier.padding(start = DiveSpacing.xs))
            }
            Spacer(Modifier.weight(1f))
            androidx.compose.material3.OutlinedButton(
                onClick = {
                    val text = objective.trim()
                    if (text.isEmpty()) {
                        formError = "Describe the outcome first — one sentence is enough."
                    } else {
                        onCreateTask(text.lineSequence().first().take(80), text, attachments)
                        objective = ""
                        attachments = emptyList()
                    }
                },
            ) { Text("Save") }
            Spacer(Modifier.size(DiveSpacing.sm))
            Button(
                onClick = {
                    val text = objective.trim()
                    if (text.isEmpty()) {
                        formError = "Describe the outcome first — one sentence is enough."
                    } else {
                        onCreateTask(text.lineSequence().first().take(80), text, attachments)
                        onRunAgent(text)
                        objective = ""
                        attachments = emptyList()
                    }
                },
                modifier = Modifier.semantics { contentDescription = "Run task with agent now" },
            ) { Text("Run agent") }
        }

        AgentStatusCard()
        SectionTitle("Recent tasks")
        if (tasks.isEmpty()) {
            EmptyState(
                title = "No tasks yet",
                body = "Your first assignment will appear here, saved locally on this phone.",
            )
        } else {
            tasks.take(5).forEach { task ->
                TaskRow(task = task, onClick = { onOpenTask(task.id) })
            }
        }
    }
}

@Composable
fun TaskRow(task: TaskItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Task: ${task.title}. Status: ${task.status.label}" },
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(DiveSpacing.lg)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
                StatusPill(task.status)
            }
            Spacer(Modifier.height(DiveSpacing.xs))
            Text(
                buildString {
                    append("Updated ")
                    append(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(task.updatedAtMillis)))
                    if (task.attachments.isNotEmpty()) {
                        append(" · ${task.attachments.size} attachment(s)")
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}


@Composable
private fun AgentStatusCard() {
    val status by app.letsdive.agent.AgentRunner.status
        .collectAsState(initial = app.letsdive.agent.AgentRunner.Status())
    val context = LocalContext.current
    val settings by remember {
        app.letsdive.data.SettingsRepository(context).settings
    }.collectAsState(initial = null)
    val hasKey = settings?.let {
        app.letsdive.agent.AgentRunner.hasKey(context, it)
    }
    SectionTitle("Agent")
    app.letsdive.ui.designsystem.StateRow(
        dotColor = when {
            status.running -> app.letsdive.ui.designsystem.DiveColors.Teal
            hasKey == false -> app.letsdive.ui.designsystem.DiveColors.Amber
            else -> app.letsdive.ui.designsystem.DiveColors.Green
        },
        label = when {
            status.running -> "Working: ${status.message}"
            hasKey == false -> "Add your free key to run live tasks"
            else -> "Ready — give me an assignment"
        },
        detail = when {
            status.running -> "Pause or stop any time from the floating pill or notification."
            hasKey == false ->
                "Settings → Provider Center: paste your own free OpenRouter key " +
                    "(never into chat). Demo sequence in Settings works without a key."
            else -> status.message
        },
    )
    if (status.running) {
        Row {
            androidx.compose.material3.OutlinedButton(
                onClick = { app.letsdive.agent.AgentRunner.pause() },
            ) { Text("Pause") }
            Spacer(Modifier.size(DiveSpacing.sm))
            androidx.compose.material3.OutlinedButton(
                onClick = { app.letsdive.agent.AgentRunner.resume() },
            ) { Text("Resume") }
            Spacer(Modifier.size(DiveSpacing.sm))
            Button(onClick = { app.letsdive.agent.AgentRunner.stop() }) { Text("Stop") }
        }
    }
}
