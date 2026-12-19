package app.letsdive.core.security

import app.letsdive.core.memory.BackupArchive
import app.letsdive.core.project.AttachmentInput
import app.letsdive.core.project.AttachmentInventory
import app.letsdive.core.project.InspectionState
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 9 archive quarantine / unsafe-file rejection (spec §16 Phase 9.3). */
class UnsafeFileGuardTest {

    private fun zipOf(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test fun executableAndScriptExtensionsRejected() {
        for (name in listOf("evil.apk", "run.sh", "x.exe", "a.jar", "b.ps1", "c.dex")) {
            assertFalse(name, UnsafeFileGuard.check(name, null, 10, 1_000).safe)
        }
        assertTrue(UnsafeFileGuard.check("notes.md", "text/markdown", 10, 1_000).safe)
        assertTrue(UnsafeFileGuard.check("backup.zip", null, 10, 1_000).safe)
    }

    @Test fun doubleExtensionsRejectedBothWays() {
        assertFalse(UnsafeFileGuard.check("invoice.pdf.exe", null, 10, 1_000).safe)
        assertFalse(UnsafeFileGuard.check("invoice.exe.pdf", null, 10, 1_000).safe)
        assertFalse(UnsafeFileGuard.check("photo.apk.md", null, 10, 1_000).safe)
        assertTrue(UnsafeFileGuard.check("archive.tar.gz", null, 10, 1_000).safe)
        assertTrue(UnsafeFileGuard.check("my.notes.txt", null, 10, 1_000).safe)
    }

    @Test fun oversizeMimeSpoofAndControlCharsRejected() {
        assertFalse(UnsafeFileGuard.check("a.txt", null, 2_000, 1_000).safe)
        assertFalse(
            UnsafeFileGuard.check(
                "a.txt", "application/vnd.android.package-archive", 10, 1_000,
            ).safe,
        )
        assertFalse(UnsafeFileGuard.check("a\u0000.txt", null, 10, 1_000).safe)
        assertFalse(UnsafeFileGuard.check("dir/a.txt", null, 10, 1_000).safe)
    }

    @Test fun archiveEntryTraversalAndAbsoluteRejected() {
        assertFalse(UnsafeFileGuard.checkArchiveEntry("../evil.txt", 1, 1_000).safe)
        assertFalse(UnsafeFileGuard.checkArchiveEntry("a/../../evil.txt", 1, 1_000).safe)
        assertFalse(UnsafeFileGuard.checkArchiveEntry("/abs.txt", 1, 1_000).safe)
        assertFalse(UnsafeFileGuard.checkArchiveEntry("C:\\evil.txt", 1, 1_000).safe)
        assertTrue(UnsafeFileGuard.checkArchiveEntry("01_MEMORY/note.md", 1, 1_000).safe)
    }

    @Test fun boundedReadCapsWithoutMaterialising() {
        val big = ByteArray(1_000_000) { 1 }
        assertNull(BoundedRead.bytes(ByteArrayInputStream(big), 10_000))
        val ok = BoundedRead.bytes(ByteArrayInputStream(big), 1_000_000)
        assertNotNull(ok); assertEquals(1_000_000, ok!!.size)
    }

    @Test fun backupRejectsExecutableDuplicateAndBombEntries() {
        val good = BackupArchive.create(mapOf("memory.md" to "hi"), 1L)
        assertTrue(BackupArchive.inspect(good).first.checksumsOk)

        val exe = zipOf(listOf("manifest.json" to "{}".toByteArray(),
            "evil.apk" to byteArrayOf(1, 2, 3)))
        val exePreview = BackupArchive.inspect(exe).first
        assertFalse(exePreview.checksumsOk)
        assertTrue(exePreview.problems.any { it.contains("unsafe entry") })

        // ZipOutputStream refuses duplicates, so craft one by renaming
        // b.txt -> a.txt in the raw local+central headers (same length).
        val dupRaw = zipOf(listOf("manifest.json" to "{}".toByteArray(),
            "a.txt" to "1".toByteArray(), "b.txt" to "2".toByteArray()))
        val dup = dupRaw.copyOf()
        for (i in dup.indices) {
            if (dup[i] == 'b'.code.toByte() &&
                String(dup, i, 5, Charsets.UTF_8) == "b.txt"
            ) dup[i] = 'a'.code.toByte()
        }
        assertTrue(
            BackupArchive.inspect(dup).first.problems.any { it.contains("duplicate") },
        )

        // Zip bomb shape: one entry expanding past the per-entry cap must be
        // rejected by the bounded read, not OOM. Highly compressible zeros.
        val bomb = zipOf(listOf("manifest.json" to "{}".toByteArray(),
            "big.txt" to ByteArray(BackupArchive.MAX_ENTRY_BYTES + 1)))
        val bombPreview = BackupArchive.inspect(bomb).first
        assertFalse(bombPreview.checksumsOk)
        assertTrue(bombPreview.problems.any { it.contains("too large") })
    }

    @Test fun attachmentIntakeRejectsUnsafeBeforeReading() {
        val classified = AttachmentInventory.classify(
            listOf(
                AttachmentInput("u1", "payload.apk.txt", "text/plain", 100),
                AttachmentInput("u2", "notes.md", "text/markdown", 100),
                AttachmentInput("u3", "run.sh", "text/plain", 100),
            ),
        )
        assertEquals(InspectionState.UNINSPECTED, classified[0].state)
        assertTrue(classified[0].reason.contains("Unsafe"))
        assertEquals(InspectionState.EXTRACTED, classified[1].state)
        assertEquals(InspectionState.UNINSPECTED, classified[2].state)
    }
}
