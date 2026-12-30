package app.letsdive.core.provider

/**
 * Capability chains (owner ultimate system): order is preference, not
 * permission. Local first for voice/OCR/memory; cloud microphone and
 * cloud OCR for private documents are owner-enabled toggles, default
 * OFF; silent mode is the default for TTS. STT+TTS is never labelled
 * duplex/realtime. Catalogue != integrated: each entry's
 * [IntegrationStatus] says what actually exists.
 */
enum class CapabilityChain(val label: String, val ids: List<String>) {
    STT(
        "Speech to text",
        listOf(
            "android-speech-recognizer", "whisper-cpp", "sherpa-onnx",
            "vosk", "groq-whisper", "assemblyai", "azure-speech-stt",
            "deepgram", "gladia", "sarvam", "aws-transcribe",
        ),
    ),
    TTS(
        "Text to speech",
        listOf(
            "android-tts", "piper", "azure-speech-tts", "cartesia",
            "elevenlabs", "aws-polly", "deepgram-aura-tts", "sarvam",
        ),
    ),
    REALTIME(
        "Realtime voice",
        listOf("gemini-live"),
    ),
    MEMORY(
        "Memory search",
        listOf(
            "local-embeddings", "jina-embeddings", "cohere-embed",
            "cohere-rerank", "jina-rerank", "cloudflare-workers-ai",
            "sqlite-fts",
        ),
    ),
    OCR(
        "OCR",
        listOf(
            "ml-kit", "on-device-ocr", "local-document-parsers",
            "ocr-space", "google-vision",
        ),
    ),
    VISION(
        "Vision",
        listOf("gemini", "google-vision", "ml-kit"),
    ),
}

data class CapabilityState(
    val keyedIds: Set<String> = emptySet(),
    val testPassedIds: Set<String> = emptySet(),
    val trialEnabledIds: Set<String> = emptySet(),
    /** Cloud microphone owner-enabled. Default OFF. */
    val cloudMicEnabled: Boolean = false,
    /** Cloud OCR for private documents owner-authorised. Default OFF. */
    val cloudOcrEnabled: Boolean = false,
    val privateDocument: Boolean = false,
    /** Silent mode default: TTS chain is inert until voice is on. */
    val voiceOutputEnabled: Boolean = false,
    val healthById: Map<String, ProviderHealth> = emptyMap(),
    val nowMillis: Long = 0,
)

data class CapabilityResult(
    val chain: CapabilityChain,
    val eligible: List<ProviderProfile>,
    val skipped: List<SkippedRoute>,
)

object CapabilityRouter {
    private val CLOUD_STT = setOf(
        "groq-whisper", "assemblyai", "azure-speech-stt", "deepgram",
        "gladia", "sarvam", "aws-transcribe",
    )
    private val CLOUD_OCR = setOf("ocr-space", "google-vision")

    fun order(
        chain: CapabilityChain,
        state: CapabilityState,
    ): CapabilityResult {
        val eligible = mutableListOf<ProviderProfile>()
        val skipped = mutableListOf<SkippedRoute>()
        for (id in chain.ids) {
            val provider = ProviderRegistry.provider(id)
            if (provider == null) {
                skipped += SkippedRoute(id, "not in catalogue")
                continue
            }
            val reason = skipReason(chain, provider, state)
            if (reason == null) eligible += provider
            else skipped += SkippedRoute(id, reason)
        }
        return CapabilityResult(chain, eligible, skipped)
    }

    fun skipReason(
        chain: CapabilityChain,
        provider: ProviderProfile,
        state: CapabilityState,
    ): String? {
        when (provider.integration) {
            IntegrationStatus.NOT_BUNDLED ->
                return "not included in this version yet"
            IntegrationStatus.REGISTRY_ONLY ->
                return "not connected in this version yet"
            else -> Unit
        }
        if (chain == CapabilityChain.STT &&
            provider.providerId in CLOUD_STT && !state.cloudMicEnabled
        ) {
            return "cloud microphone is off"
        }
        if (chain == CapabilityChain.TTS && !state.voiceOutputEnabled) {
            return "silent mode is on"
        }
        if (chain == CapabilityChain.OCR && state.privateDocument &&
            provider.providerId in CLOUD_OCR && !state.cloudOcrEnabled
        ) {
            return "private document stays on this phone"
        }
        if (provider.needsKey &&
            provider.keyProviderId !in state.keyedIds
        ) {
            return "no key saved"
        }
        if (provider.providerId in MasterSequence.TRIAL_ONLY &&
            provider.providerId !in state.trialEnabledIds
        ) {
            return "trial is off"
        }
        val health = state.healthById[provider.providerId]
        if (Quarantine.isQuarantined(health)) return "quarantined"
        if (!CircuitBreaker.allows(health, state.nowMillis)) {
            return "resting after repeated failures"
        }
        return null
    }
}

/** Registry status: catalogue truth, distinct from integration. */
enum class RegistryStatus(val plainWords: String) {
    INTEGRATED("Ready"),
    LOCAL_WORKING("Works on this phone"),
    REGISTRY_ONLY("Catalogued — not connected yet"),
    NOT_BUNDLED("Catalogued — not included yet"),
    RESEARCH_ONLY("Being checked"),
    TRIAL_GATED("Trial — off by default"),
}

fun registryStatus(provider: ProviderProfile): RegistryStatus = when {
    provider.providerId in MasterSequence.RESEARCH_ONLY ->
        RegistryStatus.RESEARCH_ONLY
    provider.integration == IntegrationStatus.NOT_BUNDLED ->
        RegistryStatus.NOT_BUNDLED
    provider.integration == IntegrationStatus.REGISTRY_ONLY ->
        RegistryStatus.REGISTRY_ONLY
    provider.integration == IntegrationStatus.LOCAL_WORKING ->
        RegistryStatus.LOCAL_WORKING
    Verification.of(provider) == VerificationState.TRIAL ->
        RegistryStatus.TRIAL_GATED
    else -> RegistryStatus.INTEGRATED
}

/** The 12-step routing pipeline, as implemented in pure logic. */
object RoutingSteps {
    val STEPS: List<String> = listOf(
        "1 capability fit",
        "2 verified-free or test-passed gate",
        "3 owner key present",
        "4 provider RPM throttle (no app request cap)",
        "5 health + circuit breaker",
        "6 privacy vs sensitivity",
        "7 language/task model ranking",
        "8 latency/reliability",
        "9 upstream dedup",
        "10 attempt (bounded retry)",
        "11 classify failure",
        "12 fallback / quarantine / no-bypass refusal & cancellation",
    )
}
