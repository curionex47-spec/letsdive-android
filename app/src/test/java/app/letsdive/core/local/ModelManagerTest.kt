package app.letsdive.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Model manager: confirm-before-download, unverified downloads stay
 * disabled, quarantine verification (hash mismatch rejects), removal,
 * incompatible packages, load failure states, never load untrusted.
 */
class ModelManagerTest {

    private val bytes = "fake-model-bytes".toByteArray()
    private val goodPackage = ModelPackage(
        id = "test-model",
        engineId = "whisper-cpp",
        name = "Test model",
        version = "1.0",
        sizeBytes = bytes.size.toLong(),
        languages = "English, Hindi",
        runtime = "whisper.cpp",
        licence = "MIT",
        sourceUrl = "https://example.org/models/test.bin",
        sha256 = PackageVerifier.sha256Hex(bytes),
        fileType = "bin",
        supportedAbis = listOf("arm64-v8a"),
        limitsNote = "Test only",
    )

    @Test
    fun `download requires confirmation first`() {
        var state = PackageState.NOT_DOWNLOADED
        // Cannot jump straight to downloading.
        state = PackageStateMachine.next(state, PackageEvent.CONFIRM)
        assertEquals(PackageState.NOT_DOWNLOADED, state)
        state = PackageStateMachine.next(
            state, PackageEvent.REQUEST_DOWNLOAD,
        )
        assertEquals(PackageState.AWAITING_CONFIRMATION, state)
        state = PackageStateMachine.next(state, PackageEvent.CONFIRM)
        assertEquals(PackageState.DOWNLOADING, state)
        // Pause/resume/cancel.
        state = PackageStateMachine.next(state, PackageEvent.PAUSE)
        assertEquals(PackageState.PAUSED, state)
        state = PackageStateMachine.next(state, PackageEvent.RESUME)
        assertEquals(PackageState.DOWNLOADING, state)
        state = PackageStateMachine.next(
            state, PackageEvent.DOWNLOAD_FINISHED,
        )
        assertEquals(PackageState.VERIFYING, state)
        // Quarantine is never loadable.
        assertFalse(PackageStateMachine.canLoad(state))
        state = PackageStateMachine.next(state, PackageEvent.VERIFY_PASSED)
        assertEquals(PackageState.INSTALLED, state)
        assertTrue(PackageStateMachine.canLoad(state))
    }

    @Test
    fun `confirmation sheet shows size storage licence and limits`() {
        val confirmation = DownloadConfirmation(
            goodPackage,
            freeStorageBytes = 1_000_000,
            gate = ModelDownloadGate.canDownload(goodPackage),
        )
        assertTrue(confirmation.canConfirm)
        val lines = confirmation.lines().toMap()
        assertTrue(lines.getValue("Download size").isNotBlank())
        assertTrue(lines.getValue("Storage on this phone").contains("free"))
        assertEquals("English, Hindi", lines.getValue("Languages"))
        assertEquals("MIT", lines.getValue("Licence"))
        assertTrue(lines.getValue("Offline").contains("offline"))
        assertEquals("Test only", lines.getValue("Limits"))
        // Not enough storage blocks confirmation.
        val full = DownloadConfirmation(
            goodPackage, freeStorageBytes = 1,
            gate = ModelDownloadGate.canDownload(goodPackage),
        )
        assertFalse(full.canConfirm)
    }

    @Test
    fun `unverified catalogue downloads stay disabled honestly`() {
        assertTrue(LocalModelCatalogue.packages.isNotEmpty())
        LocalModelCatalogue.packages.forEach { pkg ->
            val gate = ModelDownloadGate.canDownload(pkg)
            assertFalse(pkg.id, gate.allowed)
            assertTrue(gate.plainReason.contains("Download is off"))
        }
        // Missing any one verified fact disables download.
        assertFalse(
            ModelDownloadGate.canDownload(
                goodPackage.copy(sha256 = null),
            ).allowed,
        )
        assertFalse(
            ModelDownloadGate.canDownload(
                goodPackage.copy(sourceUrl = "http://example.org/x.bin"),
            ).allowed,
        )
        assertFalse(
            ModelDownloadGate.canDownload(
                goodPackage.copy(licence = "unknown"),
            ).allowed,
        )
        assertFalse(
            ModelDownloadGate.canDownload(
                goodPackage.copy(sizeBytes = null),
            ).allowed,
        )
    }

    @Test
    fun `hash mismatch rejects the quarantined package`() {
        val tampered = "tampered-bytes!!".toByteArray()
        val result = PackageVerifier.verify(
            goodPackage.copy(sizeBytes = tampered.size.toLong()),
            stagedBytes = tampered,
            stagedFileName = "test.bin",
            downloadedFromUrl = "https://example.org/models/test.bin",
            device = DeviceProfile(abis = listOf("arm64-v8a")),
        )
        assertFalse(result.ok)
        assertTrue(result.plainMessage.contains("checksum"))
        // State machine: verify-failed -> FAILED, retry re-confirms,
        // cleanup clears staging back to not downloaded.
        var state = PackageStateMachine.next(
            PackageState.VERIFYING, PackageEvent.VERIFY_FAILED,
        )
        assertEquals(PackageState.FAILED, state)
        assertTrue(
            PackageStateMachine.clearsStaging(PackageEvent.VERIFY_FAILED),
        )
        state = PackageStateMachine.next(state, PackageEvent.CLEANUP)
        assertEquals(PackageState.NOT_DOWNLOADED, state)
    }

    @Test
    fun `verification checks type provenance licence and fit`() {
        val device = DeviceProfile(abis = listOf("arm64-v8a"), androidSdk = 35)
        assertTrue(
            PackageVerifier.verify(
                goodPackage, bytes, "test.bin",
                "https://example.org/models/test.bin", device,
            ).ok,
        )
        // Wrong type.
        assertFalse(
            PackageVerifier.verify(
                goodPackage, bytes, "test.apk",
                "https://example.org/models/test.bin", device,
            ).ok,
        )
        // Wrong provenance host.
        val wrongHost = PackageVerifier.verify(
            goodPackage, bytes, "test.bin",
            "https://evil.example.net/test.bin", device,
        )
        assertFalse(wrongHost.ok)
        assertTrue(wrongHost.plainMessage.contains("official source"))
        // Incompatible processor.
        val incompatible = PackageVerifier.verify(
            goodPackage, bytes, "test.bin",
            "https://example.org/models/test.bin",
            DeviceProfile(abis = listOf("x86_64"), androidSdk = 35),
        )
        assertFalse(incompatible.ok)
        // Empty structure.
        assertFalse(
            PackageVerifier.verify(
                goodPackage, ByteArray(0), "test.bin",
                "https://example.org/models/test.bin", device,
            ).ok,
        )
    }

    @Test
    fun `removal and update go through safe states`() {
        var state = PackageState.INSTALLED
        state = PackageStateMachine.next(state, PackageEvent.UPDATE_FOUND)
        assertEquals(PackageState.UPDATE_AVAILABLE, state)
        // Update still needs confirmation + quarantine.
        state = PackageStateMachine.next(
            state, PackageEvent.REQUEST_DOWNLOAD,
        )
        assertEquals(PackageState.AWAITING_CONFIRMATION, state)
        state = PackageStateMachine.next(state, PackageEvent.CANCEL)
        assertEquals(PackageState.NOT_DOWNLOADED, state)

        state = PackageStateMachine.next(
            PackageState.INSTALLED, PackageEvent.DELETE,
        )
        assertEquals(PackageState.REMOVING, state)
        assertFalse(PackageStateMachine.canLoad(state))
        state = PackageStateMachine.next(
            state, PackageEvent.DELETE_FINISHED,
        )
        assertEquals(PackageState.NOT_DOWNLOADED, state)
        assertTrue(PackageStateMachine.clearsStaging(PackageEvent.DELETE))
        assertTrue(PackageStateMachine.clearsStaging(PackageEvent.CANCEL))
    }

    @Test
    fun `load failure is a failed state never ready`() {
        val record = InstallRecord(
            engineId = "whisper-cpp", installed = true,
            integrityVerified = true, loadTestPassed = false,
            functionalTestPassed = false, failed = true,
            lastTestNote = "Engine failed to load on this phone.",
        )
        assertFalse(record.isReady)
        val prefs = LocalPrefs(
            mode = ProcessingMode.HYBRID,
            masterEnabled = true,
            capabilities = LocalCapability.entries.associateWith {
                CapabilitySetting(enabled = true)
            },
        )
        val engine = LocalEngineRegistry.engine("whisper-cpp")!!
        assertEquals(
            EngineState.FAILED,
            EngineStateResolver.state(engine, prefs, record),
        )
        assertFalse(EngineStateResolver.isUsable(engine, prefs, record))
    }

    @Test
    fun `install records codec round trips`() {
        val records = mapOf(
            "whisper-cpp" to InstallRecord(
                engineId = "whisper-cpp", installed = true,
                version = "1.0", installedBytes = 1234,
                integrityVerified = true, loadTestPassed = true,
                functionalTestPassed = true, lastTestMillis = 42,
                lastTestNote = "Test passed",
            ),
        )
        assertEquals(
            records,
            InstallRecordCodec.decode(InstallRecordCodec.encode(records)),
        )
        assertEquals(emptyMap<String, InstallRecord>(),
            InstallRecordCodec.decode(null))
        assertEquals(
            1234L, LocalModelCatalogue.installedBytes(records),
        )
    }
}
