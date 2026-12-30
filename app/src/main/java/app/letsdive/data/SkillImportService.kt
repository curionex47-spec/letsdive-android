package app.letsdive.data

import app.letsdive.core.skills.ArchiveInspector
import app.letsdive.core.skills.GitHubRef
import app.letsdive.core.skills.GitHubUrlParser
import app.letsdive.core.skills.ImportReview
import app.letsdive.core.skills.LicenceCheck
import app.letsdive.core.skills.MiniJson
import app.letsdive.core.skills.SkillManifest
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Phase E: GitHub paste-a-link import. Public repos only via official
 * GitHub API/raw hosts; commit pinned; content quarantined; untrusted.
 * Private repos need an authorised connection (never a pasted token).
 */
object SkillImportService {
    private fun get(url: String, maxBytes: Int = 2_000_000): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000; conn.readTimeout = 20_000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "LETSDIVE-Android")
        conn.instanceFollowRedirects = false
        val code = conn.responseCode
        require(code in 200..299) { "GitHub returned $code" }
        val bytes = conn.inputStream.use {
            app.letsdive.core.security.BoundedRead.bytes(
                it, maxBytes.toLong(),
            )
        } ?: throw IllegalStateException("file too large")
        return bytes.decodeToString()
    }

    suspend fun reviewGitHub(url: String): Result<ImportReview> =
        withContext(Dispatchers.IO) {
            runCatching {
                val ref = GitHubUrlParser.parse(url).getOrThrow()
                if (ref.rawFile) {
                    val text = get(GitHubUrlParser.rawUrl(ref, ref.ref, ref.path))
                    val skill = SkillManifest.fromJson(text).getOrThrow()
                    return@runCatching ImportReview(
                        source = url, sha256 = ArchiveInspector.sha256(text.toByteArray()),
                        files = listOf(ref.path), skills = listOf(skill),
                        licence = skill.licence,
                        problems = if (skill.licence == "UNKNOWN") {
                            listOf("licence unknown — permanent install blocked")
                        } else emptyList(),
                    )
                }
                val meta = MiniJson.parse(get(GitHubUrlParser.apiRepoUrl(ref))) as Map<*, *>
                val defaultBranch = meta["default_branch"] as? String ?: "main"
                val branch = ref.ref.ifBlank { defaultBranch }
                val branchMeta = MiniJson.parse(
                    get("https://api.github.com/repos/${ref.owner}/${ref.repo}/branches/" +
                        java.net.URLEncoder.encode(branch, "UTF-8")),
                ) as Map<*, *>
                val sha = ((branchMeta["commit"] as? Map<*, *>)?.get("sha") as? String)
                    ?: throw IllegalStateException("could not pin commit")
                val tree = MiniJson.parse(get(GitHubUrlParser.apiTreeUrl(ref, sha))) as Map<*, *>
                val paths = (tree["tree"] as? List<*>)?.mapNotNull {
                    (it as? Map<*, *>)?.get("path") as? String
                } ?: emptyList()
                val prefix = ref.path.trim('/')
                val relevant = paths.filter { p ->
                    (prefix.isBlank() || p.startsWith("$prefix/")) &&
                        (p.lowercase().endsWith("skill.json") ||
                            p.lowercase().endsWith("manifest.json") ||
                            p.lowercase().endsWith("skill.md") ||
                            p.lowercase().contains("license") ||
                            p.lowercase().contains("licence"))
                }.take(20)
                var licence = "UNKNOWN"
                val skills = mutableListOf<app.letsdive.core.skills.SkillDefinition>()
                val problems = mutableListOf<String>()
                for (path in relevant) {
                    val text = runCatching {
                        get(GitHubUrlParser.rawUrl(ref, sha, path))
                    }.getOrNull() ?: continue
                    val lower = path.lowercase()
                    if (lower.contains("license") || lower.contains("licence")) {
                        licence = LicenceCheck.detect(text)
                    } else {
                        SkillManifest.fromJson(text).fold(
                            onSuccess = { skills += it },
                            onFailure = { problems += "$path rejected: ${it.message}" },
                        )
                    }
                }
                if (skills.isEmpty()) {
                    problems += "no valid skill manifest found in this repository"
                }
                if (licence == "UNKNOWN") {
                    problems += "licence unknown — permanent install blocked until clarified"
                }
                ImportReview(
                    source = "$url @ ${sha.take(12)}",
                    sha256 = ArchiveInspector.sha256(sha.toByteArray()),
                    files = relevant, skills = skills.map {
                        it.copy(
                            provenance = "github ${ref.owner}/${ref.repo}@${sha.take(12)} (unreviewed)",
                            licence = if (it.licence == "UNKNOWN") licence else it.licence,
                        )
                    },
                    licence = licence, problems = problems.distinct(),
                )
            }
        }

    suspend fun reviewArchive(bytes: ByteArray, name: String): ImportReview =
        withContext(Dispatchers.IO) { ArchiveInspector.inspectZip(bytes, name) }
}
