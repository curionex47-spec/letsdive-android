package app.letsdive.core.skills

import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Phase E/G (§9-§13): discovery, archive + GitHub import, quarantine,
 * licence checks, declarative plugins. All external content is untrusted
 * data. Nothing imported executes or controls apps without owner trust.
 */
data class AcquisitionPolicy(
    val autoDiscover: Boolean = true,
    val allowGitHubDiscovery: Boolean = false,
    val allowTaskScopedAfterChecks: Boolean = false,
    val allowPermanentInstall: Boolean = false,
    val allowExecutablePlugins: Boolean = false,
    val requireApprovalNewPermissions: Boolean = true,
    val requireApprovalHighRisk: Boolean = true,
)

data class SkillNeed(
    val capability: String,
    val description: String,
    val taskId: String,
    val createdAtMillis: Long,
)

data class ImportReview(
    val source: String,
    val sha256: String,
    val files: List<String>,
    val skills: List<SkillDefinition>,
    val licence: String,
    val problems: List<String>,
    val scanStatus: String = "NOT_SCANNED (no scanner on device; static checks only)",
) {
    val acceptableForQuarantine: Boolean get() = skills.isNotEmpty()
    fun summary(): String = buildString {
        append("Source: $source\nSHA-256: ${sha256.take(16)}…\n")
        append("Files: ${files.size}. Skills found: ${skills.size}. Licence: $licence.\n")
        append("Scan: $scanStatus.\n")
        if (problems.isEmpty()) append("No structural problems found. Still quarantined until you approve.")
        else append("Problems:\n" + problems.joinToString("\n") { "- $it" })
    }
}

object ArchiveInspector {
    const val MAX_FILES = 200
    const val MAX_EXPANDED = 20_000_000L
    const val MAX_RATIO = 100
    private val executableExt = setOf(
        "apk", "dex", "jar", "so", "dll", "exe", "sh", "bat", "ps1", "com", "msi",
    )

    fun inspectZip(bytes: ByteArray, source: String): ImportReview {
        val problems = mutableListOf<String>()
        val files = mutableListOf<String>()
        val manifests = mutableListOf<String>()
        var licence = "UNKNOWN"
        var expanded = 0L
        val seenLower = mutableSetOf<String>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    val name = entry.name
                    files += name
                    if (files.size > MAX_FILES) problems += "too many files (>$MAX_FILES)"
                    if (name.startsWith("/") || name.startsWith("\\") ||
                        name.contains("../") || name.contains("..\\") ||
                        Regex("^[A-Za-z]:").containsMatchIn(name)
                    ) problems += "unsafe path: $name"
                    if (!seenLower.add(name.lowercase())) {
                        problems += "duplicate/case-colliding name: $name"
                    }
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext in executableExt) {
                        problems += "executable file in skill pack: $name (plugin path required)"
                    }
                    if (ext == "zip" || ext == "skillpack") {
                        problems += "nested archive not allowed: $name"
                    }
                    // Bounded read: a zip bomb entry is cut off at
                    // the remaining budget, never fully inflated.
                    val remaining = (MAX_EXPANDED - expanded)
                        .coerceAtLeast(0)
                    val data = app.letsdive.core.security.BoundedRead
                        .bytes(zip, remaining + 1) ?: ByteArray(0)
                    if (data.size > remaining) {
                        problems += "expanded size over limit"
                    }
                    expanded += data.size
                    if (expanded > MAX_EXPANDED) problems += "expanded size over limit"
                    if (bytes.isNotEmpty() && expanded / maxOf(1, bytes.size) > MAX_RATIO) {
                        problems += "suspicious compression ratio (possible archive bomb)"
                    }
                    val lower = name.lowercase()
                    when {
                        lower.endsWith("skill.json") || lower.endsWith("manifest.json") ||
                            lower.endsWith("skill.md") ->
                            manifests += data.decodeToString()
                        lower.contains("license") || lower.contains("licence") ||
                            lower.endsWith("copying") ->
                            licence = LicenceCheck.detect(data.decodeToString())
                    }
                    entry = zip.nextEntry
                }
            }
        }.onFailure { problems += "could not read archive: ${it.message}" }
        if (manifests.isEmpty()) problems += "no skill manifest (skill.json / SKILL.md) found"
        val skills = manifests.flatMap { text ->
            SkillManifest.fromJson(text).fold(
                onSuccess = { listOf(it.copy(licence = if (it.licence == "UNKNOWN") licence else it.licence)) },
                onFailure = { problems += "manifest rejected: ${it.message}"; emptyList() },
            )
        }
        if (licence == "UNKNOWN") {
            problems += "licence unknown — permanent install blocked until clarified"
        }
        return ImportReview(source, sha256(bytes), files, skills, licence, problems.distinct())
    }

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}

object LicenceCheck {
    fun detect(text: String): String {
        val t = text.lowercase()
        return when {
            "apache license" in t && "version 2" in t -> "Apache-2.0"
            "mit license" in t || "permission is hereby granted, free of charge" in t -> "MIT"
            "gnu general public license" in t && "version 3" in t -> "GPL-3.0"
            "gnu general public license" in t -> "GPL-2.0"
            "bsd 3-clause" in t -> "BSD-3-Clause"
            "bsd 2-clause" in t -> "BSD-2-Clause"
            "mozilla public license" in t -> "MPL-2.0"
            "creative commons" in t -> "CC (see file)"
            else -> "UNKNOWN"
        }
    }
    fun permanentInstallAllowed(spdx: String): Boolean =
        spdx in setOf("Apache-2.0", "MIT", "BSD-3-Clause", "BSD-2-Clause", "MPL-2.0")
}

data class GitHubRef(
    val owner: String, val repo: String,
    val ref: String = "", val path: String = "", val rawFile: Boolean = false,
)

object GitHubUrlParser {
    fun parse(url: String): Result<GitHubRef> = runCatching {
        val u = url.trim()
        require(u.startsWith("https://")) { "only https GitHub links are accepted" }
        require('@' !in u && '?' !in u && '#' !in u && '%' !in u) {
            "link contains characters that are not accepted"
        }
        require(".." !in u) { "link contains a path traversal segment" }
        val host = u.removePrefix("https://").substringBefore('/')
        require(host == "github.com" || host == "raw.githubusercontent.com") {
            "not a GitHub link (host: $host)"
        }
        val parts = u.removePrefix("https://$host/").split('/').filter { it.isNotBlank() }
        require(parts.size >= 2) { "link must include owner and repository" }
        val owner = parts[0]; val repo = parts[1].removeSuffix(".git")
        require(Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})").matches(owner) &&
            Regex("[A-Za-z0-9_.-]{1,100}").matches(repo) &&
            repo != "." && repo != "..") { "invalid owner/repository" }
        when {
            host == "raw.githubusercontent.com" -> {
                require(parts.size >= 4) { "raw link needs owner/repo/ref/path" }
                GitHubRef(owner, repo, parts[2], parts.drop(3).joinToString("/"), rawFile = true)
            }
            parts.size >= 4 && parts[2] in setOf("tree", "blob") ->
                GitHubRef(owner, repo, parts[3], parts.drop(4).joinToString("/"),
                    rawFile = parts[2] == "blob")
            parts.size >= 4 && parts[2] == "releases" ->
                GitHubRef(owner, repo, parts.getOrElse(3) { "" })
            else -> GitHubRef(owner, repo)
        }
    }
    fun apiRepoUrl(r: GitHubRef) = "https://api.github.com/repos/${r.owner}/${r.repo}"
    fun apiTreeUrl(r: GitHubRef, sha: String) =
        "https://api.github.com/repos/${r.owner}/${r.repo}/git/trees/$sha?recursive=1"
    fun rawUrl(r: GitHubRef, sha: String, path: String) =
        "https://raw.githubusercontent.com/${r.owner}/${r.repo}/$sha/$path"
}

/** Discovery decision: what may happen to a candidate under policy. */
enum class AcquisitionDecision { QUARANTINE_ONLY, TASK_SCOPED_ALLOWED, PERMANENT_ALLOWED, REJECT }

object AcquisitionGate {
    fun decide(review: ImportReview, policy: AcquisitionPolicy): AcquisitionDecision {
        if (review.skills.isEmpty()) return AcquisitionDecision.REJECT
        if (review.problems.any { "executable" in it || "unsafe path" in it }) {
            return AcquisitionDecision.REJECT
        }
        val highRisk = review.skills.any { it.risk.ordinal >= SkillRisk.HIGH.ordinal }
        if (highRisk && policy.requireApprovalHighRisk) {
            return AcquisitionDecision.QUARANTINE_ONLY
        }
        if (policy.allowPermanentInstall &&
            LicenceCheck.permanentInstallAllowed(review.licence)
        ) return AcquisitionDecision.PERMANENT_ALLOWED
        if (policy.allowTaskScopedAfterChecks) return AcquisitionDecision.TASK_SCOPED_ALLOWED
        return AcquisitionDecision.QUARANTINE_ONLY
    }
}

/** Declarative plugins (§12): manifest only, NO arbitrary code execution. */
data class PluginManifest(
    val id: String, val name: String, val version: String,
    val publisher: String, val licence: String,
    val permissions: List<String>, val networkHosts: List<String>,
    val declarativeActions: List<String>, val containsExecutableCode: Boolean,
    val sha256: String = "",
)

object PluginGate {
    fun validate(p: PluginManifest, policy: AcquisitionPolicy): List<String> = buildList {
        if (!Regex("[a-z0-9][a-z0-9._-]{2,63}").matches(p.id)) add("invalid plugin id")
        if (p.publisher.isBlank()) add("publisher required")
        if (p.licence == "UNKNOWN") add("licence unknown")
        if (p.containsExecutableCode) {
            add("executable plugins are not run inside LETSDIVE; " +
                "declarative plugins only until a safe sandbox exists")
            if (!policy.allowExecutablePlugins) add("executable plugins are off in settings")
        }
        val unknown = p.declarativeActions.filter { it !in SkillCapabilities.KNOWN }
        if (unknown.isNotEmpty()) add("undeclared/unknown actions: ${unknown.joinToString()}")
        if (p.networkHosts.any { !it.contains('.') || it.startsWith("http") }) {
            add("network hosts must be plain hostnames")
        }
    }
}
