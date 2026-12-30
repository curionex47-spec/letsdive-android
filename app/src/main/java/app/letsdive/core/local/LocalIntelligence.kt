package app.letsdive.core.local

import app.letsdive.core.provider.IntegrationStatus
import app.letsdive.core.provider.ProviderRegistry

/**
 * Optional local intelligence (Phase 11 owner directive). Pure logic, no
 * Android types, JVM-tested.
 *
 * Non-negotiables encoded here:
 * - Local is NEVER mandatory or default. A fresh install is
 *   [ProcessingMode.CLOUD_POWERED], the master switch is off, every
 *   optional engine is disabled, and nothing downloads by itself.
 * - Cloud use never depends on local engines, and local engines never
 *   depend on the cloud once installed and tested.
 * - Android platform voice (SpeechRecognizer / TextToSpeech) stays the
 *   voice path; it is listed here for honesty, not gated by the master
 *   switch.
 * - Private content marked local is never silently sent to the cloud:
 *   fallback policies stop and ask instead.
 * - An app update never silently enables anything: decoding old,
 *   partial or unknown stored data falls back to disabled defaults.
 */

/** How work is processed. Fresh installs start cloud-powered. */
enum class ProcessingMode(val label: String, val detail: String) {
    CLOUD_POWERED(
        "Cloud-powered",
        "Your free AI keys do the thinking. On-phone engines stay off " +
            "unless you turn them on. This is the default.",
    ),
    HYBRID(
        "Hybrid",
        "You choose, for each kind of work, whether this phone or the " +
            "cloud goes first — or whether I ask you each time.",
    ),
    LOCAL_ONLY(
        "Local-only",
        "Nothing for these tasks leaves this phone. Anything that needs " +
            "the cloud is labelled and stops honestly instead.",
    ),
    ;

    companion object {
        fun fromName(name: String?): ProcessingMode =
            entries.firstOrNull { it.name == name } ?: CLOUD_POWERED
    }
}

/** Per-capability routing choice in Hybrid mode. */
enum class RoutingPolicy(val label: String, val detail: String) {
    LOCAL_ONLY("On this phone only", "Never send this work to the cloud."),
    LOCAL_FIRST_CLOUD_FALLBACK(
        "Phone first, cloud backup",
        "Try this phone first. If it cannot do it, the cloud may help — " +
            "except private content, which I ask about first.",
    ),
    CLOUD_FIRST_LOCAL_FALLBACK(
        "Cloud first, phone backup",
        "Try the cloud first. If it cannot help, this phone may try.",
    ),
    CLOUD_ONLY("Cloud only", "Always use your AI keys for this work."),
    ASK_EACH_TIME("Ask me each time", "I ask before choosing phone or cloud."),
    ;

    companion object {
        fun fromName(name: String?): RoutingPolicy =
            entries.firstOrNull { it.name == name } ?: CLOUD_ONLY
    }
}

/** Kinds of work that can optionally run on this phone. */
enum class LocalCapability(
    val label: String,
    val detail: String,
    /** Plain label shown when this work cannot run in Local-only mode. */
    val cloudOnlyLabel: String,
) {
    SPEECH_TO_TEXT(
        "Listening (speech to text)",
        "Turn your voice into words.",
        "Needs the cloud or the phone's built-in listening",
    ),
    TEXT_TO_SPEECH(
        "Speaking (text to speech)",
        "Read replies aloud.",
        "Needs the cloud or the phone's built-in voice",
    ),
    VOICE_ACTIVITY(
        "Hearing when you speak",
        "Notice when you start and stop talking, during voice input only.",
        "Cloud voice feature — not available in Local-only",
    ),
    WAKE_WORD(
        "Wake word",
        "Listen for a wake phrase. Separate switch, off by default, " +
            "never on in the background unless you turn it on here.",
        "Wake word is on-phone only; it stays off unless you enable it",
    ),
    OCR_DOCUMENTS(
        "Reading text and documents",
        "Read text from images, PDFs and documents on this phone.",
        "Needs a cloud reader or an on-phone reader",
    ),
    LOCAL_INFERENCE(
        "On-phone AI thinking",
        "Small AI models that think on this phone (including memory " +
            "search helpers). No model is included in this version.",
        "Cloud-only in this version — no on-phone model is included yet",
    ),
    ;

    companion object {
        fun fromName(name: String?): LocalCapability? =
            entries.firstOrNull { it.name == name }
    }
}

/** One capability's owner choices. Everything defaults to off. */
data class CapabilitySetting(
    val enabled: Boolean = false,
    /** Preferred engine id (provider-catalogue id); null = no preference. */
    val preferredEngineId: String? = null,
    val policy: RoutingPolicy = RoutingPolicy.CLOUD_ONLY,
)

enum class LoadingPolicy(val label: String) {
    ON_DEMAND("Load only when needed"),
    KEEP_READY("Keep ready in memory"),
}

enum class ComputeChoice(val label: String) {
    AUTO("Automatic"),
    CPU("Processor (CPU)"),
    GPU("Graphics (GPU), where supported"),
}

enum class QualityChoice(val label: String) {
    BALANCED("Balanced"),
    QUALITY("Best quality"),
    PERFORMANCE("Fastest / lightest"),
}

/** Performance controls. Persisted; only matter once an engine runs. */
data class PerformancePrefs(
    /** Soft memory target for on-phone engines, MB. */
    val memoryTargetMb: Int = 512,
    val loadingPolicy: LoadingPolicy = LoadingPolicy.ON_DEMAND,
    /** Unload an idle engine after this many minutes; 0 = never. */
    val idleUnloadMinutes: Int = 10,
    /** Prefer lighter work when the battery is low. */
    val batterySensitive: Boolean = true,
    /** Allow engines to keep working in the background. Off by default. */
    val backgroundAllowed: Boolean = false,
    val compute: ComputeChoice = ComputeChoice.AUTO,
    val quality: QualityChoice = QualityChoice.BALANCED,
) {
    fun sanitised(): PerformancePrefs = copy(
        memoryTargetMb = memoryTargetMb.coerceIn(128, 4096),
        idleUnloadMinutes = idleUnloadMinutes.coerceIn(0, 240),
    )
}

/**
 * All local-intelligence preferences. [fresh] is the fresh-install and
 * post-reset state: cloud-powered, master off, every capability off,
 * wake word off, background off.
 */
data class LocalPrefs(
    val mode: ProcessingMode = ProcessingMode.CLOUD_POWERED,
    val masterEnabled: Boolean = false,
    val capabilities: Map<LocalCapability, CapabilitySetting> =
        LocalCapability.entries.associateWith { CapabilitySetting() },
    val performance: PerformancePrefs = PerformancePrefs(),
) {
    fun setting(capability: LocalCapability): CapabilitySetting =
        capabilities[capability] ?: CapabilitySetting()

    /** Wake listening is its own explicit opt-in, never implied. */
    val wakeWordEnabled: Boolean
        get() = masterEnabled && setting(LocalCapability.WAKE_WORD).enabled &&
            mode != ProcessingMode.CLOUD_POWERED

    /** True when any optional on-phone engine may run at all. */
    val anyLocalEnabled: Boolean
        get() = masterEnabled && mode != ProcessingMode.CLOUD_POWERED &&
            capabilities.values.any { it.enabled }

    fun withMode(next: ProcessingMode): LocalPrefs = copy(mode = next)

    fun withMaster(enabled: Boolean): LocalPrefs = copy(masterEnabled = enabled)

    fun withCapability(
        capability: LocalCapability,
        setting: CapabilitySetting,
    ): LocalPrefs = copy(capabilities = capabilities + (capability to setting))

    /** Removing an engine clears preferences that pointed at it. */
    fun onEngineRemoved(engineId: String): LocalPrefs = copy(
        capabilities = capabilities.mapValues { (_, s) ->
            if (s.preferredEngineId == engineId) {
                s.copy(preferredEngineId = null)
            } else {
                s
            }
        },
    )

    companion object {
        fun fresh(): LocalPrefs = LocalPrefs()

        /**
         * An update must never silently enable local intelligence.
         * Whatever was stored before is kept only where it decodes
         * exactly; anything unknown decodes to the disabled default.
         */
        fun afterUpdate(stored: String?): LocalPrefs =
            LocalPrefsCodec.decode(stored)
    }
}

/**
 * Stable text codec for DataStore (one additive key). Format:
 * `v1|mode|master|CAP:enabled:engine:policy;...|perf fields`.
 * Decoding is tolerant: unknown tokens are ignored, missing fields use
 * disabled defaults, and a corrupt value yields [LocalPrefs.fresh] —
 * never an enabled state the owner did not choose.
 */
object LocalPrefsCodec {
    private const val VERSION = "v1"

    fun encode(prefs: LocalPrefs): String {
        val caps = LocalCapability.entries.joinToString(";") { cap ->
            val s = prefs.setting(cap)
            listOf(
                cap.name,
                if (s.enabled) "1" else "0",
                s.preferredEngineId ?: "",
                s.policy.name,
            ).joinToString(":")
        }
        val p = prefs.performance.sanitised()
        val perf = listOf(
            p.memoryTargetMb.toString(),
            p.loadingPolicy.name,
            p.idleUnloadMinutes.toString(),
            if (p.batterySensitive) "1" else "0",
            if (p.backgroundAllowed) "1" else "0",
            p.compute.name,
            p.quality.name,
        ).joinToString(":")
        return listOf(
            VERSION,
            prefs.mode.name,
            if (prefs.masterEnabled) "1" else "0",
            caps,
            perf,
        ).joinToString("|")
    }

    fun decode(stored: String?): LocalPrefs {
        if (stored.isNullOrBlank()) return LocalPrefs.fresh()
        val parts = stored.split("|")
        if (parts.size < 5 || parts[0] != VERSION) return LocalPrefs.fresh()
        val caps = LocalCapability.entries.associateWith { CapabilitySetting() }
            .toMutableMap()
        parts[3].split(";").forEach { token ->
            val f = token.split(":")
            if (f.size == 4) {
                val cap = LocalCapability.fromName(f[0])
                if (cap != null) {
                    caps[cap] = CapabilitySetting(
                        enabled = f[1] == "1",
                        preferredEngineId = f[2].ifBlank { null },
                        policy = RoutingPolicy.fromName(f[3]),
                    )
                }
            }
        }
        val pf = parts[4].split(":")
        val perf = if (pf.size == 7) {
            PerformancePrefs(
                memoryTargetMb = pf[0].toIntOrNull() ?: 512,
                loadingPolicy = LoadingPolicy.entries
                    .firstOrNull { it.name == pf[1] } ?: LoadingPolicy.ON_DEMAND,
                idleUnloadMinutes = pf[2].toIntOrNull() ?: 10,
                batterySensitive = pf[3] == "1",
                backgroundAllowed = pf[4] == "1",
                compute = ComputeChoice.entries
                    .firstOrNull { it.name == pf[5] } ?: ComputeChoice.AUTO,
                quality = QualityChoice.entries
                    .firstOrNull { it.name == pf[6] } ?: QualityChoice.BALANCED,
            ).sanitised()
        } else {
            PerformancePrefs()
        }
        return LocalPrefs(
            mode = ProcessingMode.fromName(parts[1]),
            masterEnabled = parts[2] == "1",
            capabilities = caps,
            performance = perf,
        )
    }
}

/** What the router decided, in plain words for the bubble/UI. */
enum class DispatchDecision {
    USE_LOCAL,
    USE_CLOUD,
    ASK_USER,
    /** Local-only (or local-only policy) and no ready local engine. */
    BLOCKED_LOCAL_ONLY,
    /** Local was required by policy but is off/not ready. */
    BLOCKED_NO_LOCAL,
    /** Cloud was required by policy but is unavailable. */
    BLOCKED_NO_CLOUD,
}

data class DispatchResult(
    val decision: DispatchDecision,
    val plainMessage: String,
) {
    val mayUseCloud: Boolean get() = decision == DispatchDecision.USE_CLOUD
    val mayUseLocal: Boolean get() = decision == DispatchDecision.USE_LOCAL
}

/**
 * The single routing rule-set for local vs cloud. Callers supply facts
 * (is a local engine ready? is the cloud available? is this content
 * private? did the local/cloud attempt just fail? what did the owner
 * answer when asked?) and obey the result. Nothing here silently sends
 * private local content to the cloud.
 */
object LocalRouter {

    fun decide(
        prefs: LocalPrefs,
        capability: LocalCapability,
        localReady: Boolean,
        cloudAvailable: Boolean = true,
        privateContent: Boolean = false,
        localFailed: Boolean = false,
        cloudFailed: Boolean = false,
        askAnswerUseCloud: Boolean? = null,
    ): DispatchResult {
        val setting = prefs.setting(capability)
        val localUsable = prefs.masterEnabled && setting.enabled &&
            localReady && !localFailed

        fun blockedLocalOnly(): DispatchResult = DispatchResult(
            DispatchDecision.BLOCKED_LOCAL_ONLY,
            "Local-only is on, so I won't send this to the cloud. " +
                capability.cloudOnlyLabel +
                ". Switch to Hybrid or Cloud-powered in " +
                "Settings → On-phone AI if you want me to use the cloud.",
        )

        fun ask(): DispatchResult = when (askAnswerUseCloud) {
            true -> if (cloudAvailable && !cloudFailed) {
                DispatchResult(
                    DispatchDecision.USE_CLOUD,
                    "Using the cloud, as you chose.",
                )
            } else {
                DispatchResult(
                    DispatchDecision.BLOCKED_NO_CLOUD,
                    "The cloud isn't available right now, so I stopped " +
                        "instead of guessing.",
                )
            }
            false -> if (localUsable) {
                DispatchResult(
                    DispatchDecision.USE_LOCAL,
                    "Using this phone, as you chose.",
                )
            } else {
                DispatchResult(
                    DispatchDecision.BLOCKED_NO_LOCAL,
                    "No on-phone engine is ready for this yet, so I " +
                        "stopped. Your place is saved.",
                )
            }
            null -> DispatchResult(
                DispatchDecision.ASK_USER,
                "Should I use this phone or the cloud for " +
                    capability.label.lowercase() + "?",
            )
        }

        return when (prefs.mode) {
            ProcessingMode.CLOUD_POWERED ->
                if (cloudAvailable && !cloudFailed) {
                    DispatchResult(
                        DispatchDecision.USE_CLOUD,
                        "Using your AI keys (cloud-powered).",
                    )
                } else {
                    DispatchResult(
                        DispatchDecision.BLOCKED_NO_CLOUD,
                        "The cloud isn't available right now. On-phone " +
                            "engines are off in Cloud-powered mode; " +
                            "switch to Hybrid in Settings → On-phone " +
                            "AI to use them.",
                    )
                }

            ProcessingMode.LOCAL_ONLY ->
                if (localUsable) {
                    DispatchResult(
                        DispatchDecision.USE_LOCAL,
                        "Working on this phone only.",
                    )
                } else {
                    blockedLocalOnly()
                }

            ProcessingMode.HYBRID -> when (setting.policy) {
                RoutingPolicy.LOCAL_ONLY ->
                    if (localUsable) {
                        DispatchResult(
                            DispatchDecision.USE_LOCAL,
                            "Working on this phone only, as you set.",
                        )
                    } else {
                        blockedLocalOnly()
                    }

                RoutingPolicy.CLOUD_ONLY ->
                    if (cloudAvailable && !cloudFailed) {
                        DispatchResult(
                            DispatchDecision.USE_CLOUD,
                            "Using the cloud, as you set.",
                        )
                    } else {
                        DispatchResult(
                            DispatchDecision.BLOCKED_NO_CLOUD,
                            "The cloud isn't available right now, and " +
                                "this work is set to cloud only.",
                        )
                    }

                RoutingPolicy.LOCAL_FIRST_CLOUD_FALLBACK -> when {
                    localUsable -> DispatchResult(
                        DispatchDecision.USE_LOCAL,
                        "Trying this phone first.",
                    )
                    // Never silently send private local content out.
                    privateContent -> ask()
                    cloudAvailable && !cloudFailed -> DispatchResult(
                        DispatchDecision.USE_CLOUD,
                        "This phone couldn't do it, so the cloud is " +
                            "helping — your setting allows that backup.",
                    )
                    else -> DispatchResult(
                        DispatchDecision.BLOCKED_NO_LOCAL,
                        "This phone couldn't do it and the cloud " +
                            "isn't available. Your place is saved.",
                    )
                }

                RoutingPolicy.CLOUD_FIRST_LOCAL_FALLBACK -> when {
                    cloudAvailable && !cloudFailed -> DispatchResult(
                        DispatchDecision.USE_CLOUD,
                        "Trying the cloud first.",
                    )
                    localUsable -> DispatchResult(
                        DispatchDecision.USE_LOCAL,
                        "The cloud couldn't help, so this phone is " +
                            "trying — your setting allows that backup.",
                    )
                    else -> DispatchResult(
                        DispatchDecision.BLOCKED_NO_CLOUD,
                        "The cloud couldn't help and no on-phone " +
                            "engine is ready. Your place is saved.",
                    )
                }

                RoutingPolicy.ASK_EACH_TIME -> ask()
            }
        }
    }

    /**
     * Microphone rules: voice input may use the mic only while the
     * owner is actively speaking to LETSDIVE; wake listening only with
     * its own explicit switch. There is no background mic otherwise.
     */
    fun microphoneAllowed(
        prefs: LocalPrefs,
        activeVoiceInput: Boolean,
        wakeListening: Boolean,
    ): Boolean = when {
        wakeListening -> prefs.wakeWordEnabled
        activeVoiceInput -> true
        else -> false
    }
}

/** Honest engine states shown in the UI. */
enum class EngineState(val label: String) {
    INSTALLED("Installed"),
    READY("Ready"),
    RUNNING("Running"),
    DISABLED("Disabled"),
    DOWNLOAD_REQUIRED("Download required"),
    INCOMPATIBLE("Incompatible"),
    UNSUPPORTED("Unsupported"),
    FAILED("Failed"),
}

/** What is known about an installed engine/model on this phone. */
data class InstallRecord(
    val engineId: String,
    val installed: Boolean = false,
    val version: String = "",
    val installedBytes: Long = 0,
    /** Package integrity (type + SHA-256 + provenance) verified. */
    val integrityVerified: Boolean = false,
    /** Engine actually loaded without error. */
    val loadTestPassed: Boolean = false,
    /** Engine did real work in a test (not just loaded). */
    val functionalTestPassed: Boolean = false,
    val lastTestMillis: Long = 0,
    val lastTestNote: String = "",
    val failed: Boolean = false,
) {
    /** Ready means verified + loaded + actually tested. Nothing less. */
    val isReady: Boolean
        get() = installed && integrityVerified && loadTestPassed &&
            functionalTestPassed && !failed
}

/** Device facts used for compatibility checks. */
data class DeviceProfile(
    val abis: List<String> = listOf("arm64-v8a"),
    val androidSdk: Int = 0,
    val freeStorageBytes: Long = 0,
    val totalRamMb: Int = 0,
)

/**
 * One optional engine, sourced from the provider catalogue's local
 * entries (single source of truth for name/licence notes/status).
 * Unknown size/language facts stay unknown — never invented.
 */
data class LocalEngineInfo(
    val id: String,
    val name: String,
    val capabilities: List<LocalCapability>,
    val licence: String,
    val plainNote: String,
    val sourceUrl: String,
    /** True for Android platform features that already work. */
    val platformWorking: Boolean,
    /** Download size if a verified package exists; null = not confirmed. */
    val downloadBytes: Long? = null,
    val languages: String = "Depends on the model you choose",
    val offlineNote: String = "Works fully offline once installed",
    val performanceNote: String = "Not measured on this phone yet",
    val minAndroidSdk: Int = 0,
    val supportedAbis: List<String> = emptyList(),
    val limitsNote: String = "",
) {
    val sizeLabel: String
        get() = downloadBytes?.let { formatBytes(it) }
            ?: "Size not confirmed yet"
}

fun formatBytes(bytes: Long): String = when {
    bytes <= 0 -> "0 B"
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    bytes < 1024L * 1024 * 1024 -> "${bytes / (1024 * 1024)} MB"
    else -> "${bytes / (1024L * 1024 * 1024)} GB"
}

/**
 * Registry of optional engines, built from [ProviderRegistry] local
 * entries so names, licence cautions and bundled/not-bundled truth stay
 * in one place. No engine is bundled in this build except the Android
 * platform voice/document features that already work.
 */
object LocalEngineRegistry {

    private data class Spec(
        val id: String,
        val capabilities: List<LocalCapability>,
        val licence: String,
        val languages: String = "Depends on the model you choose",
        val limitsNote: String = "",
    )

    private val specs = listOf(
        Spec(
            "android-speech-recognizer",
            listOf(LocalCapability.SPEECH_TO_TEXT),
            "Android platform feature",
            languages = "Your phone's speech languages",
            limitsNote = "On-device when your phone supports it; " +
                "otherwise your phone's speech service may use its " +
                "servers. This stays the voice path either way.",
        ),
        Spec(
            "sherpa-onnx",
            listOf(
                LocalCapability.SPEECH_TO_TEXT,
                LocalCapability.TEXT_TO_SPEECH,
                LocalCapability.VOICE_ACTIVITY,
                LocalCapability.WAKE_WORD,
            ),
            "Apache-2.0 toolkit; per-model licences vary (espeak-ng " +
                "component is GPL) — checked per model before download",
        ),
        Spec(
            "whisper-cpp",
            listOf(LocalCapability.SPEECH_TO_TEXT),
            "MIT (code and Whisper models)",
        ),
        Spec(
            "vosk",
            listOf(LocalCapability.SPEECH_TO_TEXT),
            "Apache-2.0 toolkit; some models AGPL/LGPL — checked per model",
        ),
        Spec(
            "piper",
            listOf(LocalCapability.TEXT_TO_SPEECH),
            "GPL-3.0; voices carry per-voice licences — checked per voice",
        ),
        Spec(
            "android-tts",
            listOf(LocalCapability.TEXT_TO_SPEECH),
            "Android platform feature",
            languages = "Voices installed on your phone",
            limitsNote = "Uses your phone's installed voice engine. " +
                "This stays the speaking path either way.",
        ),
        Spec(
            "silero-vad",
            listOf(LocalCapability.VOICE_ACTIVITY),
            "MIT",
            languages = "Language-independent",
        ),
        Spec(
            "openwakeword",
            listOf(LocalCapability.WAKE_WORD),
            "Code Apache-2.0; ready-made wake words are " +
                "non-commercial — a custom wake word is needed",
            limitsNote = "Off by default. No always-listening unless " +
                "you turn the wake switch on yourself.",
        ),
        Spec(
            "ml-kit",
            listOf(LocalCapability.OCR_DOCUMENTS),
            "Free Google SDK under Google terms",
            languages = "Many scripts; depends on the pack",
            limitsNote = "Reads on the phone; Google terms say input " +
                "and output are not sent to Google servers (usage " +
                "metrics may be).",
        ),
        Spec(
            "on-device-ocr",
            listOf(LocalCapability.OCR_DOCUMENTS),
            "Depends on the engine chosen",
        ),
        Spec(
            "local-document-parsers",
            listOf(LocalCapability.OCR_DOCUMENTS),
            "Android platform feature",
            languages = "Text already inside documents",
            limitsNote = "Reads PDFs and documents on this phone. " +
                "Scanned pictures still need a text reader above.",
        ),
        Spec(
            "onnx-runtime",
            listOf(LocalCapability.LOCAL_INFERENCE),
            "MIT",
            limitsNote = "A runtime that would host small on-phone " +
                "models. No model is included in this version, so " +
                "there is no offline AI thinking yet.",
        ),
        Spec(
            "local-embeddings",
            listOf(LocalCapability.LOCAL_INFERENCE),
            "Depends on the model chosen",
            limitsNote = "Would help memory search. Memory search " +
                "already works on this phone with text matching.",
        ),
    )

    val engines: List<LocalEngineInfo> = specs.mapNotNull { spec ->
        val profile = ProviderRegistry.provider(spec.id) ?: return@mapNotNull null
        LocalEngineInfo(
            id = spec.id,
            name = profile.displayName,
            capabilities = spec.capabilities,
            licence = spec.licence,
            plainNote = profile.plainNote,
            sourceUrl = profile.docsUrl,
            platformWorking =
                profile.integration == IntegrationStatus.LOCAL_WORKING,
            languages = spec.languages,
            limitsNote = spec.limitsNote,
        )
    }

    fun engine(id: String): LocalEngineInfo? =
        engines.firstOrNull { it.id == id }

    fun forCapability(capability: LocalCapability): List<LocalEngineInfo> =
        engines.filter { capability in it.capabilities }

    /** Default preferred engine per capability (platform first). */
    fun defaultEngineId(capability: LocalCapability): String? =
        forCapability(capability).firstOrNull { it.platformWorking }?.id
            ?: forCapability(capability).firstOrNull()?.id
}

/** Resolves the honest state of one engine for the UI and router. */
object EngineStateResolver {

    fun state(
        engine: LocalEngineInfo,
        prefs: LocalPrefs,
        record: InstallRecord?,
        device: DeviceProfile = DeviceProfile(),
        running: Boolean = false,
    ): EngineState {
        if (engine.minAndroidSdk > 0 && device.androidSdk in 1 until
            engine.minAndroidSdk
        ) {
            return EngineState.UNSUPPORTED
        }
        if (engine.supportedAbis.isNotEmpty() && device.abis.isNotEmpty() &&
            device.abis.none { it in engine.supportedAbis }
        ) {
            return EngineState.INCOMPATIBLE
        }
        val installed = engine.platformWorking || record?.installed == true
        if (!installed) return EngineState.DOWNLOAD_REQUIRED
        if (record?.failed == true) return EngineState.FAILED
        val anyCapabilityEnabled = engine.capabilities.any {
            prefs.setting(it).enabled
        }
        // Platform voice/documents keep working regardless of the
        // optional-engine switches; optional engines show Disabled
        // until the owner turns them on.
        if (!engine.platformWorking &&
            (!prefs.masterEnabled || !anyCapabilityEnabled)
        ) {
            return EngineState.DISABLED
        }
        if (running) return EngineState.RUNNING
        val ready = if (engine.platformWorking) {
            // Platform features are installed by Android; Ready still
            // requires an actual passed test recorded by the owner.
            record?.isReady == true
        } else {
            record?.isReady == true
        }
        return if (ready) EngineState.READY else EngineState.INSTALLED
    }

    /** Router fact: may this engine actually do work right now? */
    fun isUsable(
        engine: LocalEngineInfo,
        prefs: LocalPrefs,
        record: InstallRecord?,
        device: DeviceProfile = DeviceProfile(),
    ): Boolean {
        val s = state(engine, prefs, record, device)
        return s == EngineState.READY || s == EngineState.RUNNING ||
            // Installed platform features work today (voice/documents);
            // Ready is the stricter tested badge shown in the UI.
            (engine.platformWorking && s == EngineState.INSTALLED)
    }

    /** Any usable engine for a capability (preferred one first). */
    fun usableEngine(
        capability: LocalCapability,
        prefs: LocalPrefs,
        records: Map<String, InstallRecord>,
        device: DeviceProfile = DeviceProfile(),
    ): LocalEngineInfo? {
        val candidates = LocalEngineRegistry.forCapability(capability)
        val preferred = prefs.setting(capability).preferredEngineId
        val ordered = candidates.sortedByDescending { it.id == preferred }
        return ordered.firstOrNull {
            isUsable(it, prefs, records[it.id], device)
        }
    }
}

/**
 * Plain-words failure handling: what happened, that the place is
 * saved (checkpoint), and what the owner's policy allows next.
 * Fallback to the cloud is offered only when the policy already
 * allows it and the content is not private.
 */
object LocalFailure {
    fun explain(
        prefs: LocalPrefs,
        capability: LocalCapability,
        engineName: String,
        privateContent: Boolean = false,
    ): String {
        val base = "$engineName couldn't finish " +
            capability.label.lowercase() +
            " on this phone. Nothing was sent anywhere, and your " +
            "place is saved so we can pick up where we left off."
        val next = when {
            prefs.mode == ProcessingMode.LOCAL_ONLY ->
                " Local-only is on, so I stopped instead of using " +
                    "the cloud."
            prefs.mode == ProcessingMode.HYBRID &&
                prefs.setting(capability).policy ==
                RoutingPolicy.LOCAL_FIRST_CLOUD_FALLBACK &&
                !privateContent ->
                " Your setting allows a cloud backup, so I can ask " +
                    "the cloud next — or stop here if you prefer."
            privateContent ->
                " This looks private, so I won't send it to the " +
                    "cloud without asking you first."
            else ->
                " I stopped instead of switching quietly. You can " +
                    "change the rule in Settings → On-phone AI."
        }
        return base + next
    }
}
