package app.letsdive.core.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryCoreTest {

    private fun entry(
        title: String, body: String, project: String = "",
        confirmed: Boolean = true, updated: Long = 0,
    ) = MemoryEntry(
        title = title, body = body, project = project,
        userConfirmed = confirmed, updatedAtMillis = updated,
    )

    @Test
    fun searchRanksTitleAndProjectAboveBody() {
        val entries = listOf(
            entry("Cooking notes", "mentions trading once"),
            entry("Trading journal", "daily notes"),
            entry("Random", "nothing", project = "trading"),
        )
        val result = MemorySearch.search("trading", entries)
        assertEquals("Trading journal", result.first().title)
        assertEquals(3, result.size)
        assertTrue(MemorySearch.search("zzzqqq", entries).isEmpty())
        // Blank query = most recent first.
        val recent = MemorySearch.search(
            "", listOf(entry("old", "x", updated = 1), entry("new", "x", updated = 9)),
        )
        assertEquals("new", recent.first().title)
    }

    @Test
    fun contextAssemblyIsBoundedRelevantAndRedacted() {
        val entries = (1..30).map {
            entry("Trading rule $it", "rule body $it " + "x".repeat(300))
        } + entry("Unrelated", "gardening tips")
        val ctx = ContextAssembler.assemble("trading rule", entries)
        assertTrue(ctx.length <= ContextAssembler.MAX_CHARS)
        assertTrue(ctx.contains("Trading rule"))
        assertFalse(ctx.contains("gardening"))

        val secret = entry(
            "Key", "api_key=sk-1234567890abcdef and password: hunter2",
        )
        val ctx2 = ContextAssembler.assemble("key", listOf(secret))
        assertFalse(ctx2.contains("sk-1234567890abcdef"))
        assertFalse(ctx2.contains("hunter2"))
        assertTrue(ctx2.contains("[redacted]"))

        assertEquals("", ContextAssembler.assemble("nothing matches", entries))
    }

    @Test
    fun redactorScrubsCredentialShapes() {
        assertTrue(MemoryRedactor.containsSecret("otp: 482910"))
        assertFalse(MemoryRedactor.scrub("otp: 482910").contains("482910"))
        assertFalse(
            MemoryRedactor.scrub("card 4111 1111 1111 1111").contains("4111"),
        )
        val clean = MemoryRedactor.sanitise(
            entry("t", "token=abcdefgh12345678"),
        )
        assertFalse(clean.body.contains("abcdefgh12345678"))
        assertFalse(MemoryRedactor.containsSecret("normal preference text"))
    }

    @Test
    fun backupRoundTripWithChecksumsAndSecretScrub() {
        val files = mapOf(
            "01_MEMORY/memory.md" to "# Memory\napi_key=sk-1234567890abcdef",
            "03_TASKS/tasks.md" to "- task one",
        )
        val bytes = BackupArchive.create(files, 1_700_000_000_000)
        val (preview, restored) = BackupArchive.inspect(bytes)
        assertTrue(preview.problems.toString(), preview.checksumsOk)
        assertEquals(1, preview.formatVersion)
        assertEquals(1_700_000_000_000, preview.createdAtMillis)
        assertEquals(2, restored.size)
        assertFalse(restored.values.any { it.contains("sk-1234567890abcdef") })
        assertEquals("- task one", restored["03_TASKS/tasks.md"])
    }

    @Test
    fun backupRejectsTamperedAndTraversalArchives() {
        val bytes = BackupArchive.create(mapOf("a.md" to "hello"), 42)
        // Flip bytes inside the stored content region.
        // Rebuild the zip with altered content but the original manifest:
        // SHA-256 verification must catch it (central-directory byte flips
        // are ignored by ZipInputStream, so tamper at content level).
        val (_, original) = BackupArchive.inspect(bytes)
        assertTrue(original.isNotEmpty())
        val manifestHash = app.letsdive.core.memory.sha256Hex("hello")
        val fakeManifest = "{\"format\":1,\"createdAt\":42," +
            "\"files\":{\"a.md\":\"" + manifestHash + "\"}}"
        val tampered = java.io.ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("manifest.json"))
                zip.write(fakeManifest.toByteArray())
                zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry("a.md"))
                zip.write("HELLO TAMPERED".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        val (preview, restored) = BackupArchive.inspect(tampered)
        assertFalse(preview.checksumsOk)
        assertTrue(restored.isEmpty())

        // Hand-built traversal archive via the same zip writer shape.
        val evil = BackupArchive.create(mapOf("../evil.md" to "x"), 42)
        val (evilPreview, evilRestored) = BackupArchive.inspect(evil)
        assertFalse(evilPreview.checksumsOk)
        assertTrue(evilRestored.isEmpty())
        assertTrue(evilPreview.problems.any { it.contains("unsafe entry") })

        val (garbagePreview, _) = BackupArchive.inspect(byteArrayOf(1, 2, 3))
        assertFalse(garbagePreview.checksumsOk)
    }

    @Test
    fun checkpointResumePolicy() {
        val running = AgentCheckpoint(
            "run-1", "open X and search", "RUNNING", 7,
            listOf("Step 1: opened", "Step 7: typed api_key=sk-1234567890abcdef"),
            "openrouter", "openrouter/free", 100,
        )
        assertTrue(ResumePolicy.canResume(running))
        assertFalse(ResumePolicy.canResume(running.copy(status = "DONE")))
        assertFalse(ResumePolicy.canResume(null))
        assertFalse(ResumePolicy.canResume(running.copy(task = " ")))
        val history = ResumePolicy.resumeHistory(running)
        assertTrue(history.last().contains("Resumed after interruption"))
        assertFalse(history.any { it.contains("sk-1234567890abcdef") })
        assertEquals(23, ResumePolicy.remainingSteps(running, 30))
        assertEquals(5, ResumePolicy.remainingSteps(running.copy(step = 29), 30))
        // Checksum changes with state (tamper evidence).
        assertTrue(running.checksum != running.copy(step = 8).checksum)
        assertEquals(64, running.checksum.length)
    }

    @Test
    fun handoffIsExplicitAndRedacted() {
        val text = HandoffGenerator.generate(
            task = "research topic",
            fromProvider = "openrouter",
            toProvider = "other-free",
            stepHistory = listOf("Step 1: searched", "used token=abcdefgh12345678"),
            memories = listOf(entry("Research preference", "prefer primary sources")),
            nextActions = listOf("Open the top result"),
            atMillis = 123,
        )
        assertTrue(text.contains("openrouter -> To: other-free"))
        assertTrue(text.contains("primary sources"))
        assertTrue(text.contains("Open the top result"))
        assertFalse(text.contains("abcdefgh12345678"))
        assertTrue(text.contains("hidden provider reasoning is never transferred"))
    }

    @Test
    fun workspaceLayoutMatchesSpecShape() {
        assertTrue(WorkspaceLayout.folders.contains("01_MEMORY/PROJECTS"))
        assertTrue(WorkspaceLayout.folders.contains("03_TASKS/checkpoints"))
        assertTrue(WorkspaceLayout.folders.contains("10_BACKUPS"))
        assertTrue(WorkspaceLayout.folders.contains("02_SESSIONS/provider_handoffs"))
        assertTrue(WorkspaceLayout.seedFiles.containsKey("00_CORE/SAFETY_POLICY.md"))
        assertFalse(
            WorkspaceLayout.seedFiles.values.any { MemoryRedactor.containsSecret(it) },
        )
    }
}
