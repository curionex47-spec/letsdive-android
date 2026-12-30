# Provider Integration Status

Last checked: **2026-12-19**. Truthful status per entry; "adapter" means
code exists in this build, not that a live call was made (no live calls
were made in this pass — see PROVIDER_TEST_REPORT.md).

## Ultimate 51-entry update (2026-12-19)

LLM order is now the exact 18-step sequence (see
LLM_FALLBACK_SEQUENCE.md); order != permission. Capability chains
(STT/TTS/realtime/memory/OCR/vision) are data + pure routing logic
in `CapabilityChains.kt` with cloud-mic and cloud-OCR toggles
default OFF and silent TTS default. Provider Center has tabs
(AI reasoning/Voice/Memory/Vision/OCR/Local/Experimental), sticky
bigger back button, and colour-distinguished free/trial/paid/
unverified modes. Truthful counts: chat adapters 17, REST adapters
8, local working 4, registry-only 12, not-bundled 10 (51 total;
some entries counted once by integration status).

## Master sequence update (2026-12-19 follow-up)

Auto-routing follows the owner master sequence exactly: Gemini →
Groq → Requesty → OpenRouter → Cloudflare Workers AI → SambaNova →
Cohere → OpenTyphoon. Gemini/Groq exact free quotas are unverifiable
officially, so they auto-route only after a recorded owner Test pass.
Z.AI/LLM7/AnyAPI/Merkium/Api.Airforce/UnoRouter are research-only;
Cerebras/Alibaba/NVIDIA/Scaleway/Cohere + speech credits are
trial-only behind an explicit default-off toggle + Test pass.
Cloudflare adapter is now implemented (owner enters account ID +
key; chain skips with "needs account ID setup" otherwise), making
17 chat adapters. See AI_FALLBACK_SEQUENCE.md,
PROVIDER_ROUTING_POLICY.md, PROVIDER_HEALTH_AND_QUOTA.md,
PROVIDER_FALLBACK_TEST_REPORT.md.

## Chat adapters implemented (17)

One generic OpenAI-compatible transport
(`provider/OpenAiCompatibleAdapter.kt`), reused **only** where official
docs verify a compatible chat endpoint. Pinned HTTPS host, no redirects
with credentials, Bearer key header only, bounded timeouts/reads,
transient-only bounded retry.

| Provider | Verified endpoint |
|---|---|
| Gemini | `generativelanguage.googleapis.com/v1beta/openai/chat/completions` |
| Groq | `api.groq.com/openai/v1/chat/completions` |
| SambaNova | `api.sambanova.ai/v1/chat/completions` |
| OpenRouter | `openrouter.ai/api/v1/chat/completions` |
| Z.AI / GLM | `api.z.ai/api/paas/v4/chat/completions` (general API, not coding-plan) |
| Cohere | `api.cohere.ai/compatibility/v1/chat/completions` |
| OpenTyphoon | `api.opentyphoon.ai/v1/chat/completions` |
| Requesty | `router.requesty.ai/v1/chat/completions` |
| AnyAPI | `api.anyapi.ai/v1/chat/completions` (free model ID secondary-sourced) |
| Merkium | `chat.merkium.nl/api/v1/chat/completions` |
| LLM7 | `api.llm7.io/v1/chat/completions` (model selector `default`; cost UNKNOWN) |
| Api.Airforce | `api.airforce/v1/chat/completions` |
| UnoRouter | `api.unorouter.com/v1/chat/completions` |
| Cerebras | `api.cerebras.ai/v1/chat/completions` |
| NVIDIA NIM | `integrate.api.nvidia.com/v1/chat/completions` |
| Scaleway | `api.scaleway.ai/v1/chat/completions` |
| Cloudflare Workers AI | `api.cloudflare.com/client/v4/accounts/{account_id}/ai/v1/chat/completions` (account ID entered in Provider Center) |

Fallback: `ProviderService.chat/chatMessages` (signatures unchanged)
builds an ordered chain — owner-selected first, then other keyed
providers (free models first, then health/latency/usage) — and re-sends
the **same messages** on rate-limit/quota, timeout/5xx or auth failure,
emitting `switchEvents: StateFlow<String?>` ("Switching to Gemini…").
Auth failure marks the provider skipped until its key is re-saved
(UI clears health on save) or a manual Test succeeds. Max 5 attempts.
`connectionTest` tests only the selected provider, never falls back.

## REST adapters implemented (8, `provider/RestAdapters.kt`)

Verified simple REST only; not wired into chat. Voice/memory surfaces
call these with the owner's saved key.

| Entry | Endpoint | Auth |
|---|---|---|
| Groq Whisper | `api.groq.com/openai/v1/audio/transcriptions` (multipart, `whisper-large-v3-turbo`) | Bearer (Groq key) |
| Deepgram | `api.deepgram.com/v1/listen?model=nova-3` (raw audio) | `Authorization: Token` |
| ElevenLabs | `api.elevenlabs.io/v1/text-to-speech/{voice_id}` | `xi-api-key` |
| OCR.space | `api.ocr.space/parse/image` (base64Image form) | `apikey` header |
| Jina Embeddings | `api.jina.ai/v1/embeddings` | Bearer |
| Jina Rerank | `api.jina.ai/v1/rerank` | Bearer |
| Cohere Embed | `api.cohere.com/v2/embed` (`input_type` required) | Bearer (Cohere key) |
| Cohere Rerank | `api.cohere.com/v2/rerank` | Bearer (Cohere key) |

## Local working (4)

Android SpeechRecognizer, Android TextToSpeech (sibling wires the voice
surface; on-device recognizer preferred, generic recognizer may stream
to the vendor — disclosed), SQLite memory text search (LIKE today; FTS5
is the documented upgrade, not shipped), local document parsers
(PdfRenderer/text extraction).

## Registry-only (13) — catalogued, no adapter, and why

- Alibaba Model Studio: workspace ID in the URL; no field collects
  it yet. (Cloudflare account ID field + adapter now implemented.)
- Gemini Live: WebSocket live voice; sibling voice scope.
- Azure Speech STT/TTS, AWS Transcribe/Polly, Google Vision: cloud
  resource/region/SigV4/billing-account setup beyond a single key.
- Cartesia: needs a voice choice; endpoint/voice contract not verified
  enough in this pass.
- Deepgram Aura TTS, AssemblyAI, Gladia, Sarvam: async/poll or
  unverified request contract in this pass; trial-credit services.

## Not bundled (10)

Local embeddings, ML Kit, on-device OCR, sherpa-onnx, Vosk,
whisper.cpp, Piper, Silero VAD, openWakeWord, ONNX Runtime. See
LOCAL_AI_ENGINES.md for licences and bundling blockers (ML Kit
artifacts absent from the offline toolchain — NOT RUN).

## Coverage vs authorities

- Roadmap v6 §9.1/§9.2 + Prompt §8.1/§8.2: capability-based registry,
  all shortlisted names catalogued with docs/pricing/cost/integration.
- Roadmap §9.4 / Prompt §8.4 routing: capability, cost preference,
  privacy, latency/health, quota. Language/region routing: NOT DONE
  (no verified per-provider language matrix).
- Prompt §8.5 switching without loss: same provider-neutral messages
  re-sent; task state/memory live in the prompt. Capability
  revalidation per provider is limited to TEXT in the chat chain.
- Prompt §2.9-I Provider Center: search, category chips, connected
  first, plain-words cost, privacy in Details. Owner override removes
  the zero-spend indicator/switch from this screen.
- Gaps: streaming not implemented (`stream=false`); tool-calling/
  structured-output/vision request shapes not implemented (TEXT chain
  only); no live provider calls made; quota figures only where
  published; trial balance/expiry not tracked per account.
