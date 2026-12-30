package app.letsdive.core.attachments

/**
 * Phase 11 attachment reading, pure logic. Files are read on this phone
 * and summarized into the task context. Honest limits: images are only
 * "seen" when a vision route is actually wired; PDFs are not silently
 * pretended-read; APKs are inspected, never installed; ZIPs are listed
 * and read under strict guards (traversal, duplicates, size caps —
 * Roadmap §12.4 / Prompt §12.4).
 */

enum class AttachmentKind { TEXT, ZIP, IMAGE, APK, PDF, OTHER }

object AttachmentClassifier {
    fun classify(displayName: String, mimeType: String?): AttachmentKind {
        val name = displayName.lowercase()
        val mime = mimeType?.lowercase().orEmpty()
        return when {
            name.endsWith(".apk") || mime == "application/vnd.android.package-archive" ->
                AttachmentKind.APK
            name.endsWith(".zip") || mime == "application/zip" ||
                mime == "application/x-zip-compressed" -> AttachmentKind.ZIP
            name.endsWith(".pdf") || mime == "application/pdf" -> AttachmentKind.PDF
            mime.startsWith("image/") || name.substringAfterLast('.', "") in
                setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic") ->
                AttachmentKind.IMAGE
            mime.startsWith("text/") || name.substringAfterLast('.', "") in
                setOf("md", "markdown", "txt", "json", "csv", "log", "xml", "yaml", "yml") ->
                AttachmentKind.TEXT
            else -> AttachmentKind.OTHER
        }
    }
}

object TextSummary {
    const val MAX_CHARS = 6_000

    /** Bounded, whitespace-tidied excerpt with an honest truncation note. */
    fun summarize(name: String, raw: String): String {
        val clean = raw.replace("\u0000", "").trim()
        if (clean.isEmpty()) return "$name: (empty file)"
        val lines = clean.lines().size
        val excerpt = if (clean.length <= MAX_CHARS) clean
            else clean.take(MAX_CHARS) + "\n…[truncated: ${clean.length} chars total, $lines lines]"
        return "$name (${clean.length} chars, $lines lines):\n$excerpt"
    }

    /** CSV: header + row count + first rows, so structure is visible. */
    fun summarizeCsv(name: String, raw: String): String {
        val rows = raw.lines().filter { it.isNotBlank() }
        if (rows.isEmpty()) return "$name: (empty CSV)"
        val head = rows.take(6).joinToString("\n") { it.take(300) }
        return "$name (CSV, ${rows.size} rows incl. header):\n$head" +
            if (rows.size > 6) "\n…[${rows.size - 6} more rows]" else ""
    }
}

data class ZipEntryInfo(val name: String, val sizeBytes: Long, val isDirectory: Boolean)

object ZipSummary {
    const val MAX_ENTRIES = 200
    const val MAX_TOTAL_BYTES = 64L * 1024 * 1024
    const val MAX_ENTRY_READ_BYTES = 256L * 1024

    /** Guard verdict for one entry name; null = safe to list/read. */
    fun entryProblem(name: String): String? = when {
        name.isBlank() -> "blank entry name"
        name.startsWith("/") || name.startsWith("\\") -> "absolute path"
        name.split('/', '\\').any { it == ".." } -> "path traversal"
        name.contains(':') && name.substringBefore(':').length == 1 -> "drive path"
        else -> null
    }

    fun summarize(name: String, entries: List<ZipEntryInfo>): String {
        val problems = entries.mapNotNull { e ->
            entryProblem(e.name)?.let { "${e.name} ($it)" }
        }
        val duplicates = entries.groupBy { it.name.lowercase() }
            .filterValues { it.size > 1 }.keys
        val total = entries.sumOf { it.sizeBytes.coerceAtLeast(0) }
        val listing = entries.take(60).joinToString("\n") { e ->
            "- ${e.name}${if (e.isDirectory) "/" else " (${e.sizeBytes} bytes)"}"
        }
        return buildString {
            append("$name (ZIP, ${entries.size} entries, $total bytes expanded):\n")
            append(listing)
            if (entries.size > 60) append("\n…[${entries.size - 60} more entries]")
            if (problems.isNotEmpty()) {
                append("\nUnsafe entries skipped: ").append(problems.joinToString(", "))
            }
            if (duplicates.isNotEmpty()) {
                append("\nDuplicate names: ").append(duplicates.joinToString(", "))
            }
            if (total > MAX_TOTAL_BYTES) {
                append("\nNote: expanded size over the safety cap; contents not read.")
            }
        }
    }

    fun readableTextEntry(entry: ZipEntryInfo): Boolean =
        !entry.isDirectory && entryProblem(entry.name) == null &&
            entry.sizeBytes in 1..MAX_ENTRY_READ_BYTES &&
            AttachmentClassifier.classify(entry.name, null) == AttachmentKind.TEXT
}

data class ApkInfo(
    val packageName: String?,
    val versionName: String?,
    val versionCode: Long?,
    val label: String?,
    val permissions: List<String> = emptyList(),
    val minSdk: Int? = null,
    val targetSdk: Int? = null,
)

object ApkSummary {
    /** Inspection only. This never installs or runs the APK. */
    fun summarize(name: String, info: ApkInfo?): String {
        if (info == null || info.packageName == null) {
            return "$name: could not be inspected as an Android app package. " +
                "It was NOT installed or run."
        }
        return buildString {
            append("$name (Android app package, inspected only — NOT installed):\n")
            info.label?.let { append("- Name: $it\n") }
            append("- Package: ${info.packageName}\n")
            info.versionName?.let { append("- Version: $it") }
            info.versionCode?.let { append(" (code $it)") }
            append("\n")
            info.minSdk?.let { append("- Needs Android API $it or newer\n") }
            info.targetSdk?.let { append("- Built for API $it\n") }
            if (info.permissions.isNotEmpty()) {
                append("- Asks for: ")
                append(info.permissions.take(20).joinToString(", ") {
                    it.substringAfterLast('.')
                })
                if (info.permissions.size > 20) {
                    append(" …and ${info.permissions.size - 20} more")
                }
            }
        }.trimEnd()
    }
}

object HonestLimits {
    fun image(name: String, visionAvailable: Boolean): String =
        if (visionAvailable) "$name: image sent to the vision route you enabled."
        else "$name: image attached but NOT inspected — no vision route is " +
            "enabled, so I cannot see inside it. I will not guess its contents."

    fun pdf(name: String): String =
        "$name: PDF attached. This build cannot reliably read PDF text yet, " +
            "so its contents are NOT inspected. Attach a .txt/.md copy if you " +
            "want me to read it."

    fun other(name: String, mimeType: String?): String =
        "$name: attached (${mimeType ?: "unknown type"}). Contents not read; " +
            "only its name and type are known."
}
