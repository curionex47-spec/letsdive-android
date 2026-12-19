package app.letsdive.ui.skills

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.letsdive.core.skills.SkillDefinition
import app.letsdive.core.skills.SkillTrust
import app.letsdive.data.LetsdiveDatabase
import app.letsdive.data.SettingsRepository
import app.letsdive.data.SkillRepository
import app.letsdive.data.WorkspaceManager
import app.letsdive.data.toDomain
import app.letsdive.ui.designsystem.DiveSpacing
import app.letsdive.ui.designsystem.GlassSectionTitle as SectionTitle
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Skills & adapters center (Phase 8, spec §11): built-in / approved /
 * quarantined / draft-learned skills with review gate; import stays
 * quarantined until owner approves; stale adapters need revalidation.
 * Skills are guidance data — execution is always verified per step.
 */
@Composable
fun SkillsScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { SkillRepository(LetsdiveDatabase.get(context).skillDao()) }
    val settings by remember { SettingsRepository(context) }.settings.collectAsState(initial = null)
    val skillEntities by repo.observeSkills().collectAsState(initial = emptyList())
    val adapterEntities by repo.observeAdapters().collectAsState(initial = emptyList())
    val skills = skillEntities.mapNotNull { it.toDomain() }
    val adapters = adapterEntities.map { it.toDomain() }
    var message by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<SkillDefinition?>(null) }

    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { repo.ensureBuiltIns() } }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        app.letsdive.core.security.BoundedRead.text(it, 1_000_000)
                    }
                }.getOrNull()
            }
            message = if (text == null) "Could not read that file."
            else repo.importPack(text).fold(
                onSuccess = { "Imported $it skill(s) into QUARANTINE — review below before approving." },
                onFailure = { "Import rejected: ${it.message}" },
            )
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) scope.launch {
            val pack = repo.exportPack()
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(pack.toByteArray()) }
                    true
                }.getOrDefault(false)
            }
            message = if (ok) "Skill pack exported (checksum included)." else "Export failed."
        }
    }

    LazyColumn(modifier.fillMaxSize().padding(DiveSpacing.md)) {
        item {
            SectionTitle("Skills")
            Text(
                "Reusable workflow guides. Imported and learned skills stay quarantined/draft " +
                    "until you approve them. Stale skills never control an app.",
                style = MaterialTheme.typography.bodyMedium,
            )
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Row(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm)) {
                Button(onClick = { importLauncher.launch(arrayOf("text/*", "*/*")) }) { Text("Import pack") }
                OutlinedButton(
                    onClick = { exportLauncher.launch("letsdive-skills.txt") },
                    modifier = Modifier.padding(start = DiveSpacing.sm),
                ) { Text("Export pack") }
            }
            OutlinedButton(onClick = {
                scope.launch {
                    val uri = settings?.workspaceUri
                    message = if (uri.isNullOrBlank()) {
                        "Pick LETSDIVE_HOME in Memory first to export there."
                    } else {
                        val pack = repo.exportPack()
                        withContext(Dispatchers.IO) {
                            WorkspaceManager.writeTextFile(context, uri, "04_SKILLS/skills-export.txt", pack)
                        }
                    }
                }
            }) { Text("Export to LETSDIVE_HOME/04_SKILLS") }
        }
        items(skills, key = { it.id }) { skill ->
            Card(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs)) {
                Column(Modifier.padding(DiveSpacing.md)) {
                    Text("${skill.name}  ·  v${skill.version}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${skill.trust} · risk ${skill.risk} · ${skill.provenance}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(skill.purpose, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Triggers: ${skill.triggers.joinToString(", ")} · " +
                            "✓${skill.successCount} ✗${skill.failureCount}" +
                            if (skill.lastValidatedAtMillis > 0) {
                                " · validated ${DateFormat.getDateInstance().format(Date(skill.lastValidatedAtMillis))}"
                            } else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    skill.steps.forEachIndexed { i, st ->
                        Text("${i + 1}. $st", style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth()) {
                        if (skill.trust == SkillTrust.QUARANTINED ||
                            skill.trust == SkillTrust.DRAFT || skill.trust == SkillTrust.STALE
                        ) {
                            Button(onClick = {
                                scope.launch { repo.setTrust(skill, SkillTrust.APPROVED) }
                            }) { Text("Approve") }
                            TextButton(onClick = {
                                scope.launch { repo.setTrust(skill, SkillTrust.REJECTED) }
                            }) { Text("Reject") }
                        }
                        if (skill.usable) {
                            TextButton(onClick = {
                                scope.launch { repo.setTrust(skill, SkillTrust.DISABLED) }
                            }) { Text("Disable") }
                        }
                        TextButton(onClick = { editing = skill }) { Text("Edit") }
                        TextButton(onClick = {
                            scope.launch { repo.delete(skill.id) }
                        }) { Text("Delete") }
                    }
                }
            }
        }
        item {
            SectionTitle("App adapters")
            if (adapters.isEmpty()) {
                Text(
                    "No adapters yet — they are recorded automatically as the agent " +
                        "acts in apps, with selector hit/miss drift tracking.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(adapters, key = { it.packageName }) { adapter ->
            Card(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs)) {
                Column(Modifier.padding(DiveSpacing.md)) {
                    Text(adapter.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${adapter.packageName} · hits ${adapter.selectorHits} · " +
                            "misses ${adapter.selectorMisses}" +
                            if (adapter.stale) " · STALE — revalidate before trusting" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (adapter.stale) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    if (adapter.stale) {
                        Button(onClick = {
                            scope.launch {
                                repo.revalidateAdapter(adapter)
                                message = "Adapter revalidated; counters reset. " +
                                    "Re-approve any stale skills above."
                            }
                        }) { Text("Revalidate") }
                    }
                }
            }
        }
    }

    editing?.let { skill ->
        var name by remember(skill.id) { mutableStateOf(skill.name) }
        var steps by remember(skill.id) { mutableStateOf(skill.steps.joinToString("\n")) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit skill") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") })
                    OutlinedTextField(
                        steps, { steps = it }, label = { Text("Steps (one per line)") },
                        minLines = 4,
                    )
                    Text(
                        "Editing bumps the version and keeps trust state.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch {
                        repo.save(
                            skill.copy(
                                name = name.ifBlank { skill.name },
                                steps = steps.lines().map { it.trim() }.filter { it.isNotBlank() }
                                    .ifEmpty { skill.steps },
                                version = skill.version + 1,
                            ),
                        )
                    }
                    editing = null
                }) { Text("Save v${skill.version + 1}") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}
