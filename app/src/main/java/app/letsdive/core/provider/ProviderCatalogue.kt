package app.letsdive.core.provider

import app.letsdive.core.zerospend.PricingState

/**
 * The 51-entry catalogue. Consolidation note: the parent brief lists
 * 44 names; roadmap §9.2 repeats several across categories. Counting
 * distinct services (Cohere Embed vs Rerank, Jina Embeddings vs
 * Rerank, Azure Speech STT vs TTS, Deepgram STT vs Aura TTS, local
 * embeddings vs SQLite FTS, Android SpeechRecognizer vs Android TTS,
 * local document parsers) gives exactly 51 unique entries below.
 * Sources/dates per entry: docs/PROVIDER_REGISTRY.md.
 */
object ProviderRegistry {
    const val LAST_CHECKED = "2026-12-19"
    const val VERIFIED_DATE = LAST_CHECKED

    private fun pricing(status: FreeStatus): PricingState = when (status) {
        FreeStatus.VERIFIED_FREE, FreeStatus.FREE_LIMITED -> PricingState.VERIFIED_FREE
        FreeStatus.TRIAL -> PricingState.TRIAL
        FreeStatus.PAID -> PricingState.PAID
        FreeStatus.UNKNOWN -> PricingState.UNKNOWN
    }

    private fun model(
        id: String,
        name: String,
        status: FreeStatus,
        caps: Set<Capability> = setOf(Capability.TEXT, Capability.REASONING),
        rpd: Int? = null,
        rpm: Int? = null,
        context: Int? = null,
        note: String = "",
    ) = ModelProfile(
        modelId = id, displayName = name, capabilities = caps,
        pricingState = pricing(status), freeStatus = status,
        publishedFreeRpd = rpd, publishedFreeRpm = rpm,
        contextTokens = context, note = note,
    )

    /** Chat provider with a verified OpenAI-compatible endpoint. */
    private fun chat(
        id: String, name: String, host: String, endpoint: String,
        docs: String, pricingUrl: String, console: String,
        status: FreeStatus, model: ModelProfile,
        privacy: PrivacyClass = PrivacyClass.UNKNOWN,
        privacySummary: String = "Data handling not verified from an official " +
            "source in this pass; treat as non-sensitive content only.",
        card: Boolean? = false, plain: String, region: String =
            "India eligibility confirmed only at signup; no official " +
                "India restriction found in sources checked.",
    ) = ProviderProfile(
        providerId = id, displayName = name, apiHost = host,
        docsUrl = docs, pricingUrl = pricingUrl, consoleUrl = console,
        privacyClass = privacy, privacySummary = privacySummary,
        cardRequiredForFree = card, regionNote = region,
        lastVerifiedDate = LAST_CHECKED, models = listOf(model),
        adapterImplemented = true, category = ProviderCategory.GENERAL_AI,
        freeStatus = status, integration = IntegrationStatus.CHAT_ADAPTER,
        endpoint = endpoint, plainNote = plain,
    )

    /** Catalogued entry without a chat adapter in this build. */
    private fun entry(
        id: String, name: String, category: ProviderCategory,
        host: String, docs: String, pricingUrl: String, console: String,
        status: FreeStatus, integration: IntegrationStatus,
        models: List<ModelProfile> = emptyList(),
        endpoint: String? = null, keyId: String = id,
        needsKey: Boolean = true, card: Boolean? = null,
        privacy: PrivacyClass = PrivacyClass.UNKNOWN,
        privacySummary: String = "Data handling not verified from an official " +
            "source in this pass; treat as non-sensitive content only.",
        plain: String, region: String =
            "India eligibility confirmed only at signup; no official " +
                "India restriction found in sources checked.",
        auth: String = "API key in Authorization header",
        adapter: Boolean = false,
    ) = ProviderProfile(
        providerId = id, displayName = name, apiHost = host,
        docsUrl = docs, pricingUrl = pricingUrl, consoleUrl = console,
        privacyClass = privacy, privacySummary = privacySummary,
        cardRequiredForFree = card, regionNote = region,
        lastVerifiedDate = LAST_CHECKED, models = models,
        adapterImplemented = adapter, category = category,
        freeStatus = status, integration = integration,
        endpoint = endpoint, keyProviderId = keyId, needsKey = needsKey,
        plainNote = plain, authNote = auth,
    )

    // ---- General AI (18) -------------------------------------------------

    val GEMINI = chat(
        id = "gemini", name = "Gemini", host = "generativelanguage.googleapis.com",
        endpoint = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
        docs = "https://ai.google.dev/gemini-api/docs/openai",
        pricingUrl = "https://ai.google.dev/gemini-api/docs/pricing",
        console = "https://aistudio.google.com/api-keys",
        status = FreeStatus.FREE_LIMITED,
        model = model(
            "gemini-3.5-flash-lite", "Gemini 3.5 Flash-Lite",
            FreeStatus.FREE_LIMITED,
            caps = setOf(Capability.TEXT, Capability.VISION, Capability.REASONING),
            note = "Free input/output verified on official pricing page " +
                "2026-12-19; exact free quota is per-project in AI Studio, " +
                "not a public table, so no quota number is claimed.",
        ),
        privacy = PrivacyClass.MAY_TRAIN,
        privacySummary = "Free (unpaid) tier: Google states content may be " +
            "used to improve products and human reviewers may read it. " +
            "Do not send sensitive information on the free tier.",
        plain = "Free, but the exact free limit is not confirmed officially. " +
            "It joins auto-routing after a successful Test.",
    )

    val GROQ = chat(
        id = "groq", name = "Groq", host = "api.groq.com",
        endpoint = "https://api.groq.com/openai/v1/chat/completions",
        docs = "https://console.groq.com/docs/rate-limits",
        pricingUrl = "https://console.groq.com/docs/billing-faqs",
        console = "https://console.groq.com/keys",
        status = FreeStatus.FREE_LIMITED,
        model = model(
            "openai/gpt-oss-20b", "GPT-OSS 20B (Groq)",
            FreeStatus.FREE_LIMITED, context = 131_072,
            caps = setOf(Capability.TEXT, Capability.REASONING, Capability.TOOL_CALLING),
            note = "Free plan exists (official billing FAQ); published " +
                "free limits conflict between official-page reads, so the " +
                "console Limits page is authoritative and no number is claimed.",
        ),
        plain = "Free plan, exact limit not confirmed officially. " +
            "It joins auto-routing after a successful Test.",
    )

    val SAMBANOVA = chat(
        id = "sambanova", name = "SambaNova", host = "api.sambanova.ai",
        endpoint = "https://api.sambanova.ai/v1/chat/completions",
        docs = "https://docs.sambanova.ai/docs/en/models/rate-limits",
        pricingUrl = "https://docs.sambanova.ai/docs/en/models/rate-limits",
        console = "https://cloud.sambanova.ai/apis",
        status = FreeStatus.FREE_LIMITED,
        model = model(
            "gpt-oss-120b", "GPT-OSS 120B (SambaNova)",
            FreeStatus.FREE_LIMITED, rpd = 20,
            note = "Free tier when no payment method is linked; official " +
                "guide caps free use at 20 requests/day per model. " +
                "Models are labelled Preview.",
        ),
        plain = "Free with limits — about 20 requests a day per model.",
    )

    val OPENROUTER = chat(
        id = "openrouter", name = "OpenRouter", host = "openrouter.ai",
        endpoint = "https://openrouter.ai/api/v1/chat/completions",
        docs = "https://openrouter.ai/docs/guides/routing/routers/free-router",
        pricingUrl = "https://openrouter.ai/collections/free-models",
        console = "https://openrouter.ai/keys",
        status = FreeStatus.VERIFIED_FREE,
        model = model(
            "openrouter/free", "Free Models Router", FreeStatus.VERIFIED_FREE,
            rpd = 50, rpm = 20,
            note = "Routes to a currently-available free model; free " +
                "variants capped at 20 RPM / 50 RPD without a credit " +
                "purchase (official free-models page).",
        ),
        privacySummary = "Prompts go to the underlying model provider; " +
            "data handling varies by provider. Non-sensitive content only.",
        plain = "Free — 50 requests a day on free models.",
    )

    val CLOUDFLARE = entry(
        id = "cloudflare-workers-ai", name = "Cloudflare Workers AI",
        category = ProviderCategory.GENERAL_AI, host = "api.cloudflare.com",
        docs = "https://developers.cloudflare.com/workers-ai/",
        pricingUrl = "https://developers.cloudflare.com/workers-ai/platform/pricing/",
        console = "https://dash.cloudflare.com/",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.CHAT_ADAPTER,
        models = listOf(model(
            "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
            "Llama 3.3 70B (Cloudflare)", FreeStatus.FREE_LIMITED,
            note = "10,000 Neurons/day free on both plans, reset 00:00 UTC.",
        )),
        endpoint = "https://api.cloudflare.com/client/v4/accounts/{account_id}/ai/v1/chat/completions",
        card = false, adapter = true,
        plain = "Free with limits. Needs your Cloudflare account ID " +
            "as well as a key — add both below.",
    )

    val ZAI = chat(
        id = "zai-glm", name = "Z.AI / GLM", host = "api.z.ai",
        endpoint = "https://api.z.ai/api/paas/v4/chat/completions",
        docs = "https://docs.z.ai/",
        pricingUrl = "https://docs.z.ai/guides/overview/pricing",
        console = "https://z.ai/manage-apikey/apikey-list",
        status = FreeStatus.VERIFIED_FREE,
        model = model(
            "glm-4.7-flash", "GLM-4.7-Flash", FreeStatus.VERIFIED_FREE,
            note = "Listed at $0 on official pricing (checked 2026-12-19 " +
                "via secondary citation of the pricing page).",
        ),
        plain = "Free model. GLM-4.7-Flash costs nothing.",
    )

    val COHERE = chat(
        id = "cohere", name = "Cohere", host = "api.cohere.ai",
        endpoint = "https://api.cohere.ai/compatibility/v1/chat/completions",
        docs = "https://docs.cohere.com/docs/compatibility-api",
        pricingUrl = "https://cohere.com/pricing",
        console = "https://dashboard.cohere.com/api-keys",
        status = FreeStatus.TRIAL,
        model = model(
            "command-a-03-2025", "Command A (Cohere)", FreeStatus.TRIAL,
            note = "Trial key: about 1,000 API calls/month, not for " +
                "production/commercial use (official pricing).",
        ),
        plain = "Free trial key — about 1,000 calls a month.",
    )

    val OPENTYPHOON = chat(
        id = "opentyphoon", name = "OpenTyphoon", host = "api.opentyphoon.ai",
        endpoint = "https://api.opentyphoon.ai/v1/chat/completions",
        docs = "https://docs.opentyphoon.ai/en/api-reference/",
        pricingUrl = "https://opentyphoon.ai/",
        console = "https://opentyphoon.ai/",
        status = FreeStatus.FREE_LIMITED,
        model = model(
            "typhoon-v2.5-30b-a3b-instruct", "Typhoon v2.5 30B",
            FreeStatus.FREE_LIMITED, context = 131_072,
            note = "Free tier per official docs (200 RPM reported there). " +
                "Research showcase; usage data may improve models.",
        ),
        privacy = PrivacyClass.MAY_TRAIN,
        privacySummary = "Research showcase: usage data may be used to " +
            "improve the models (official docs).",
        plain = "Free with limits. Thai-focused research models.",
    )

    val REQUESTY = chat(
        id = "requesty", name = "Requesty", host = "router.requesty.ai",
        endpoint = "https://router.requesty.ai/v1/chat/completions",
        docs = "https://docs.requesty.ai/quickstart",
        pricingUrl = "https://www.requesty.ai/pricing",
        console = "https://app.requesty.ai/api-keys",
        status = FreeStatus.VERIFIED_FREE,
        model = model(
            "google/gemma-4-31b-it", "Gemma 4 31B (Requesty free)",
            FreeStatus.VERIFIED_FREE, rpd = 200,
            note = "Official quickstart: free models work at zero balance, " +
                "200 requests/day; no card to sign up.",
        ),
        plain = "Free models — 200 requests a day, no card.",
    )

    val ANYAPI = chat(
        id = "anyapi", name = "AnyAPI", host = "api.anyapi.ai",
        endpoint = "https://api.anyapi.ai/v1/chat/completions",
        docs = "https://docs.anyapi.ai/get-started/quick-start",
        pricingUrl = "https://anyapi.ai/pricing",
        console = "https://anyapi.ai/",
        status = FreeStatus.FREE_LIMITED,
        model = model(
            "qwen/qwen3.8-27b:free", "Qwen3.8 27B (AnyAPI free)",
            FreeStatus.FREE_LIMITED,
            note = "Endpoint and free tier (100 RPM) from official docs; " +
                "this free model id is secondary-sourced (probed " +
                "2026-12-17) and may rotate — Test will tell.",
        ),
        plain = "Free with limits. Model list may change.",
    )

    val MERKIUM = chat(
        id = "merkium", name = "Merkium", host = "chat.merkium.nl",
        endpoint = "https://chat.merkium.nl/api/v1/chat/completions",
        docs = "https://merkium.nl/docs",
        pricingUrl = "https://merkium.nl/pricing",
        console = "https://merkium.nl/",
        status = FreeStatus.VERIFIED_FREE,
        model = model(
            "ganymede-1.1", "Ganymede 1.1 (Merkium)", FreeStatus.VERIFIED_FREE,
            rpm = 30,
            note = "Official docs: keys free, no card, 30 RPM per key; " +
                "current models listed free. Check /models if it rotates.",
        ),
        privacy = PrivacyClass.NO_TRAINING,
        privacySummary = "Vendor states conversations are not used for " +
            "training (vendor words, checked 2026-12-19).",
        plain = "Free — no card, 30 requests a minute.",
    )

    val LLM7 = chat(
        id = "llm7", name = "LLM7", host = "api.llm7.io",
        endpoint = "https://api.llm7.io/v1/chat/completions",
        docs = "https://docs.llm7.io/guides/models",
        pricingUrl = "https://llm7.io/",
        console = "https://llm7.io/",
        status = FreeStatus.UNKNOWN,
        model = model(
            "default", "LLM7 default model", FreeStatus.UNKNOWN,
            note = "Official docs define the 'default' selector (first " +
                "available general model). Free allowance reports " +
                "conflict, so cost is honestly unconfirmed.",
        ),
        card = null,
        plain = "Cost not confirmed yet — only use a key you trust.",
    )

    val API_AIRFORCE = chat(
        id = "api-airforce", name = "Api.Airforce", host = "api.airforce",
        endpoint = "https://api.airforce/v1/chat/completions",
        docs = "https://api.airforce/docs/quickstart/",
        pricingUrl = "https://api.airforce/",
        console = "https://api.airforce/",
        status = FreeStatus.VERIFIED_FREE,
        model = model(
            "gpt-oss-20b", "GPT-OSS 20B (Api.Airforce free)",
            FreeStatus.VERIFIED_FREE, rpd = 1000, rpm = 1,
            note = "Official quickstart: free tier, no card, " +
                "1 RPM / 1,000 RPD on the free plan.",
        ),
        plain = "Free — slow (1 a minute) but 1,000 a day.",
    )

    val UNOROUTER = chat(
        id = "unorouter", name = "UnoRouter", host = "api.unorouter.com",
        endpoint = "https://api.unorouter.com/v1/chat/completions",
        docs = "https://unorouter.com/en/docs/platform/quickstart",
        pricingUrl = "https://unorouter.com/en/blog/free-ai-api",
        console = "https://unorouter.com/",
        status = FreeStatus.VERIFIED_FREE,
        model = model(
            "gpt-oss-120b:free", "GPT-OSS 120B (UnoRouter free)",
            FreeStatus.VERIFIED_FREE, rpm = 1,
            note = "Official docs: ':free' models cost nothing, " +
                "1 request/minute per free model, no card.",
        ),
        plain = "Free models — 1 request a minute each.",
    )

    val CEREBRAS = chat(
        id = "cerebras", name = "Cerebras", host = "api.cerebras.ai",
        endpoint = "https://api.cerebras.ai/v1/chat/completions",
        docs = "https://inference-docs.cerebras.ai/resources/openai",
        pricingUrl = "https://www.cerebras.ai/pricing",
        console = "https://cloud.cerebras.ai/",
        status = FreeStatus.TRIAL,
        model = model(
            "gpt-oss-120b", "GPT-OSS 120B (Cerebras)", FreeStatus.TRIAL,
            note = "No permanent free tier: one-time $5 credit after " +
                "adding a payment method, expires in 30 days.",
        ),
        card = true,
        plain = "Free trial credit ($5) — needs a payment method.",
    )

    val ALIBABA = entry(
        id = "alibaba-model-studio", name = "Alibaba Model Studio",
        category = ProviderCategory.GENERAL_AI, host = "maas.aliyuncs.com",
        docs = "https://www.alibabacloud.com/help/en/model-studio/compatibility-of-openai-with-dashscope",
        pricingUrl = "https://www.alibabacloud.com/help/en/model-studio/model-pricing",
        console = "https://modelstudio.console.alibabacloud.com/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "qwen3.8-flash", "Qwen3.8 Flash (Alibaba)", FreeStatus.TRIAL,
            note = "New-user free quota reported ~1M tokens/model for " +
                "90 days (secondary); keys are region/workspace-bound.",
        )),
        endpoint = "https://{WorkspaceId}.<region>.maas.aliyuncs.com/compatible-mode/v1/chat/completions",
        plain = "Free trial quota, but it needs your workspace ID too — " +
            "not connected yet.",
    )

    val NVIDIA = chat(
        id = "nvidia-nim", name = "NVIDIA NIM", host = "integrate.api.nvidia.com",
        endpoint = "https://integrate.api.nvidia.com/v1/chat/completions",
        docs = "https://docs.api.nvidia.com/nim/reference/llm-apis",
        pricingUrl = "https://build.nvidia.com/",
        console = "https://build.nvidia.com/",
        status = FreeStatus.FREE_LIMITED,
        model = model(
            "openai/gpt-oss-120b", "GPT-OSS 120B (NVIDIA NIM)",
            FreeStatus.FREE_LIMITED,
            note = "Free Developer Program access for prototyping, no " +
                "card; per-model rate limits not officially published. " +
                "Catalogue rotates.",
        ),
        plain = "Free for prototyping with limits. Models rotate.",
    )

    val SCALEWAY = chat(
        id = "scaleway", name = "Scaleway", host = "api.scaleway.ai",
        endpoint = "https://api.scaleway.ai/v1/chat/completions",
        docs = "https://www.scaleway.com/en/docs/generative-apis/quickstart",
        pricingUrl = "https://www.scaleway.com/en/generative-apis/",
        console = "https://console.scaleway.com/",
        status = FreeStatus.TRIAL,
        model = model(
            "llama-3.1-8b-instruct", "Llama 3.1 8B (Scaleway)",
            FreeStatus.TRIAL,
            note = "Official quickstart model; first 1M tokens free, " +
                "then pay-per-token.",
        ),
        plain = "Free trial — first 1M tokens free.",
    )

    // ---- Speech (14) ------------------------------------------------------

    val GEMINI_LIVE = entry(
        id = "gemini-live", name = "Gemini Live", category = ProviderCategory.SPEECH,
        host = "generativelanguage.googleapis.com",
        docs = "https://ai.google.dev/gemini-api/docs/live",
        pricingUrl = "https://ai.google.dev/gemini-api/docs/pricing",
        console = "https://aistudio.google.com/api-keys",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "gemini-live-1", "Gemini Live", FreeStatus.FREE_LIMITED,
            caps = setOf(Capability.REALTIME_VOICE, Capability.TRANSCRIPTION, Capability.TTS),
            note = "WebSocket live voice; model naming in flux Dec 2026. " +
                "Free tier free-of-charge with token-per-minute limits.",
        )),
        endpoint = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent",
        keyId = "gemini", card = false, privacy = PrivacyClass.MAY_TRAIN,
        privacySummary = "Free tier content may be used to improve " +
            "products (Google terms).",
        plain = "Free with limits. Live voice — not connected yet.",
    )

    val GROQ_WHISPER = entry(
        id = "groq-whisper", name = "Groq Whisper", category = ProviderCategory.SPEECH,
        host = "api.groq.com",
        docs = "https://console.groq.com/docs/speech-to-text",
        pricingUrl = "https://console.groq.com/docs/billing-faqs",
        console = "https://console.groq.com/keys",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "whisper-large-v3-turbo", "Whisper Large V3 Turbo (Groq)",
            FreeStatus.FREE_LIMITED, caps = setOf(Capability.TRANSCRIPTION),
            note = "Official docs endpoint; free-plan limits conflict " +
                "between reads, console Limits page authoritative. " +
                "25 MB file cap on free tier.",
        )),
        endpoint = "https://api.groq.com/openai/v1/audio/transcriptions",
        keyId = "groq", card = false,
        plain = "Free with limits. Uses your Groq key. Speech to text.",
    )

    val AZURE_STT = entry(
        id = "azure-speech-stt", name = "Azure Speech (speech to text)",
        category = ProviderCategory.SPEECH, host = "speech.microsoft.com",
        docs = "https://learn.microsoft.com/azure/ai-services/speech-service/",
        pricingUrl = "https://azure.microsoft.com/en-in/pricing/details/speech/",
        console = "https://portal.azure.com/",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "azure-speech-stt", "Azure Speech STT", FreeStatus.FREE_LIMITED,
            caps = setOf(Capability.TRANSCRIPTION),
            note = "Free F0: 5 audio hours/month (official pricing). " +
                "Needs an Azure resource + region, not just a key.",
        )),
        plain = "Free with limits (5 hours a month) — needs Azure setup.",
    )

    val AZURE_TTS = entry(
        id = "azure-speech-tts", name = "Azure Speech (text to speech)",
        category = ProviderCategory.SPEECH, host = "speech.microsoft.com",
        docs = "https://learn.microsoft.com/azure/ai-services/speech-service/",
        pricingUrl = "https://azure.microsoft.com/en-in/pricing/details/speech/",
        console = "https://portal.azure.com/",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "azure-neural-tts", "Azure Neural TTS", FreeStatus.FREE_LIMITED,
            caps = setOf(Capability.TTS),
            note = "Free F0: 0.5M characters/month neural TTS (official).",
        )),
        keyId = "azure-speech-stt",
        plain = "Free with limits — needs Azure setup.",
    )

    val CARTESIA = entry(
        id = "cartesia", name = "Cartesia", category = ProviderCategory.SPEECH,
        host = "api.cartesia.ai", docs = "https://docs.cartesia.ai/",
        pricingUrl = "https://cartesia.ai/pricing",
        console = "https://play.cartesia.ai/",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "sonic-3.6", "Sonic (Cartesia)", FreeStatus.FREE_LIMITED,
            caps = setOf(Capability.TTS, Capability.TRANSCRIPTION),
            note = "Free plan 20,000 credits/month, no commercial " +
                "licence on free (official pricing via secondary).",
        )),
        endpoint = "https://api.cartesia.ai/tts/bytes",
        plain = "Free with limits. Needs a voice choice — not connected yet.",
    )

    val ELEVENLABS = entry(
        id = "elevenlabs", name = "ElevenLabs", category = ProviderCategory.SPEECH,
        host = "api.elevenlabs.io", docs = "https://elevenlabs.io/docs",
        pricingUrl = "https://elevenlabs.io/pricing",
        console = "https://elevenlabs.io/app/settings/api-keys",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "eleven_multilingual_v2", "Eleven Multilingual v2",
            FreeStatus.FREE_LIMITED, caps = setOf(Capability.TTS),
            note = "Free plan 10,000 credits/month, no commercial " +
                "licence; a voice_id from your account is required.",
        )),
        endpoint = "https://api.elevenlabs.io/v1/text-to-speech/{voice_id}",
        auth = "xi-api-key header",
        plain = "Free with limits. Natural voices; needs a voice ID.",
    )

    val DEEPGRAM = entry(
        id = "deepgram", name = "Deepgram", category = ProviderCategory.SPEECH,
        host = "api.deepgram.com",
        docs = "https://developers.deepgram.com/docs/pre-recorded-audio",
        pricingUrl = "https://deepgram.com/pricing",
        console = "https://console.deepgram.com/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "nova-3", "Nova-3 (Deepgram)", FreeStatus.TRIAL,
            caps = setOf(Capability.TRANSCRIPTION),
            note = "\$200 free credit, no card (official pricing; expiry " +
                "wording conflicts between pricing page and docs).",
        )),
        endpoint = "https://api.deepgram.com/v1/listen?model=nova-3&smart_format=true",
        card = false, auth = "Authorization: Token <key>",
        plain = "Free trial credit (\$200). Speech to text.",
    )

    val DEEPGRAM_TTS = entry(
        id = "deepgram-aura-tts", name = "Deepgram Aura TTS",
        category = ProviderCategory.SPEECH, host = "api.deepgram.com",
        docs = "https://developers.deepgram.com/docs/text-to-speech",
        pricingUrl = "https://deepgram.com/pricing",
        console = "https://console.deepgram.com/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "aura-2", "Aura-2 (Deepgram)", FreeStatus.TRIAL,
            caps = setOf(Capability.TTS),
            note = "Draws on the same \$200 trial credit.",
        )),
        keyId = "deepgram", card = false, auth = "Authorization: Token <key>",
        plain = "Free trial credit. Text to speech — not connected yet.",
    )

    val ASSEMBLYAI = entry(
        id = "assemblyai", name = "AssemblyAI", category = ProviderCategory.SPEECH,
        host = "api.assemblyai.com", docs = "https://www.assemblyai.com/docs",
        pricingUrl = "https://www.assemblyai.com/pricing",
        console = "https://www.assemblyai.com/dashboard",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "universal-2", "Universal-2 (AssemblyAI)", FreeStatus.TRIAL,
            caps = setOf(Capability.TRANSCRIPTION),
            note = "\$50 free credits, no card (official pricing via " +
                "secondary). Async submit-and-poll API.",
        )),
        card = false,
        plain = "Free trial credit (\$50) — not connected yet.",
    )

    val GLADIA = entry(
        id = "gladia", name = "Gladia", category = ProviderCategory.SPEECH,
        host = "api.gladia.io", docs = "https://docs.gladia.io/",
        pricingUrl = "https://www.gladia.io/pricing",
        console = "https://app.gladia.io/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "solaria-1", "Solaria-1 (Gladia)", FreeStatus.TRIAL,
            caps = setOf(Capability.TRANSCRIPTION),
            note = "€50 free credits valid 1 year (official pricing). " +
                "Upload-and-poll API.",
        )),
        auth = "x-gladia-key header",
        plain = "Free trial credit (€50) — not connected yet.",
    )

    val SARVAM = entry(
        id = "sarvam", name = "Sarvam", category = ProviderCategory.SPEECH,
        host = "api.sarvam.ai", docs = "https://docs.sarvam.ai/",
        pricingUrl = "https://www.sarvam.ai/api-pricing",
        console = "https://dashboard.sarvam.ai/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "bulbul", "Bulbul TTS / Saaras STT (Sarvam)", FreeStatus.TRIAL,
            caps = setOf(Capability.TTS, Capability.TRANSCRIPTION),
            note = "₹100 free credits on signup, credits don't expire " +
                "(official pricing). Indian-language focus.",
        )),
        plain = "Free trial credit (₹100). Indian languages.",
    )

    val AWS_TRANSCRIBE = entry(
        id = "aws-transcribe", name = "AWS Transcribe",
        category = ProviderCategory.SPEECH, host = "transcribe.amazonaws.com",
        docs = "https://docs.aws.amazon.com/transcribe/",
        pricingUrl = "https://aws.amazon.com/transcribe/pricing/",
        console = "https://console.aws.amazon.com/transcribe/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "aws-transcribe", "AWS Transcribe", FreeStatus.TRIAL,
            caps = setOf(Capability.TRANSCRIPTION),
            note = "60 min/month free for 12 months on older accounts; " +
                "new AWS accounts get Free Tier credits instead. " +
                "SigV4-signed requests, S3-based jobs.",
        )),
        auth = "AWS SigV4 signing",
        plain = "Free trial limits — needs AWS setup.",
    )

    val AWS_POLLY = entry(
        id = "aws-polly", name = "AWS Polly", category = ProviderCategory.SPEECH,
        host = "polly.amazonaws.com", docs = "https://docs.aws.amazon.com/polly/",
        pricingUrl = "https://aws.amazon.com/polly/pricing/",
        console = "https://console.aws.amazon.com/polly/",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "aws-polly-neural", "AWS Polly Neural", FreeStatus.FREE_LIMITED,
            caps = setOf(Capability.TTS),
            note = "Standard voices 5M chars/month free; Neural 1M/month " +
                "for 12 months (official pricing). SigV4-signed.",
        )),
        keyId = "aws-transcribe", auth = "AWS SigV4 signing",
        plain = "Free with limits — needs AWS setup.",
    )

    val ANDROID_SR = entry(
        id = "android-speech-recognizer", name = "Android SpeechRecognizer",
        category = ProviderCategory.LOCAL_OFFLINE, host = "",
        docs = "https://developer.android.com/reference/android/speech/SpeechRecognizer",
        pricingUrl = "https://developer.android.com/reference/android/speech/SpeechRecognizer",
        console = "", status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.LOCAL_WORKING,
        models = listOf(model(
            "android-speech-recognizer", "Phone speech recognition",
            FreeStatus.VERIFIED_FREE, caps = setOf(Capability.TRANSCRIPTION),
            note = "On-device recognizer used when available; the generic " +
                "recognizer may stream audio to the device vendor's " +
                "servers — disclosed in voice settings.",
        )),
        needsKey = false, card = false,
        privacySummary = "On-device when the phone supports it; otherwise " +
            "audio may go to the device vendor's speech service.",
        plain = "Free. Works on this phone, no key.",
        region = "Depends on the phone's speech service.",
        auth = "None (Android API)",
    )

    val ANDROID_TTS = entry(
        id = "android-tts", name = "Android TextToSpeech",
        category = ProviderCategory.LOCAL_OFFLINE, host = "",
        docs = "https://developer.android.com/reference/android/speech/tts/TextToSpeech",
        pricingUrl = "https://developer.android.com/reference/android/speech/tts/TextToSpeech",
        console = "", status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.LOCAL_WORKING,
        models = listOf(model(
            "android-tts", "Phone voice", FreeStatus.VERIFIED_FREE,
            caps = setOf(Capability.TTS),
            note = "Uses the phone's installed TTS engine and voices.",
        )),
        needsKey = false, card = false,
        privacySummary = "Runs on the phone with its installed voice engine.",
        plain = "Free. Works on this phone, no key.",
        region = "Depends on installed voices.",
        auth = "None (Android API)",
    )

    // ---- Embeddings & search (6) -------------------------------------------

    val JINA_EMBED = entry(
        id = "jina-embeddings", name = "Jina Embeddings",
        category = ProviderCategory.EMBEDDINGS_SEARCH, host = "api.jina.ai",
        docs = "https://jina.ai/embeddings/",
        pricingUrl = "https://jina.ai/embeddings/",
        console = "https://jina.ai/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "jina-embeddings-v5-text-small", "Jina Embeddings v5 Small",
            FreeStatus.TRIAL, caps = setOf(Capability.EMBEDDINGS),
            note = "10M free tokens per new key, non-commercial free " +
                "grant (official dashboard via secondary).",
        )),
        endpoint = "https://api.jina.ai/v1/embeddings", keyId = "jina",
        card = false,
        plain = "Free trial tokens (10M). Helps memory search.",
    )

    val JINA_RERANK = entry(
        id = "jina-rerank", name = "Jina Rerank",
        category = ProviderCategory.EMBEDDINGS_SEARCH, host = "api.jina.ai",
        docs = "https://jina.ai/reranker/",
        pricingUrl = "https://jina.ai/reranker/",
        console = "https://jina.ai/",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "jina-reranker-v3.5", "Jina Reranker v3.5", FreeStatus.TRIAL,
            caps = setOf(Capability.RERANK),
            note = "Shares the 10M free-token pool with embeddings.",
        )),
        endpoint = "https://api.jina.ai/v1/rerank", keyId = "jina",
        card = false,
        plain = "Free trial tokens. Picks the best memory matches.",
    )

    val COHERE_EMBED = entry(
        id = "cohere-embed", name = "Cohere Embed",
        category = ProviderCategory.EMBEDDINGS_SEARCH, host = "api.cohere.com",
        docs = "https://docs.cohere.com/docs/embeddings",
        pricingUrl = "https://cohere.com/pricing",
        console = "https://dashboard.cohere.com/api-keys",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "embed-v4.0", "Embed v4.0 (Cohere)", FreeStatus.TRIAL,
            caps = setOf(Capability.EMBEDDINGS),
            note = "Trial key covers the API (~1,000 calls/month); " +
                "production Embed is paid per token.",
        )),
        endpoint = "https://api.cohere.com/v2/embed", keyId = "cohere",
        plain = "Free trial key. Uses your Cohere key.",
    )

    val COHERE_RERANK = entry(
        id = "cohere-rerank", name = "Cohere Rerank",
        category = ProviderCategory.EMBEDDINGS_SEARCH, host = "api.cohere.com",
        docs = "https://docs.cohere.com/docs/rerank",
        pricingUrl = "https://cohere.com/pricing",
        console = "https://dashboard.cohere.com/api-keys",
        status = FreeStatus.TRIAL,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "rerank-v3.5", "Rerank v3.5 (Cohere)", FreeStatus.TRIAL,
            caps = setOf(Capability.RERANK),
            note = "Trial key covers the API; production is paid per search.",
        )),
        endpoint = "https://api.cohere.com/v2/rerank", keyId = "cohere",
        plain = "Free trial key. Uses your Cohere key.",
    )

    val LOCAL_EMBEDDINGS = entry(
        id = "local-embeddings", name = "Local embeddings",
        category = ProviderCategory.LOCAL_OFFLINE, host = "",
        docs = "https://developer.android.com/edge/litert",
        pricingUrl = "https://developer.android.com/edge/litert",
        console = "", status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.NOT_BUNDLED,
        models = listOf(model(
            "local-embeddings", "On-phone embeddings", FreeStatus.VERIFIED_FREE,
            caps = setOf(Capability.EMBEDDINGS),
            note = "No embedding model is bundled in this build; memory " +
                "search uses text matching today (see SQLite FTS entry).",
        )),
        needsKey = false, card = false,
        privacySummary = "Would run fully on the phone once bundled.",
        plain = "Free, on-phone — not included yet.",
        region = "On-device.", auth = "None",
    )

    val SQLITE_FTS = entry(
        id = "sqlite-fts", name = "SQLite FTS (memory search)",
        category = ProviderCategory.LOCAL_OFFLINE, host = "",
        docs = "https://www.sqlite.org/fts5.html",
        pricingUrl = "https://www.sqlite.org/fts5.html",
        console = "", status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.LOCAL_WORKING,
        models = listOf(model(
            "sqlite-like-search", "Memory text search", FreeStatus.VERIFIED_FREE,
            caps = setOf(Capability.SEARCH),
            note = "Today memory search is SQLite LIKE matching; an FTS5 " +
                "index is the documented upgrade path, not yet shipped.",
        )),
        needsKey = false, card = false,
        privacySummary = "Fully on the phone.",
        plain = "Free. Searches your saved memory on this phone.",
        region = "On-device.", auth = "None",
    )

    // ---- OCR & documents (5) ------------------------------------------------

    val GOOGLE_VISION = entry(
        id = "google-vision", name = "Google Vision",
        category = ProviderCategory.OCR_DOCUMENTS, host = "vision.googleapis.com",
        docs = "https://cloud.google.com/vision/docs",
        pricingUrl = "https://cloud.google.com/vision/pricing",
        console = "https://console.cloud.google.com/",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REGISTRY_ONLY,
        models = listOf(model(
            "google-vision-ocr", "Vision text detection",
            FreeStatus.FREE_LIMITED, caps = setOf(Capability.OCR, Capability.VISION),
            note = "First 1,000 units/feature/month free, then paid; a " +
                "billing account is required even for free units.",
        )),
        card = true, auth = "Google Cloud credentials",
        plain = "Free with limits, but needs Google Cloud billing setup.",
    )

    val OCR_SPACE = entry(
        id = "ocr-space", name = "OCR.space",
        category = ProviderCategory.OCR_DOCUMENTS, host = "api.ocr.space",
        docs = "https://ocr.space/ocrapi",
        pricingUrl = "https://ocr.space/ocrapi",
        console = "https://ocr.space/ocrapi/freekey",
        status = FreeStatus.FREE_LIMITED,
        integration = IntegrationStatus.REST_ADAPTER,
        models = listOf(model(
            "ocr-space-engine-2", "OCR.space Engine 2",
            FreeStatus.FREE_LIMITED, caps = setOf(Capability.OCR),
            rpd = 500,
            note = "Free API: 25,000 requests/month, 500/day per IP, " +
                "1 MB files, 3 PDF pages (official API page).",
        )),
        endpoint = "https://api.ocr.space/parse/image", card = false,
        auth = "apikey header",
        plain = "Free with limits. Reads text from images and PDFs.",
    )

    val ML_KIT = entry(
        id = "ml-kit", name = "ML Kit",
        category = ProviderCategory.LOCAL_OFFLINE, host = "",
        docs = "https://developers.google.com/ml-kit/guides",
        pricingUrl = "https://developers.google.com/ml-kit/guides",
        console = "", status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.NOT_BUNDLED,
        models = listOf(model(
            "ml-kit-text-recognition", "ML Kit text recognition",
            FreeStatus.VERIFIED_FREE, caps = setOf(Capability.OCR),
            note = "Free on-device SDK; input/output not sent to Google " +
                "servers (metrics may be). Artifacts are absent from the " +
                "offline toolchain, so it is not bundled — NOT RUN.",
        )),
        needsKey = false, card = false,
        privacySummary = "On-device; Google terms say input/output are " +
            "not sent to Google servers, usage metrics may be.",
        plain = "Free, on-phone — not included yet.",
        region = "On-device.", auth = "None (SDK)",
    )

    val ON_DEVICE_OCR = entry(
        id = "on-device-ocr", name = "On-device OCR",
        category = ProviderCategory.LOCAL_OFFLINE, host = "",
        docs = "https://developers.google.com/ml-kit/vision/text-recognition",
        pricingUrl = "https://developers.google.com/ml-kit/vision/text-recognition",
        console = "", status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.NOT_BUNDLED,
        models = listOf(model(
            "on-device-ocr", "Phone OCR", FreeStatus.VERIFIED_FREE,
            caps = setOf(Capability.OCR),
            note = "Generic on-device OCR slot (ML Kit or Tesseract-class " +
                "engine); nothing bundled in this build.",
        )),
        needsKey = false, card = false,
        privacySummary = "Would run fully on the phone once bundled.",
        plain = "Free, on-phone — not included yet.",
        region = "On-device.", auth = "None",
    )

    val LOCAL_PARSERS = entry(
        id = "local-document-parsers", name = "Local document parsers",
        category = ProviderCategory.LOCAL_OFFLINE, host = "",
        docs = "https://developer.android.com/reference/android/graphics/pdf/PdfRenderer",
        pricingUrl = "https://developer.android.com/reference/android/graphics/pdf/PdfRenderer",
        console = "", status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.LOCAL_WORKING,
        models = listOf(model(
            "local-document-parsers", "Phone document reading",
            FreeStatus.VERIFIED_FREE, caps = setOf(Capability.OCR),
            note = "Android PdfRenderer + text extraction on-device; " +
                "scanned-image OCR still needs an OCR engine above.",
        )),
        needsKey = false, card = false,
        privacySummary = "Fully on the phone.",
        plain = "Free. Reads PDFs and documents on this phone.",
        region = "On-device.", auth = "None",
    )

    // ---- Local/offline engines (7) -------------------------------------------

    private fun localEngine(
        id: String, name: String, docs: String, caps: Set<Capability>,
        note: String, plain: String,
    ) = entry(
        id = id, name = name, category = ProviderCategory.LOCAL_OFFLINE,
        host = "", docs = docs, pricingUrl = docs, console = "",
        status = FreeStatus.VERIFIED_FREE,
        integration = IntegrationStatus.NOT_BUNDLED,
        models = listOf(model(id, name, FreeStatus.VERIFIED_FREE, caps = caps, note = note)),
        needsKey = false, card = false,
        privacySummary = "Would run fully on the phone once bundled.",
        plain = plain, region = "On-device.", auth = "None",
    )

    val SHERPA = localEngine(
        "sherpa-onnx", "sherpa-onnx", "https://github.com/k2-fsa/sherpa-onnx",
        setOf(Capability.TRANSCRIPTION, Capability.TTS, Capability.VAD),
        "Apache-2.0 toolkit; per-model licences vary and the espeak-ng " +
            "component is GPL — model choice needs a licence check. " +
            "Not bundled.",
        "Free, on-phone speech — not included yet.",
    )
    val VOSK = localEngine(
        "vosk", "Vosk", "https://alphacephei.com/vosk/",
        setOf(Capability.TRANSCRIPTION),
        "Apache-2.0 toolkit; some models are AGPL/LGPL. Not bundled.",
        "Free, on-phone speech to text — not included yet.",
    )
    val WHISPER_CPP = localEngine(
        "whisper-cpp", "whisper.cpp", "https://github.com/ggml-org/whisper.cpp",
        setOf(Capability.TRANSCRIPTION),
        "MIT code and MIT Whisper models. Not bundled (model size / " +
            "phone performance to verify on the Realme 15T).",
        "Free, on-phone Whisper — not included yet.",
    )
    val PIPER = localEngine(
        "piper", "Piper", "https://github.com/rhasspy/piper",
        setOf(Capability.TTS),
        "Current Piper is GPL-3.0 and voices carry per-voice licences, " +
            "many not commercial-cleared. Not bundled.",
        "Free, on-phone voice — not included yet.",
    )
    val SILERO = localEngine(
        "silero-vad", "Silero VAD", "https://github.com/snakers4/silero-vad",
        setOf(Capability.VAD),
        "MIT. Detects when you start/stop speaking. Not bundled.",
        "Free, on-phone voice detection — not included yet.",
    )
    val OPENWAKEWORD = localEngine(
        "openwakeword", "openWakeWord", "https://github.com/dscripka/openWakeWord",
        setOf(Capability.WAKE_WORD),
        "Code Apache-2.0 but pretrained wake words are non-commercial. " +
            "No always-listening hotword by default. Not bundled.",
        "Free wake word — not included yet, off by default by design.",
    )
    val ONNX_RUNTIME = localEngine(
        "onnx-runtime", "ONNX Runtime", "https://onnxruntime.ai/",
        setOf(Capability.EMBEDDINGS, Capability.TRANSCRIPTION, Capability.TTS),
        "MIT runtime that would host local models above. Not bundled.",
        "Free on-phone AI runtime — not included yet.",
    )

    /** All 51 catalogue entries, category order for the UI. */
    val ALL: List<ProviderProfile> = listOf(
        GEMINI, GROQ, SAMBANOVA, OPENROUTER, CLOUDFLARE, ZAI, COHERE,
        OPENTYPHOON, REQUESTY, ANYAPI, MERKIUM, LLM7, API_AIRFORCE,
        UNOROUTER, CEREBRAS, ALIBABA, NVIDIA, SCALEWAY,
        GEMINI_LIVE, GROQ_WHISPER, AZURE_STT, AZURE_TTS, CARTESIA,
        ELEVENLABS, DEEPGRAM, DEEPGRAM_TTS, ASSEMBLYAI, GLADIA, SARVAM,
        AWS_TRANSCRIBE, AWS_POLLY,
        JINA_EMBED, JINA_RERANK, COHERE_EMBED, COHERE_RERANK,
        GOOGLE_VISION, OCR_SPACE,
        ANDROID_SR, ANDROID_TTS, LOCAL_EMBEDDINGS, SQLITE_FTS, ML_KIT,
        ON_DEVICE_OCR, LOCAL_PARSERS, SHERPA, VOSK, WHISPER_CPP, PIPER,
        SILERO, OPENWAKEWORD, ONNX_RUNTIME,
    )

    val CHAT_PROVIDERS: List<ProviderProfile> = ALL.filter { it.isChatUsable }

    fun provider(id: String): ProviderProfile? = ALL.firstOrNull { it.providerId == id }

    fun model(providerId: String, modelId: String): ModelProfile? =
        provider(providerId)?.models?.firstOrNull { it.modelId == modelId }
}
