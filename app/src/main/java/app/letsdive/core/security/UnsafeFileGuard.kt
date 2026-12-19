package app.letsdive.core.security

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Phase 9 unsafe-file guard (spec §12 archive quarantine / MIME spoofing).
 * Pure Kotlin, JVM-tested. Used before any import/extraction path reads
 * content: backup archives, skill packs, project attachments.
 * LETSDIVE never executes imported files; this guard additionally refuses
 * to even ingest executable/script-shaped or deceptively named files.
 */
object UnsafeFileGuard {
    /** Extensions that must never be ingested as documents/data. */
    val executableExtensions = setOf(
        "apk", "aab", "dex", "jar", "class", "exe", "dll", "so", "dylib",
        "bat", "cmd", "com", "msi", "dmg", "pkg", "deb", "rpm", "elf", "bin",
        "sh", "bash", "zsh", "ps1", "vbs", "js", "mjs", "jse", "wsf", "wsh",
        "scr", "pif", "gadget", "hta", "cpl", "ins", "isp", "lnk", "url",
        "reg", "scf", "sfx", "sys", "drv", "ocx", "vxd", "xapk", "apks",
    )

    data class Verdict(val safe: Boolean, val reason: String)

    private val SAFE = Verdict(true, "ok")

    /**
     * @param maxBytes hard cap; unknown size (null) is allowed only when the
     * caller reads through [BoundedRead] with the same cap.
     */
    fun check(
        name: String,
        mimeType: String? = null,
        sizeBytes: Long? = null,
        maxBytes: Long,
    ): Verdict {
        if (name.isBlank()) return Verdict(false, "empty file name")
        if (name.any { it.code < 0x20 || it.code == 0x7F }) {
            return Verdict(false, "control characters in file name")
        }
        if (name.contains('/') || name.contains('\\')) {
            return Verdict(false, "path separators in file name")
        }
        if (sizeBytes != null && sizeBytes < 0) return Verdict(false, "negative size")
        if (sizeBytes != null && sizeBytes > maxBytes) {
            return Verdict(false, "larger than ${maxBytes / 1024} KB guard")
        }
        val parts = name.trim().trimEnd('.').lowercase().split('.')
            .filter { it.isNotEmpty() }
        val ext = if (parts.size >= 2) parts.last() else ""
        if (ext in executableExtensions) {
            return Verdict(false, "executable/script extension .$ext is never ingested")
        }
        // Double extension: notes.txt.exe (final caught above) and the
        // deceptive reverse invoice.exe.txt / photo.apk.md.
        if (parts.size >= 3) {
            val inner = parts[parts.size - 2]
            if (inner in executableExtensions) {
                return Verdict(false, "double extension (.$inner.$ext) rejected")
            }
        }
        // MIME spoofing: executable MIME under a harmless name.
        val mime = mimeType?.lowercase()?.substringBefore(';')?.trim()
        if (mime != null && (
                mime == "application/vnd.android.package-archive" ||
                    mime == "application/x-msdownload" ||
                    mime == "application/x-executable" ||
                    mime == "application/x-sh" ||
                    mime == "text/x-shellscript"
                )
        ) {
            return Verdict(false, "executable MIME type $mime rejected")
        }
        return SAFE
    }

    /** Archive entry names additionally must be relative and traversal-free. */
    fun checkArchiveEntry(name: String, sizeBytes: Long?, maxBytes: Long): Verdict {
        if (name.startsWith("/") || name.startsWith("\\") ||
            Regex("^[A-Za-z]:").containsMatchIn(name)
        ) {
            return Verdict(false, "absolute archive path rejected: $name")
        }
        if (name.split('/', '\\').any { it == ".." }) {
            return Verdict(false, "path traversal rejected: $name")
        }
        return check(name.substringAfterLast('/').substringAfterLast('\\'),
            null, sizeBytes, maxBytes)
    }
}

/**
 * Bounded stream read: never materialises more than [maxBytes]+1 bytes, so
 * a zip bomb / hostile SAF file / oversized provider response cannot OOM
 * the app before a size check runs. Returns null when over the cap.
 */
object BoundedRead {
    fun bytes(input: InputStream, maxBytes: Long): ByteArray? {
        require(maxBytes in 1..(512L * 1024 * 1024)) { "cap out of range" }
        val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024).toInt())
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    fun text(input: InputStream, maxBytes: Long): String? =
        bytes(input, maxBytes)?.toString(Charsets.UTF_8)
}
