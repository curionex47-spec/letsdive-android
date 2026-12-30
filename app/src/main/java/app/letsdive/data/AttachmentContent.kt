package app.letsdive.data

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import app.letsdive.core.attachments.ApkInfo
import app.letsdive.core.attachments.ApkSummary
import app.letsdive.core.attachments.AttachmentClassifier
import app.letsdive.core.attachments.AttachmentKind
import app.letsdive.core.attachments.HonestLimits
import app.letsdive.core.attachments.TextSummary
import app.letsdive.core.attachments.ZipEntryInfo
import app.letsdive.core.attachments.ZipSummary
import app.letsdive.domain.AttachmentRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

/**
 * Phase 11: read attached files on-device and summarize them into the
 * task context. Bounded reads everywhere; ZIP entries are listed and
 * only small text entries read (never extracted to disk); APKs are
 * inspected via PackageManager archive info and never installed;
 * images/PDFs are honest about not being inspected when no vision /
 * PDF route exists.
 *
 * Vision hook: when the provider layer exposes an image route, pass a
 * [visionDescriber]; until then images report uninspected.
 */
object AttachmentContent {

    private const val MAX_TEXT_BYTES = 512 * 1024
    private const val MAX_APK_COPY_BYTES = 256L * 1024 * 1024

    suspend fun summarizeAll(
        context: Context,
        attachments: List<AttachmentRef>,
        visionDescriber: (suspend (AttachmentRef) -> String?)? = null,
    ): String {
        if (attachments.isEmpty()) return ""
        return withContext(Dispatchers.IO) {
            buildString {
                for (ref in attachments.take(10)) {
                    if (isNotEmpty()) append("\n\n")
                    append(
                        runCatching { summarizeOne(context, ref, visionDescriber) }
                            .getOrElse { e ->
                                "${ref.displayName}: could not be read (${e.javaClass.simpleName})."
                            },
                    )
                }
            }.take(16_000)
        }
    }

    private suspend fun summarizeOne(
        context: Context,
        ref: AttachmentRef,
        visionDescriber: (suspend (AttachmentRef) -> String?)?,
    ): String = when (AttachmentClassifier.classify(ref.displayName, ref.mimeType)) {
        AttachmentKind.TEXT -> {
            val text = readText(context, ref, MAX_TEXT_BYTES)
                ?: return "${ref.displayName}: could not be opened."
            if (ref.displayName.lowercase().endsWith(".csv")) {
                TextSummary.summarizeCsv(ref.displayName, text)
            } else {
                TextSummary.summarize(ref.displayName, text)
            }
        }
        AttachmentKind.ZIP -> summarizeZip(context, ref)
        AttachmentKind.APK -> ApkSummary.summarize(ref.displayName, inspectApk(context, ref))
        AttachmentKind.IMAGE -> {
            val described = visionDescriber?.invoke(ref)
            if (!described.isNullOrBlank()) {
                "${ref.displayName} (image): $described"
            } else {
                HonestLimits.image(ref.displayName, visionAvailable = false)
            }
        }
        AttachmentKind.PDF -> HonestLimits.pdf(ref.displayName)
        AttachmentKind.OTHER -> HonestLimits.other(ref.displayName, ref.mimeType)
    }

    private fun readText(context: Context, ref: AttachmentRef, maxBytes: Int): String? =
        context.contentResolver.openInputStream(Uri.parse(ref.uri))?.use { input ->
            val buffer = ByteArray(maxBytes)
            var read = 0
            while (read < maxBytes) {
                val n = input.read(buffer, read, maxBytes - read)
                if (n < 0) break
                read += n
            }
            String(buffer, 0, read, Charsets.UTF_8)
        }

    private fun summarizeZip(context: Context, ref: AttachmentRef): String {
        val entries = mutableListOf<ZipEntryInfo>()
        val textContents = mutableListOf<String>()
        var totalRead = 0L
        val stream = context.contentResolver.openInputStream(Uri.parse(ref.uri))
            ?: return "${ref.displayName}: could not be opened."
        ZipInputStream(stream.buffered()).use { zip ->
            while (entries.size < ZipSummary.MAX_ENTRIES) {
                val entry = zip.nextEntry ?: break
                val info = ZipEntryInfo(
                    name = entry.name,
                    sizeBytes = entry.size.coerceAtLeast(0),
                    isDirectory = entry.isDirectory,
                )
                entries += info
                // Read only small, safe text entries, in memory, capped.
                if (ZipSummary.readableTextEntry(info) &&
                    textContents.size < 5 &&
                    totalRead < ZipSummary.MAX_TOTAL_BYTES
                ) {
                    val bytes = zip.readBytesCapped(ZipSummary.MAX_ENTRY_READ_BYTES.toInt())
                    totalRead += bytes.size
                    textContents += TextSummary.summarize(
                        "  ${entry.name}", String(bytes, Charsets.UTF_8),
                    )
                }
                zip.closeEntry()
            }
        }
        if (entries.isEmpty()) return "${ref.displayName}: ZIP with no readable entries."
        return ZipSummary.summarize(ref.displayName, entries) +
            if (textContents.isEmpty()) ""
            else "\nText files inside:\n" + textContents.joinToString("\n")
    }

    private fun java.io.InputStream.readBytesCapped(cap: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var remaining = cap
        while (remaining > 0) {
            val n = read(buffer, 0, minOf(buffer.size, remaining))
            if (n < 0) break
            out.write(buffer, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    /** Copy to cache (bounded), ask PackageManager, delete. Never installs. */
    private fun inspectApk(context: Context, ref: AttachmentRef): ApkInfo? {
        val tmp = File(context.cacheDir, "inspect-${System.currentTimeMillis()}.apk")
        try {
            val copied = context.contentResolver.openInputStream(Uri.parse(ref.uri))
                ?.use { input ->
                    tmp.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            if (total > MAX_APK_COPY_BYTES) return null
                            output.write(buffer, 0, n)
                        }
                        total
                    }
                } ?: return null
            if (copied == 0L) return null
            val pm = context.packageManager
            val flags = PackageManager.GET_PERMISSIONS
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    tmp.absolutePath,
                    PackageManager.PackageInfoFlags.of(flags.toLong()),
                )
            } else {
                @Suppress("DEPRECATION") pm.getPackageArchiveInfo(tmp.absolutePath, flags)
            } ?: return null
            val appInfo = info.applicationInfo
            return ApkInfo(
                packageName = info.packageName,
                versionName = info.versionName,
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    info.longVersionCode
                } else {
                    @Suppress("DEPRECATION") info.versionCode.toLong()
                },
                label = appInfo?.let {
                    runCatching { pm.getApplicationLabel(it).toString() }.getOrNull()
                },
                permissions = info.requestedPermissions?.toList().orEmpty(),
                minSdk = appInfo?.minSdkVersion,
                targetSdk = appInfo?.targetSdkVersion,
            )
        } finally {
            runCatching { tmp.delete() }
        }
    }
}
