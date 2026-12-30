package app.letsdive.core.memory

import app.letsdive.core.provider.ChatJson
import app.letsdive.core.provider.JsonParser
import app.letsdive.core.provider.Redactor
import app.letsdive.core.security.BoundedRead
import app.letsdive.core.security.UnsafeFileGuard
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Phase 6 pure memory logic (spec §7): provider-independent memory owned by
 * LETSDIVE, selective bounded context assembly, secret redaction, provider
 * handoffs, checkpoint resume policy and checksum-verified backup archives.
 * No Android types here, so every rule is JVM-tested.
 */

enum class MemoryKind { PROFILE, PROJECT, SEMANTIC, EPISODIC, PROCEDURAL, PREFERENCE }

data class MemoryEntry(
    val id: Long = 0,
    val kind: MemoryKind = MemoryKind.SEMANTIC,
    val title: String,
    val body: String,
    val project: String = "",
    /** e.g. "owner", "agent-task", "import", "inferred". */
    val provenance: String = "owner",
    val confidence: Float = 1f,
    val userConfirmed: Boolean = true,
    val createdAtMillis: Long = 0,
    val updatedAtMillis: Long = 0,
)

/** Extra secret shapes beyond provider keys: credentials must never persist. */
object MemoryRedactor {
    private val patterns = listOf(
        Regex("""(?i)(password|passwd|pwd|otp|one[- ]?time code|recovery code|pin)\s*[:=]\s*\S+"""),
        Regex("""\b(?:\d[ -]?){13,19}\b"""), // card-number shaped digit runs
        Regex("""(?i)(secret|token)\s*[:=]\s*[A-Za-z0-9_\-\.]{8,}"""),
    )

    fun scrub(text: String): String =
        patterns.fold(Redactor.scrub(text)) { acc, r -> r.replace(acc, "[redacted]") }

    fun containsSecret(text: String): Boolean =
        Redactor.containsSecret(text) || patterns.any { it.containsMatchIn(text) }

    /** Returns a copy safe to store/export; titles and bodies are scrubbed. */
    fun sanitise(entry: MemoryEntry): MemoryEntry = entry.copy(
        title = scrub(entry.title).take(200),
        body = scrub(entry.body).take(8_000),
        project = scrub(entry.project).take(120),
    )
}

/**
 * Retrieval: structured filter + token relevance ranking. This is the
 * documented LIKE-fallback path (see docs/DATA_AND_MEMORY.md): Room LIKE
 * narrows candidates on device, this ranker orders them; no cloud
 * embeddings, no FTS table whose migration could not be device-verified.
 */
object MemorySearch {
    private val stop = setOf(
        "the", "a", "an", "and", "or", "to", "of", "in", "on", "for",
        "my", "me", "please", "with", "is", "it", "this", "that",
    )

    fun tokens(text: String): List<String> =
        text.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length > 2 && it !in stop }
            .distinct()

    fun score(query: String, entry: MemoryEntry): Int {
        val q = tokens(query)
        if (q.isEmpty()) return 0
        val title = tokens(entry.title).toSet()
        val body = tokens(entry.body).toSet()
        val project = tokens(entry.project).toSet()
        var s = 0
        for (t in q) {
            if (t in title) s += 5
            if (t in project) s += 4
            if (t in body) s += 2
            // Prefix match helps plurals/partial words without stemming deps.
            if (title.any { it.startsWith(t) || t.startsWith(it) }) s += 2
        }
        if (s > 0 && entry.userConfirmed) s += 1
        return s
    }

    fun search(
        query: String,
        entries: List<MemoryEntry>,
        limit: Int = 20,
    ): List<MemoryEntry> {
        if (query.isBlank()) {
            return entries.sortedByDescending { it.updatedAtMillis }.take(limit)
        }
        return entries.map { it to score(query, it) }
            .filter { it.second > 0 }
            .sortedWith(
                compareByDescending<Pair<MemoryEntry, Int>> { it.second }
                    .thenByDescending { it.first.updatedAtMillis },
            )
            .take(limit).map { it.first }
    }
}

/**
 * Selective context assembly (§7.5): only task-relevant memories, bounded
 * characters/entries, redacted, provenance-labelled. Fits small free-model
 * context windows; never dumps the whole store into a prompt.
 */
object ContextAssembler {
    const val MAX_CHARS = 2_400
    const val MAX_ENTRIES = 8

    fun assemble(
        task: String,
        entries: List<MemoryEntry>,
        maxChars: Int = MAX_CHARS,
        maxEntries: Int = MAX_ENTRIES,
    ): String {
        val ranked = MemorySearch.search(task, entries, limit = maxEntries * 3)
        if (ranked.isEmpty()) return ""
        val sb = StringBuilder("Relevant LETSDIVE memory (owner-owned, may be stale; verify on screen):")
        var used = 0
        for (e in ranked) {
            if (used >= maxEntries) break
            val line = "\n- [${e.kind.name.lowercase()}] " +
                MemoryRedactor.scrub(e.title) + ": " +
                MemoryRedactor.scrub(e.body).replace('\n', ' ').take(320) +
                " (source: ${e.provenance}" +
                (if (e.userConfirmed) ", owner-confirmed" else ", inferred") + ")"
            if (sb.length + line.length > maxChars) {
                val room = maxChars - sb.length
                if (room > 40) sb.append(line.take(room))
                break
            }
            sb.append(line)
            used++
        }
        return if (used == 0 && sb.length <= 80) "" else sb.toString().take(maxChars)
    }
}

/** Provider handoff (§7.4 ProviderHandoff): explicit state, never hidden reasoning. */
object HandoffGenerator {
    fun generate(
        task: String,
        fromProvider: String,
        toProvider: String,
        stepHistory: List<String>,
        memories: List<MemoryEntry>,
        nextActions: List<String>,
        atMillis: Long,
    ): String = buildString {
        append("# Provider handoff\n")
        append("Task: ").append(MemoryRedactor.scrub(task)).append('\n')
        append("From: ").append(fromProvider).append(" -> To: ").append(toProvider).append('\n')
        append("Generated (epoch ms): ").append(atMillis).append('\n')
        append("\n## Progress so far\n")
        if (stepHistory.isEmpty()) append("- No steps recorded yet.\n")
        stepHistory.takeLast(20).forEach {
            append("- ").append(MemoryRedactor.scrub(it).take(240)).append('\n')
        }
        append("\n## Relevant memory\n")
        val ctx = ContextAssembler.assemble(task, memories)
        append(if (ctx.isEmpty()) "- None matched.\n" else ctx + "\n")
        append("\n## Next actions\n")
        if (nextActions.isEmpty()) append("- Continue the task from the current screen; verify before acting.\n")
        nextActions.forEach { append("- ").append(MemoryRedactor.scrub(it)).append('\n') }
        append("\nNote: hidden provider reasoning is never transferred; this is explicit, auditable state only.\n")
    }
}

/** Persisted agent checkpoint; survives process death by construction (Room). */
data class AgentCheckpoint(
    val runId: String,
    val task: String,
    val status: String, // RUNNING/PAUSED/DONE/FAILED/STOPPED/STEP_LIMIT/...
    val step: Int,
    val history: List<String>,
    val providerId: String,
    val modelId: String,
    val updatedAtMillis: Long,
) {
    val checksum: String get() = sha256Hex(
        "$runId|$task|$status|$step|${history.joinToString("\n")}",
    )
}

object ResumePolicy {
    private val resumable = setOf(
        "RUNNING", "PAUSED", "STEP_LIMIT", "STALLED", "LOOP_DETECTED", "FAILED",
    )

    fun canResume(cp: AgentCheckpoint?): Boolean =
        cp != null && cp.status in resumable && cp.task.isNotBlank()

    /** History handed to the resumed loop: bounded, redacted, with a marker. */
    fun resumeHistory(cp: AgentCheckpoint): List<String> =
        cp.history.takeLast(16).map { MemoryRedactor.scrub(it).take(240) } +
            ("Resumed after interruption at step ${cp.step}; re-observe the " +
                "current screen before acting and do not repeat completed " +
                "external actions.")

    fun remainingSteps(cp: AgentCheckpoint, stepLimit: Int): Int =
        (stepLimit - cp.step).coerceIn(5, stepLimit.coerceAtLeast(5))
}

fun sha256Hex(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

/** LETSDIVE_HOME layout (§7.2), created inside the owner-picked SAF folder. */
object WorkspaceLayout {
    val folders = listOf(
        "00_CORE", "01_MEMORY/PROFILE", "01_MEMORY/PROJECTS",
        "01_MEMORY/SEMANTIC", "01_MEMORY/EPISODIC", "01_MEMORY/PROCEDURAL",
        "02_SESSIONS/conversations", "02_SESSIONS/provider_handoffs",
        "03_TASKS/active", "03_TASKS/completed", "03_TASKS/failed",
        "03_TASKS/checkpoints", "04_SKILLS/built_in", "04_SKILLS/user_created",
        "04_SKILLS/imported", "04_SKILLS/quarantined", "05_APPS/app_guides",
        "05_APPS/adapter_profiles", "06_WORKFLOWS", "07_KNOWLEDGE/research",
        "07_KNOWLEDGE/references", "08_ATTACHMENTS", "09_LOGS/actions",
        "09_LOGS/errors", "09_LOGS/performance", "09_LOGS/security",
        "10_BACKUPS", "11_CONFIG/providers", "11_CONFIG/permissions",
        "11_CONFIG/quotas", "12_CACHE", "reports",
    )

    /** Seed files written only when absent; never overwritten. */
    val seedFiles: Map<String, String> = mapOf(
        "00_CORE/IDENTITY.md" to "# LETSDIVE\n\nProvider-independent memory home. " +
            "Durable memory belongs to LETSDIVE, not to any model provider.\n",
        "00_CORE/SYSTEM_RULES.md" to "# System rules\n\n- Free routes only, never a surprise bill.\n" +
            "- Silent by default.\n- Never store passwords, OTPs or payment details here.\n",
        "00_CORE/USER_PREFERENCES.md" to "# User preferences\n\nOwner-confirmed preferences live in the app Memory screen; export them here via backup.\n",
        "00_CORE/SAFETY_POLICY.md" to "# Safety policy\n\nExternal send/post/submit/payment/delete always needs owner review. Secrets are never written to this folder.\n",
        "README.md" to "# LETSDIVE_HOME\n\nUser-visible workspace. Private indexes, checkpoints and encrypted keys stay in app-private storage; exports and backups land here. Uninstalling may remove app-private data — keep a backup in 10_BACKUPS.\n",
    )
}

/**
 * Backup archive (§7.6): zip of user-readable files + manifest.json with a
 * SHA-256 per file. Secrets are scrubbed before writing and excluded by
 * construction (callers pass non-secret records only). Restore verifies
 * every checksum, rejects path traversal and oversize entries, and returns
 * a preview before anything is applied.
 */
object BackupArchive {
    const val FORMAT_VERSION = 1
    const val MANIFEST = "manifest.json"
    const val MAX_ENTRIES = 200
    const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 32 * 1024 * 1024

    data class Preview(
        val formatVersion: Int,
        val createdAtMillis: Long,
        val files: List<String>,
        val totalBytes: Long,
        val checksumsOk: Boolean,
        val problems: List<String>,
    )

    fun create(files: Map<String, String>, createdAtMillis: Long): ByteArray {
        val clean = files.filterKeys { it != MANIFEST }
            .mapValues { MemoryRedactor.scrub(it.value) }
        val manifest = buildString {
            append("{\"format\":").append(FORMAT_VERSION)
            append(",\"createdAt\":").append(createdAtMillis)
            append(",\"files\":{")
            clean.entries.sortedBy { it.key }.forEachIndexed { i, (name, content) ->
                if (i > 0) append(',')
                append(ChatJson.quote(name)).append(':')
                    .append(ChatJson.quote(sha256Hex(content)))
            }
            append("}}")
        }
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(name: String, content: String) {
                val entry = ZipEntry(name)
                entry.time = createdAtMillis
                zip.putNextEntry(entry)
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put(MANIFEST, manifest)
            clean.entries.sortedBy { it.key }.forEach { (n, c) -> put(n, c) }
        }
        return out.toByteArray()
    }

    /** Reads + verifies; returns preview and (only if sound) file contents. */
    fun inspect(bytes: ByteArray): Pair<Preview, Map<String, String>> {
        val problems = mutableListOf<String>()
        val contents = linkedMapOf<String, String>()
        var total = 0L
        if (bytes.size > MAX_TOTAL_BYTES + MAX_ENTRY_BYTES) {
            problems += "archive file too large"
            return Preview(-1, 0L, emptyList(), bytes.size.toLong(), false, problems) to emptyMap()
        }
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    val guard = UnsafeFileGuard.checkArchiveEntry(
                        name, entry.size.takeIf { it >= 0 }, MAX_ENTRY_BYTES.toLong(),
                    )
                    when {
                        contents.size >= MAX_ENTRIES ->
                            problems += "too many entries"
                        name in contents ->
                            problems += "duplicate entry rejected: $name"
                        !guard.safe ->
                            problems += "unsafe entry rejected: $name (${guard.reason})"
                        else -> {
                            // Bounded read: a zip bomb never materialises
                            // beyond the cap before rejection (Phase 9).
                            val data = BoundedRead.bytes(zip, MAX_ENTRY_BYTES.toLong())
                            if (data == null) {
                                problems += "entry too large: $name"
                            } else {
                                total += data.size
                                if (total > MAX_TOTAL_BYTES) {
                                    problems += "archive too large"
                                } else {
                                    contents[name] = data.toString(Charsets.UTF_8)
                                }
                            }
                        }
                    }
                    entry = zip.nextEntry
                }
            }
        } catch (e: Exception) {
            problems += "unreadable archive: ${e.message}"
        }
        var version = -1
        var createdAt = 0L
        val manifestRaw = contents[MANIFEST]
        if (manifestRaw == null) {
            problems += "manifest.json missing"
        } else {
            val parsed = runCatching { JsonParser(manifestRaw).parseValue() }.getOrNull()
                as? Map<*, *>
            if (parsed == null) {
                problems += "manifest.json is not valid JSON"
            } else {
                version = (parsed["format"] as? Number)?.toInt() ?: -1
                createdAt = (parsed["createdAt"] as? Number)?.toLong() ?: 0L
                if (version != FORMAT_VERSION) {
                    problems += "unsupported format version $version"
                }
                val expected = parsed["files"] as? Map<*, *> ?: emptyMap<Any, Any>()
                for ((name, hash) in expected) {
                    val content = contents[name as? String]
                    if (content == null) {
                        problems += "missing file: $name"
                    } else if (sha256Hex(content) != hash) {
                        problems += "checksum mismatch: $name"
                    }
                }
                for (name in contents.keys) {
                    if (name != MANIFEST && name !in expected.keys) {
                        problems += "unlisted file: $name"
                    }
                }
            }
        }
        val preview = Preview(
            formatVersion = version,
            createdAtMillis = createdAt,
            files = contents.keys.filter { it != MANIFEST }.sorted(),
            totalBytes = total,
            checksumsOk = problems.isEmpty(),
            problems = problems,
        )
        return preview to if (problems.isEmpty()) {
            contents.filterKeys { it != MANIFEST }
        } else {
            emptyMap()
        }
    }
}
