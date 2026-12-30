# Provider Registry

Last checked: **2026-12-19** (every entry). Code: `core/provider/ProviderCatalogue.kt`
(typed `ProviderProfile` list, `ProviderRegistry.ALL`).

## Counting note (51)

The parent brief lists 44 names; Roadmap v6 §9.2 repeats several across
categories (Cloudflare, Cohere, ML Kit, Android SpeechRecognizer, trial leads).
Counting **distinct services** — Cohere Embed vs Rerank, Jina Embeddings vs
Rerank, Azure Speech STT vs TTS, Deepgram STT vs Aura TTS, local embeddings vs
SQLite FTS, Android SpeechRecognizer vs Android TextToSpeech, local document
parsers — gives exactly **51 unique entries**.

## Rules applied

- Endpoints and model IDs are recorded **only where verified** against official
  docs/pricing (or, where noted in the catalogue, a dated secondary citation of
  the official page). Unverified quota = no number claimed; unverified cost =
  `UNKNOWN`. Nothing was invented.
- Free status counts: VERIFIED_FREE 20 (incl. on-device), FREE_LIMITED 16,
  TRIAL 14, UNKNOWN 1 (LLM7), PAID 0 as a default route.
- Integration counts: CHAT_ADAPTER 16, REST_ADAPTER 8, LOCAL_WORKING 4,
  REGISTRY_ONLY 13, NOT_BUNDLED 10.
- Owner overrides vs Roadmap §9.3 / Prompt §8.3 (latest directives win):
  saving a key is consent; any keyed provider with an adapter is usable
  (Gemini included); free models preferred; never call without a key; local
  daily limit pauses/falls back; the mechanism is invisible in Provider
  Center (no chips/badges/toggles). See ZERO_SPEND_FIREWALL.md.

## Catalogue

| Name | ID | Category | Free status | Integration | Default model | Docs (source) |
|---|---|---|---|---|---|---|
| Gemini | `gemini` | GENERAL_AI | FREE_LIMITED | CHAT_ADAPTER | `gemini-3.5-flash-lite` | https://ai.google.dev/gemini-api/docs/openai |
| Groq | `groq` | GENERAL_AI | FREE_LIMITED | CHAT_ADAPTER | `openai/gpt-oss-20b` | https://console.groq.com/docs/rate-limits |
| SambaNova | `sambanova` | GENERAL_AI | FREE_LIMITED | CHAT_ADAPTER | `gpt-oss-120b` | https://docs.sambanova.ai/docs/en/models/rate-limits |
| OpenRouter | `openrouter` | GENERAL_AI | VERIFIED_FREE | CHAT_ADAPTER | `openrouter/free` | https://openrouter.ai/docs/guides/routing/routers/free-router |
| Cloudflare Workers AI | `cloudflare-workers-ai` | GENERAL_AI | FREE_LIMITED | REGISTRY_ONLY | `@cf/meta/llama-3.3-70b-instruct-fp8-fast` | https://developers.cloudflare.com/workers-ai/ |
| Z.AI / GLM | `zai-glm` | GENERAL_AI | VERIFIED_FREE | CHAT_ADAPTER | `glm-4.7-flash` | https://docs.z.ai/ |
| Cohere | `cohere` | GENERAL_AI | TRIAL | CHAT_ADAPTER | `command-a-03-2025` | https://docs.cohere.com/docs/compatibility-api |
| OpenTyphoon | `opentyphoon` | GENERAL_AI | FREE_LIMITED | CHAT_ADAPTER | `typhoon-v2.5-30b-a3b-instruct` | https://docs.opentyphoon.ai/en/api-reference/ |
| Requesty | `requesty` | GENERAL_AI | VERIFIED_FREE | CHAT_ADAPTER | `google/gemma-4-31b-it` | https://docs.requesty.ai/quickstart |
| AnyAPI | `anyapi` | GENERAL_AI | FREE_LIMITED | CHAT_ADAPTER | `qwen/qwen3.8-27b:free` | https://docs.anyapi.ai/get-started/quick-start |
| Merkium | `merkium` | GENERAL_AI | VERIFIED_FREE | CHAT_ADAPTER | `ganymede-1.1` | https://merkium.nl/docs |
| LLM7 | `llm7` | GENERAL_AI | UNKNOWN | CHAT_ADAPTER | `default` | https://docs.llm7.io/guides/models |
| Api.Airforce | `api-airforce` | GENERAL_AI | VERIFIED_FREE | CHAT_ADAPTER | `gpt-oss-20b` | https://api.airforce/docs/quickstart/ |
| UnoRouter | `unorouter` | GENERAL_AI | VERIFIED_FREE | CHAT_ADAPTER | `gpt-oss-120b:free` | https://unorouter.com/en/docs/platform/quickstart |
| Cerebras | `cerebras` | GENERAL_AI | TRIAL | CHAT_ADAPTER | `gpt-oss-120b` | https://inference-docs.cerebras.ai/resources/openai |
| Alibaba Model Studio | `alibaba-model-studio` | GENERAL_AI | TRIAL | REGISTRY_ONLY | `qwen3.8-flash` | https://www.alibabacloud.com/help/en/model-studio/compatibility-of-openai-with-dashscope |
| NVIDIA NIM | `nvidia-nim` | GENERAL_AI | FREE_LIMITED | CHAT_ADAPTER | `openai/gpt-oss-120b` | https://docs.api.nvidia.com/nim/reference/llm-apis |
| Scaleway | `scaleway` | GENERAL_AI | TRIAL | CHAT_ADAPTER | `llama-3.1-8b-instruct` | https://www.scaleway.com/en/docs/generative-apis/quickstart |
| Gemini Live | `gemini-live` | SPEECH | FREE_LIMITED | REGISTRY_ONLY | `gemini-live-1` | https://ai.google.dev/gemini-api/docs/live |
| Groq Whisper | `groq-whisper` | SPEECH | FREE_LIMITED | REST_ADAPTER | `whisper-large-v3-turbo` | https://console.groq.com/docs/speech-to-text |
| Azure Speech (speech to text) | `azure-speech-stt` | SPEECH | FREE_LIMITED | REGISTRY_ONLY | `azure-speech-stt` | https://learn.microsoft.com/azure/ai-services/speech-service/ |
| Azure Speech (text to speech) | `azure-speech-tts` | SPEECH | FREE_LIMITED | REGISTRY_ONLY | `azure-neural-tts` | https://learn.microsoft.com/azure/ai-services/speech-service/ |
| Cartesia | `cartesia` | SPEECH | FREE_LIMITED | REGISTRY_ONLY | `sonic-3.6` | https://docs.cartesia.ai/ |
| ElevenLabs | `elevenlabs` | SPEECH | FREE_LIMITED | REST_ADAPTER | `eleven_multilingual_v2` | https://elevenlabs.io/docs |
| Deepgram | `deepgram` | SPEECH | TRIAL | REST_ADAPTER | `nova-3` | https://developers.deepgram.com/docs/pre-recorded-audio |
| Deepgram Aura TTS | `deepgram-aura-tts` | SPEECH | TRIAL | REGISTRY_ONLY | `aura-2` | https://developers.deepgram.com/docs/text-to-speech |
| AssemblyAI | `assemblyai` | SPEECH | TRIAL | REGISTRY_ONLY | `universal-2` | https://www.assemblyai.com/docs |
| Gladia | `gladia` | SPEECH | TRIAL | REGISTRY_ONLY | `solaria-1` | https://docs.gladia.io/ |
| Sarvam | `sarvam` | SPEECH | TRIAL | REGISTRY_ONLY | `bulbul` | https://docs.sarvam.ai/ |
| AWS Transcribe | `aws-transcribe` | SPEECH | TRIAL | REGISTRY_ONLY | `aws-transcribe` | https://docs.aws.amazon.com/transcribe/ |
| AWS Polly | `aws-polly` | SPEECH | FREE_LIMITED | REGISTRY_ONLY | `aws-polly-neural` | https://docs.aws.amazon.com/polly/ |
| Android SpeechRecognizer | `android-speech-recognizer` | LOCAL_OFFLINE | VERIFIED_FREE | LOCAL_WORKING | `android-speech-recognizer` | https://developer.android.com/reference/android/speech/SpeechRecognizer |
| Android TextToSpeech | `android-tts` | LOCAL_OFFLINE | VERIFIED_FREE | LOCAL_WORKING | `android-tts` | https://developer.android.com/reference/android/speech/tts/TextToSpeech |
| Jina Embeddings | `jina-embeddings` | EMBEDDINGS_SEARCH | TRIAL | REST_ADAPTER | `jina-embeddings-v5-text-small` | https://jina.ai/embeddings/ |
| Jina Rerank | `jina-rerank` | EMBEDDINGS_SEARCH | TRIAL | REST_ADAPTER | `jina-reranker-v3.5` | https://jina.ai/reranker/ |
| Cohere Embed | `cohere-embed` | EMBEDDINGS_SEARCH | TRIAL | REST_ADAPTER | `embed-v4.0` | https://docs.cohere.com/docs/embeddings |
| Cohere Rerank | `cohere-rerank` | EMBEDDINGS_SEARCH | TRIAL | REST_ADAPTER | `rerank-v3.5` | https://docs.cohere.com/docs/rerank |
| Local embeddings | `local-embeddings` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `local-embeddings` | https://developer.android.com/edge/litert |
| SQLite FTS (memory search) | `sqlite-fts` | LOCAL_OFFLINE | VERIFIED_FREE | LOCAL_WORKING | `sqlite-like-search` | https://www.sqlite.org/fts5.html |
| Google Vision | `google-vision` | OCR_DOCUMENTS | FREE_LIMITED | REGISTRY_ONLY | `google-vision-ocr` | https://cloud.google.com/vision/docs |
| OCR.space | `ocr-space` | OCR_DOCUMENTS | FREE_LIMITED | REST_ADAPTER | `ocr-space-engine-2` | https://ocr.space/ocrapi |
| ML Kit | `ml-kit` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `ml-kit-text-recognition` | https://developers.google.com/ml-kit/guides |
| On-device OCR | `on-device-ocr` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `on-device-ocr` | https://developers.google.com/ml-kit/vision/text-recognition |
| Local document parsers | `local-document-parsers` | LOCAL_OFFLINE | VERIFIED_FREE | LOCAL_WORKING | `local-document-parsers` | https://developer.android.com/reference/android/graphics/pdf/PdfRenderer |
| sherpa-onnx | `sherpa-onnx` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `—` | https://github.com/k2-fsa/sherpa-onnx |
| Vosk | `vosk` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `—` | https://alphacephei.com/vosk/ |
| whisper.cpp | `whisper-cpp` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `—` | https://github.com/ggml-org/whisper.cpp |
| Piper | `piper` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `—` | https://github.com/rhasspy/piper |
| Silero VAD | `silero-vad` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `—` | https://github.com/snakers4/silero-vad |
| openWakeWord | `openwakeword` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `—` | https://github.com/dscripka/openWakeWord |
| ONNX Runtime | `onnx-runtime` | LOCAL_OFFLINE | VERIFIED_FREE | NOT_BUNDLED | `—` | https://onnxruntime.ai/ |

## Known conflicts / cautions (2026-12-19)

- **Groq** free-plan limits conflict between official-page reads (older
  30 RPM/1,000 RPD chat vs a 2026-12-15 read of 10/100; Whisper similar).
  No quota number is claimed; the console Limits page is authoritative.
- **Gemini** free input/output verified; exact free RPM/RPD is per-project
  in AI Studio, not a public table. Forum figures were not hardcoded.
- **Deepgram** $200 credit: pricing page says no expiration, docs elsewhere
  say promo credits expire after a year. Noted, unresolved.
- **LLM7** free allowance reports conflict (free token vs pay-as-you-go);
  cost is UNKNOWN. The `default` model selector is officially documented.
- **AnyAPI** endpoint + free tier from official docs; the free model ID is
  secondary-sourced (probed 2026-12-17) and may rotate.
- **Gateway model lists rotate** (OpenRouter free router, NVIDIA NIM,
  SambaNova Preview models, Merkium, UnoRouter, Api.Airforce, Requesty).
  A stale model ID fails as BAD_REQUEST and does not switch providers;
  the in-app Test surfaces it.
- **Cloudflare Workers AI** and **Alibaba Model Studio** document
  OpenAI-compatible endpoints but require an account/workspace ID in the
  URL, which the key store/UI does not collect yet — registry-only.
- India eligibility is confirmed only at signup for cloud providers; no
  official India restriction was found in sources checked, which is not a
  guarantee of eligibility.
