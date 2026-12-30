package app.letsdive.core.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Optional local intelligence: fresh = cloud + disabled, hybrid
 * selective routing, local-only blocks cloud, ask-each-time, wake off,
 * persistence codec, update never silently enables.
 */
class LocalIntelligenceTest {

    private fun hybrid(
        capability: LocalCapability,
        policy: RoutingPolicy,
        enabled: Boolean = true,
    ): LocalPrefs = LocalPrefs(
        mode = ProcessingMode.HYBRID,
        masterEnabled = true,
        capabilities = LocalCapability.entries.associateWith {
            if (it == capability) {
                CapabilitySetting(enabled, null, policy)
            } else {
                CapabilitySetting()
            }
        },
    )

    @Test
    fun `fresh install is cloud powered with everything optional off`() {
        val prefs = LocalPrefs.fresh()
        assertEquals(ProcessingMode.CLOUD_POWERED, prefs.mode)
        assertFalse(prefs.masterEnabled)
        assertFalse(prefs.anyLocalEnabled)
        assertFalse(prefs.wakeWordEnabled)
        assertFalse(prefs.performance.backgroundAllowed)
        LocalCapability.entries.forEach {
            assertFalse(prefs.setting(it).enabled)
        }
        // Cloud dispatch works without any local engine.
        val decision = LocalRouter.decide(
            prefs, LocalCapability.LOCAL_INFERENCE, localReady = false,
        )
        assertEquals(DispatchDecision.USE_CLOUD, decision.decision)
    }

    @Test
    fun `hybrid is selective per capability`() {
        val prefs = hybrid(
            LocalCapability.SPEECH_TO_TEXT,
            RoutingPolicy.LOCAL_FIRST_CLOUD_FALLBACK,
        )
        // Selected capability: local first.
        assertEquals(
            DispatchDecision.USE_LOCAL,
            LocalRouter.decide(
                prefs, LocalCapability.SPEECH_TO_TEXT, localReady = true,
            ).decision,
        )
        // Unselected capability stays cloud-only by default.
        assertEquals(
            DispatchDecision.USE_CLOUD,
            LocalRouter.decide(
                prefs, LocalCapability.LOCAL_INFERENCE, localReady = true,
            ).decision,
        )
        // Master off disables local even in hybrid.
        assertEquals(
            DispatchDecision.USE_CLOUD,
            LocalRouter.decide(
                prefs.copy(masterEnabled = false),
                LocalCapability.SPEECH_TO_TEXT,
                localReady = true,
            ).decision,
        )
    }

    @Test
    fun `local only blocks cloud dispatch with plain message`() {
        val prefs = LocalPrefs(mode = ProcessingMode.LOCAL_ONLY)
        val decision = LocalRouter.decide(
            prefs, LocalCapability.LOCAL_INFERENCE,
            localReady = false, cloudAvailable = true,
        )
        assertEquals(DispatchDecision.BLOCKED_LOCAL_ONLY, decision.decision)
        assertFalse(decision.mayUseCloud)
        assertTrue(decision.plainMessage.contains("Local-only is on"))
        assertTrue(decision.plainMessage.contains("Cloud-only"))
        // Even a ready engine needs master + capability switches.
        val readyButOff = LocalRouter.decide(
            prefs, LocalCapability.OCR_DOCUMENTS, localReady = true,
        )
        assertEquals(
            DispatchDecision.BLOCKED_LOCAL_ONLY, readyButOff.decision,
        )
        // Enabled + ready runs locally, never cloud.
        val enabled = LocalPrefs(
            mode = ProcessingMode.LOCAL_ONLY,
            masterEnabled = true,
            capabilities = LocalCapability.entries.associateWith {
                CapabilitySetting(enabled = true)
            },
        )
        assertEquals(
            DispatchDecision.USE_LOCAL,
            LocalRouter.decide(
                enabled, LocalCapability.OCR_DOCUMENTS, localReady = true,
            ).decision,
        )
    }

    @Test
    fun `ask each time asks and obeys the answer`() {
        val prefs = hybrid(
            LocalCapability.LOCAL_INFERENCE, RoutingPolicy.ASK_EACH_TIME,
        )
        assertEquals(
            DispatchDecision.ASK_USER,
            LocalRouter.decide(
                prefs, LocalCapability.LOCAL_INFERENCE, localReady = true,
            ).decision,
        )
        assertEquals(
            DispatchDecision.USE_CLOUD,
            LocalRouter.decide(
                prefs, LocalCapability.LOCAL_INFERENCE,
                localReady = true, askAnswerUseCloud = true,
            ).decision,
        )
        assertEquals(
            DispatchDecision.USE_LOCAL,
            LocalRouter.decide(
                prefs, LocalCapability.LOCAL_INFERENCE,
                localReady = true, askAnswerUseCloud = false,
            ).decision,
        )
        // Chose phone but nothing ready: stop, do not sneak to cloud.
        assertEquals(
            DispatchDecision.BLOCKED_NO_LOCAL,
            LocalRouter.decide(
                prefs, LocalCapability.LOCAL_INFERENCE,
                localReady = false, askAnswerUseCloud = false,
            ).decision,
        )
    }

    @Test
    fun `private content is never silently sent to cloud fallback`() {
        val prefs = hybrid(
            LocalCapability.OCR_DOCUMENTS,
            RoutingPolicy.LOCAL_FIRST_CLOUD_FALLBACK,
        )
        val decision = LocalRouter.decide(
            prefs, LocalCapability.OCR_DOCUMENTS,
            localReady = false, privateContent = true,
        )
        assertEquals(DispatchDecision.ASK_USER, decision.decision)
        assertFalse(decision.mayUseCloud)
        // Non-private fallback is explicit policy, allowed.
        assertEquals(
            DispatchDecision.USE_CLOUD,
            LocalRouter.decide(
                prefs, LocalCapability.OCR_DOCUMENTS,
                localReady = false, privateContent = false,
            ).decision,
        )
    }

    @Test
    fun `cloud first falls back to local only when ready`() {
        val prefs = hybrid(
            LocalCapability.TEXT_TO_SPEECH,
            RoutingPolicy.CLOUD_FIRST_LOCAL_FALLBACK,
        )
        assertEquals(
            DispatchDecision.USE_LOCAL,
            LocalRouter.decide(
                prefs, LocalCapability.TEXT_TO_SPEECH,
                localReady = true, cloudFailed = true,
            ).decision,
        )
        assertEquals(
            DispatchDecision.BLOCKED_NO_CLOUD,
            LocalRouter.decide(
                prefs, LocalCapability.TEXT_TO_SPEECH,
                localReady = false, cloudFailed = true,
            ).decision,
        )
    }

    @Test
    fun `wake word and microphone stay off by default`() {
        val fresh = LocalPrefs.fresh()
        assertFalse(
            LocalRouter.microphoneAllowed(
                fresh, activeVoiceInput = false, wakeListening = true,
            ),
        )
        assertFalse(
            LocalRouter.microphoneAllowed(
                fresh, activeVoiceInput = false, wakeListening = false,
            ),
        )
        // Active voice input (owner tapped mic) is platform voice.
        assertTrue(
            LocalRouter.microphoneAllowed(
                fresh, activeVoiceInput = true, wakeListening = false,
            ),
        )
        // Wake needs master + its own switch + non-cloud mode.
        val wakeOn = hybrid(
            LocalCapability.WAKE_WORD, RoutingPolicy.LOCAL_ONLY,
        )
        assertTrue(wakeOn.wakeWordEnabled)
        assertFalse(
            wakeOn.copy(mode = ProcessingMode.CLOUD_POWERED)
                .wakeWordEnabled,
        )
    }

    @Test
    fun `prefs codec round trips and survives restart`() {
        val prefs = hybrid(
            LocalCapability.SPEECH_TO_TEXT,
            RoutingPolicy.LOCAL_FIRST_CLOUD_FALLBACK,
        ).copy(
            performance = PerformancePrefs(
                memoryTargetMb = 1024,
                loadingPolicy = LoadingPolicy.KEEP_READY,
                idleUnloadMinutes = 30,
                batterySensitive = false,
                backgroundAllowed = true,
                compute = ComputeChoice.CPU,
                quality = QualityChoice.QUALITY,
            ),
        ).withCapability(
            LocalCapability.SPEECH_TO_TEXT,
            CapabilitySetting(
                enabled = true,
                preferredEngineId = "whisper-cpp",
                policy = RoutingPolicy.LOCAL_FIRST_CLOUD_FALLBACK,
            ),
        )
        val decoded = LocalPrefsCodec.decode(LocalPrefsCodec.encode(prefs))
        assertEquals(prefs, decoded)
    }

    @Test
    fun `update never silently enables local intelligence`() {
        // Nothing stored (older install), corrupt data, unknown values.
        listOf(null, "", "garbage", "v99|HYBRID|1|x|y").forEach { stored ->
            val prefs = LocalPrefs.afterUpdate(stored)
            assertEquals(ProcessingMode.CLOUD_POWERED, prefs.mode)
            assertFalse(prefs.masterEnabled)
            assertFalse(prefs.anyLocalEnabled)
            assertFalse(prefs.wakeWordEnabled)
        }
        // Unknown mode/policy names decode to safe defaults.
        val prefs = LocalPrefsCodec.decode(
            "v1|FUTURE_MODE|0|LOCAL_INFERENCE:0::FUTURE_POLICY|512:ON_DEMAND:10:1:0:AUTO:BALANCED",
        )
        assertEquals(ProcessingMode.CLOUD_POWERED, prefs.mode)
        assertEquals(
            RoutingPolicy.CLOUD_ONLY,
            prefs.setting(LocalCapability.LOCAL_INFERENCE).policy,
        )
    }

    @Test
    fun `engine states are honest and ready needs a passed test`() {
        val sherpa = LocalEngineRegistry.engine("sherpa-onnx")!!
        val fresh = LocalPrefs.fresh()
        assertEquals(
            EngineState.DOWNLOAD_REQUIRED,
            EngineStateResolver.state(sherpa, fresh, null),
        )
        // Installed but switches off: Disabled.
        val installed = InstallRecord(
            engineId = "sherpa-onnx", installed = true,
            integrityVerified = true,
        )
        assertEquals(
            EngineState.DISABLED,
            EngineStateResolver.state(sherpa, fresh, installed),
        )
        val enabled = hybrid(
            LocalCapability.SPEECH_TO_TEXT, RoutingPolicy.LOCAL_ONLY,
        )
        // Installed + enabled but untested: Installed, not Ready.
        assertEquals(
            EngineState.INSTALLED,
            EngineStateResolver.state(sherpa, enabled, installed),
        )
        assertFalse(
            EngineStateResolver.isUsable(sherpa, enabled, installed),
        )
        // Verified + loaded + functional test: Ready and usable.
        val ready = installed.copy(
            loadTestPassed = true, functionalTestPassed = true,
        )
        assertEquals(
            EngineState.READY,
            EngineStateResolver.state(sherpa, enabled, ready),
        )
        assertTrue(EngineStateResolver.isUsable(sherpa, enabled, ready))
        // Failed test: Failed.
        assertEquals(
            EngineState.FAILED,
            EngineStateResolver.state(
                sherpa, enabled, ready.copy(failed = true),
            ),
        )
        // Platform voice is installed by Android.
        val androidSr = LocalEngineRegistry.engine(
            "android-speech-recognizer",
        )!!
        assertEquals(
            EngineState.INSTALLED,
            EngineStateResolver.state(androidSr, fresh, null),
        )
    }

    @Test
    fun `incompatible and unsupported engines say so`() {
        val engine = LocalEngineRegistry.engine("whisper-cpp")!!.copy(
            minAndroidSdk = 99,
            supportedAbis = listOf("arm64-v8a"),
        )
        val prefs = hybrid(
            LocalCapability.SPEECH_TO_TEXT, RoutingPolicy.LOCAL_ONLY,
        )
        assertEquals(
            EngineState.UNSUPPORTED,
            EngineStateResolver.state(
                engine, prefs, null,
                DeviceProfile(abis = listOf("arm64-v8a"), androidSdk = 35),
            ),
        )
        val abiEngine = engine.copy(minAndroidSdk = 0)
        assertEquals(
            EngineState.INCOMPATIBLE,
            EngineStateResolver.state(
                abiEngine, prefs, null,
                DeviceProfile(abis = listOf("x86_64"), androidSdk = 35),
            ),
        )
    }

    @Test
    fun `registry covers every capability with catalogue engines`() {
        LocalCapability.entries.forEach { capability ->
            assertTrue(
                capability.name,
                LocalEngineRegistry.forCapability(capability).isNotEmpty(),
            )
        }
        // No optional engine claims to be bundled/working.
        LocalEngineRegistry.engines
            .filter { !it.platformWorking }
            .forEach { assertEquals(null, it.downloadBytes) }
        // Inference has no usable engine in this build.
        assertEquals(
            null,
            EngineStateResolver.usableEngine(
                LocalCapability.LOCAL_INFERENCE,
                LocalPrefs(
                    mode = ProcessingMode.LOCAL_ONLY,
                    masterEnabled = true,
                    capabilities = LocalCapability.entries
                        .associateWith { CapabilitySetting(enabled = true) },
                ),
                emptyMap(),
            ),
        )
    }

    @Test
    fun `removing an engine clears preferences pointing at it`() {
        val prefs = LocalPrefs.fresh().withCapability(
            LocalCapability.SPEECH_TO_TEXT,
            CapabilitySetting(enabled = true, preferredEngineId = "vosk"),
        )
        val after = prefs.onEngineRemoved("vosk")
        assertEquals(
            null,
            after.setting(LocalCapability.SPEECH_TO_TEXT).preferredEngineId,
        )
    }

    @Test
    fun `failure explanation keeps checkpoint and policy honest`() {
        val localOnly = LocalPrefs(mode = ProcessingMode.LOCAL_ONLY)
        val text = LocalFailure.explain(
            localOnly, LocalCapability.OCR_DOCUMENTS, "ML Kit",
        )
        assertTrue(text.contains("place is saved"))
        assertTrue(text.contains("Local-only is on"))
        val privateText = LocalFailure.explain(
            hybrid(
                LocalCapability.OCR_DOCUMENTS,
                RoutingPolicy.LOCAL_FIRST_CLOUD_FALLBACK,
            ),
            LocalCapability.OCR_DOCUMENTS, "ML Kit",
            privateContent = true,
        )
        assertTrue(privateText.contains("won't send it to the cloud"))
    }
}
