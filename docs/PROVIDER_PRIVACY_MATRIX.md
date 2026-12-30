# Provider Privacy Matrix

Last checked: **2026-12-19**. Classes: `NO_TRAINING` (provider states
prompts are not used to improve/train), `MAY_TRAIN` (free/unpaid tier
may use content to improve products, human review possible),
`UNKNOWN` (varies by underlying provider, or not verified from an
official source in this pass). Routing rule: SENSITIVE content only to
`NO_TRAINING`; PERSONAL content may go to a provider the owner keyed,
with the terms disclosed in Provider Center Details.

| Group | Entries | Class | Notes |
|---|---|---|---|
| On-device | Android SpeechRecognizer*, Android TTS, SQLite FTS, local document parsers, local embeddings, ML Kit, on-device OCR, sherpa-onnx, Vosk, whisper.cpp, Piper, Silero VAD, openWakeWord, ONNX Runtime | UNKNOWN (local) | No cloud route once bundled. *Generic Android recognizer may stream audio to the device vendor's servers; on-device recognizer preferred and disclosed. ML Kit terms: input/output not sent to Google servers, usage metrics may be. |
| May train (free tier) | Gemini, Gemini Live, OpenTyphoon | MAY_TRAIN | Google free tier: content may improve products, human review possible — do not send sensitive data. OpenTyphoon is a research showcase; usage data may improve models. |
| Vendor states no training | Merkium | NO_TRAINING | Vendor words checked 2026-12-19; not independently audited. |
| Router/gateway (varies) | OpenRouter, Requesty, AnyAPI, UnoRouter, Api.Airforce, LLM7 | UNKNOWN | Prompts forwarded to underlying model providers; handling varies per route. Non-sensitive only. |
| Direct cloud, unverified terms | Groq, SambaNova, Z.AI/GLM, Cohere (+Embed/Rerank), Cerebras, NVIDIA NIM, Scaleway, Cloudflare Workers AI, Alibaba Model Studio, Groq Whisper, Azure Speech, Cartesia, ElevenLabs, Deepgram (+Aura), AssemblyAI, Gladia, Sarvam, AWS Transcribe/Polly, Jina Embeddings/Rerank, Google Vision, OCR.space | UNKNOWN | Data-retention/training terms were not verified from official sources in this pass for these entries; the catalogue says so per entry rather than guessing. Verify before sending personal content. |

## Handling rules in code

- Keys live only in `SecureKeyStore` (encrypted, no-backup), are sent
  only to the provider's pinned official HTTPS host, never in URLs,
  logs, journal, or error text (`Redactor` scrubs key shapes).
- Redirects are never followed with an auth header attached.
- Prompt/response text is not stored in the quota ledger (counts,
  outcome, latency only).
- Fallback re-sends the same messages to the next **keyed** provider;
  adding a key is therefore also consent for fallback to reach it.
  Owners who want a provider excluded should delete its key.
- Voice: silent mode is the default (sibling surface); cloud
  transcription routes above must be disclosed when voice is enabled,
  per Prompt §9.2. Passwords/OTPs must never be read aloud or sent.
