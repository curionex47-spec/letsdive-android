package app.letsdive.ui.activity

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.letsdive.agent.AgentRunner
import app.letsdive.core.workflow.ActivityKind
import app.letsdive.core.workflow.TodoEngine
import app.letsdive.data.ActivityRepository
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.toDomain
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.GlassCard
import app.letsdive.ui.designsystem.GlassSectionTitle
import java.text.DateFormat
import java.util.Date

/**
 * Activity History (§20): what the agent actually did — live status,
 * real step progress, skill/provider switches, per-event detail.
 * Every row is a persisted event; no fake progress.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember {
        ActivityRepository(LetsdiveDatabase.get(context).activityDao())
    }
    val events by repo.observeRecent().collectAsState(initial = emptyList())
    val latestTodo by repo.observeLatestTodo().collectAsState(initial = null)
    val status by AgentRunner.status.collectAsState()
    var filter by remember { mutableStateOf("All") }
    val filters = listOf("All", "Skills", "AI switches", "Actions", "Problems")
    val shown = events.map { it.toDomain() }.filter { e ->
        when (filter) {
            "Skills" -> e.kind in setOf(
                ActivityKind.SKILL_SELECTED, ActivityKind.SKILL_SWITCHED,
                ActivityKind.SKILL_IMPORTED)
            "AI switches" -> e.kind in setOf(
                ActivityKind.PROVIDER_SELECTED, ActivityKind.PROVIDER_SWITCHED)
            "Actions" -> e.kind in setOf(
                ActivityKind.ACTION_DONE, ActivityKind.ACTION_FAILED)
            "Problems" -> e.success == false ||
                e.kind in setOf(ActivityKind.TASK_BLOCKED, ActivityKind.QA_DEFECT)
            else -> true
        }
    }
    val todo = latestTodo?.let { TodoEngine.decode(it.todoEncoded) } ?: emptyList()
    val (done, total) = TodoEngine.progress(todo)

    LazyColumn(modifier.fillMaxSize().padding(DiveSpacing.md)) {
        item {
            GlassSectionTitle("Activity")
            Text(
                "What I actually did, step by step. Nothing here is made up.",
                style = MaterialTheme.typography.bodyMedium,
            )
            GlassCard(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm)) {
                Text(
                    if (status.running) "Working now" else "Not working right now",
                    style = MaterialTheme.typography.titleMedium,
                )
                status.task?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium)
                }
                Text(status.message, style = MaterialTheme.typography.bodySmall)
                if (total > 0) {
                    Text("$done of $total planned steps done",
                        style = MaterialTheme.typography.bodySmall)
                    todo.forEach { item ->
                        Text(
                            "${when (item.state.name) {
                                "COMPLETED" -> "✓"; "RUNNING" -> "●"
                                "BLOCKED", "FAILED" -> "⚠"; else -> "○"
                            }} ${item.description}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (status.running) {
                    FlowRow(
                        Modifier.fillMaxWidth().padding(top = DiveSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
                    ) {
                        OutlinedButton(onClick = { AgentRunner.pause() }) {
                            Text("Pause", maxLines = 1, softWrap = false)
                        }
                        Button(
                            onClick = { AgentRunner.stop() },
                            modifier = Modifier.padding(start = DiveSpacing.sm),
                        ) { Text("Stop everything", maxLines = 1, softWrap = false) }
                    }
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
            ) {
                filters.forEach { f ->
                    if (f == filter) {
                        Button(onClick = { filter = f },
                            modifier = Modifier.padding(end = DiveSpacing.xs)) {
                            Text(f, maxLines = 1, softWrap = false)
                        }
                    } else {
                        OutlinedButton(onClick = { filter = f },
                            modifier = Modifier.padding(end = DiveSpacing.xs)) {
                            Text(f, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
                Text(
                    "Nothing yet. Give me a task and every real step will appear here.",
                    modifier = Modifier.padding(vertical = DiveSpacing.md),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(shown, key = { it.id }) { event ->
            GlassCard(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs)) {
                Text(event.title, style = MaterialTheme.typography.titleSmall)
                if (event.detail.isNotBlank()) {
                    Text(event.detail, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        .format(Date(event.atMillis)) +
                        if (event.skillId.isNotBlank()) " · ${event.skillId}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
