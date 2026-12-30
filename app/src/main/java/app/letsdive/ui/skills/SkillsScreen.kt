package app.letsdive.ui.skills

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
@OptIn(ExperimentalLayoutApi::class)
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
    var confirmDelete by remember { mutableStateOf<SkillDefinition?>(null) }
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var detail by remember { mutableStateOf<SkillDefinition?>(null) }
    var githubUrl by remember { mutableStateOf("") }
    var showGithub by remember { mutableStateOf(false) }
    val shownSkills = skills.filter { skill ->
        val matchesSearch = search.isBlank() ||
            skill.name.contains(search, true) || skill.purpose.contains(search, true) ||
            skill.category.contains(search, true) ||
            skill.triggers.any { it.contains(search, true) }
        val matchesFilter = when (filter) {
            "Built-in" -> skill.trust.name == "BUILT_IN"
            "Approved" -> skill.trust.name == "APPROVED"
            "Waiting for review" -> skill.trust.name in setOf("QUARANTINED", "DRAFT", "TESTING")
            "Imported" -> "import" in skill.provenance.lowercase() ||
                "github" in skill.provenance.lowercase()
            "Learned" -> skill.id.startsWith("learned.")
            "Off" -> skill.trust.name == "DISABLED" || !skill.enabled
            "Old" -> skill.trust.name == "STALE"
            else -> true
        }
        matchesSearch && matchesFilter
    }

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
    val archiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) scope.launch {
            message = "Checking that pack safely…"
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use {
                        app.letsdive.core.security.BoundedRead.bytes(it, 20_000_000)
                    }
                }.getOrNull()
            }
            if (bytes == null) {
                message = "Could not read that file, or it is over the 20 MB limit."
            } else {
                val review = app.letsdive.data.SkillImportService
                    .reviewArchive(bytes, uri.lastPathSegment ?: "skill pack")
                val decision = app.letsdive.core.skills.AcquisitionGate
                    .decide(review, app.letsdive.core.skills.AcquisitionPolicy())
                if (decision == app.letsdive.core.skills
                        .AcquisitionDecision.REJECT
                ) {
                    message = "Import rejected — nothing was saved.\n" +
                        review.summary()
                } else {
                    review.skills.forEach { repo.saveImported(it) }
                    message = review.summary()
                }
            }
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
                "I choose and combine skills automatically — you never have to pick. " +
                    "Manage, import and review them here. New skills wait for your OK " +
                    "before they can do anything.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                search, { search = it }, label = { Text("Search skills", maxLines = 1, softWrap = false) },
                modifier = Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm),
                singleLine = true,
            )
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
            ) {
                listOf("All", "Built-in", "Approved", "Waiting for review").forEach { f ->
                    if (f == filter) Button(onClick = { filter = f },
                        modifier = Modifier.padding(end = DiveSpacing.xs)) { Text(f, maxLines = 1, softWrap = false) }
                    else OutlinedButton(onClick = { filter = f },
                        modifier = Modifier.padding(end = DiveSpacing.xs)) { Text(f, maxLines = 1, softWrap = false) }
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
            ) {
                listOf("Imported", "Learned", "Off", "Old").forEach { f ->
                    if (f == filter) Button(onClick = { filter = f },
                        modifier = Modifier.padding(end = DiveSpacing.xs)) { Text(f, maxLines = 1, softWrap = false) }
                    else OutlinedButton(onClick = { filter = f },
                        modifier = Modifier.padding(end = DiveSpacing.xs)) { Text(f, maxLines = 1, softWrap = false) }
                }
            }
            Text("${shownSkills.size} of ${skills.size} skills",
                style = MaterialTheme.typography.bodySmall)
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            FlowRow(
                Modifier.fillMaxWidth().padding(vertical = DiveSpacing.sm),
                horizontalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(DiveSpacing.sm),
            ) {
                Button(onClick = { archiveLauncher.launch(arrayOf("application/zip", "*/*")) }) { Text("Import pack", maxLines = 1, softWrap = false) }
                OutlinedButton(
                    onClick = { showGithub = true },
                    modifier = Modifier.padding(start = DiveSpacing.sm),
                ) { Text("Import from GitHub", maxLines = 1, softWrap = false) }
                OutlinedButton(
                    onClick = { exportLauncher.launch("letsdive-skills.txt") },
                    modifier = Modifier.padding(start = DiveSpacing.sm),
                ) { Text("Export pack", maxLines = 1, softWrap = false) }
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
            }) { Text("Save skills to my folder", maxLines = 1, softWrap = false) }
        }
        items(shownSkills, key = { it.id }) { skill ->
            app.letsdive.ui.designsystem.GlassCard(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs)) {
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
                    Text(
                        "${skill.category} · " +
                            if (skill.usable) "I can use this automatically" else "not in use",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(DiveSpacing.xs),
                    ) {
                        if (skill.trust == SkillTrust.QUARANTINED ||
                            skill.trust == SkillTrust.DRAFT || skill.trust == SkillTrust.STALE
                        ) {
                            Button(onClick = {
                                scope.launch { repo.setTrust(skill, SkillTrust.APPROVED) }
                            }) { Text("Approve", maxLines = 1, softWrap = false) }
                            TextButton(onClick = {
                                scope.launch { repo.setTrust(skill, SkillTrust.REJECTED) }
                            }) { Text("Reject", maxLines = 1, softWrap = false) }
                        }
                        if (skill.usable) {
                            TextButton(onClick = {
                                scope.launch { repo.setTrust(skill, SkillTrust.DISABLED) }
                            }) { Text("Disable", maxLines = 1, softWrap = false) }
                        }
                        TextButton(onClick = { detail = skill }) { Text("Details", maxLines = 1, softWrap = false) }
                        TextButton(onClick = { editing = skill }) { Text("Edit", maxLines = 1, softWrap = false) }
                        TextButton(onClick = { confirmDelete = skill }) {
                            Text("Delete", maxLines = 1, softWrap = false)
                        }
                    }
            }
        }
        item {
            SectionTitle("Apps I know")
            if (adapters.isEmpty()) {
                Text(
                    "Nothing yet — I learn each app as I work in it.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        items(adapters, key = { it.packageName }) { adapter ->
            app.letsdive.ui.designsystem.GlassCard(Modifier.fillMaxWidth().padding(vertical = DiveSpacing.xs)) {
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
                                message = "Checked again. Please re-approve any old skills above."
                            }
                        }) { Text("Check again", maxLines = 1, softWrap = false) }
                    }
            }
        }
    }

    if (showGithub) {
        AlertDialog(
            onDismissRequest = { showGithub = false },
            title = { Text("Import from GitHub", maxLines = 1, softWrap = false) },
            text = {
                Column {
                    Text("Paste a public GitHub link. I will fetch, check the licence " +
                        "and safety, and keep it waiting for your OK. Nothing runs by itself.")
                    OutlinedTextField(
                        githubUrl, { githubUrl = it },
                        label = { Text("GitHub link", maxLines = 1, softWrap = false) }, singleLine = false,
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val url = githubUrl; showGithub = false
                    message = "Fetching and checking that link…"
                    scope.launch {
                        message = app.letsdive.data.SkillImportService
                            .reviewGitHub(url).fold(
                                onSuccess = { review ->
                                    val decision = app.letsdive.core.skills
                                        .AcquisitionGate.decide(
                                            review,
                                            app.letsdive.core.skills
                                                .AcquisitionPolicy(),
                                        )
                                    if (decision == app.letsdive.core.skills
                                            .AcquisitionDecision.REJECT
                                    ) {
                                        "Import rejected — nothing was saved.\n" +
                                            review.summary()
                                    } else {
                                        review.skills.forEach {
                                            repo.saveImported(it)
                                        }
                                        review.summary()
                                    }
                                },
                                onFailure = { "Import failed: ${it.message}" },
                            )
                    }
                }) { Text("Fetch and check", maxLines = 1, softWrap = false) }
            },
            dismissButton = {
                TextButton(onClick = { showGithub = false }) { Text("Cancel", maxLines = 1, softWrap = false) }
            },
        )
    }
    detail?.let { skill ->
        AlertDialog(
            onDismissRequest = { detail = null },
            title = { Text("${skill.name} · v${skill.versionLabel}", maxLines = 1, softWrap = false) },
            text = {
                Column {
                    Text("${skill.trust} · risk ${skill.risk} · ${skill.category}")
                    Text(skill.purpose)
                    Text("From: ${skill.provenance} · Licence: ${skill.licence}")
                    Text("Works when: ${skill.triggers.joinToString(", ")}")
                    if (skill.negativeTriggers.isNotEmpty()) {
                        Text("Not for: ${skill.negativeTriggers.joinToString(", ")}")
                    }
                    skill.steps.forEachIndexed { i, st -> Text("${i + 1}. $st") }
                    Text("Done when: ${skill.verification.joinToString("; ")}")
                    Text("Worked ${skill.successCount} times, failed ${skill.failureCount} times.")
                }
            },
            confirmButton = {
                Button(onClick = { detail = null }) { Text("Close", maxLines = 1, softWrap = false) }
            },
        )
    }
    confirmDelete?.let { skill ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this skill?") },
            text = {
                Text(
                    "\"${skill.name}\" will be removed. " +
                        if (skill.trust == SkillTrust.BUILT_IN) {
                            "Built-in skills come back on next launch; use Disable to keep it off."
                        } else {
                            "This cannot be undone."
                        },
                )
            },
            confirmButton = {
                Button(onClick = {
                    scope.launch { repo.delete(skill.id) }
                    confirmDelete = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Cancel") }
            },
        )
    }
    editing?.let { skill ->
        var name by remember(skill.id) { mutableStateOf(skill.name) }
        var steps by remember(skill.id) { mutableStateOf(skill.steps.joinToString("\n")) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Edit skill", maxLines = 1, softWrap = false) },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name", maxLines = 1, softWrap = false) })
                    OutlinedTextField(
                        steps, { steps = it }, label = { Text("Steps (one per line)", maxLines = 1, softWrap = false) },
                        minLines = 4,
                    )
                    Text(
                        "Editing bumps the version. An approved or built-in skill goes back to draft for your review before I use it again.",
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
                                // Edited steps are unreviewed steps:
                                // approved/built-in trust does not carry.
                                trust = if (skill.trust == SkillTrust.APPROVED ||
                                    skill.trust == SkillTrust.BUILT_IN
                                ) {
                                    SkillTrust.DRAFT
                                } else {
                                    skill.trust
                                },
                            ),
                        )
                    }
                    editing = null
                }) { Text("Save v${skill.version + 1}", maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel", maxLines = 1, softWrap = false) } },
        )
    }
}
