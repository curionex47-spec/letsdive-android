# Local Intelligence Architecture (Phase 11)

Optional on-phone intelligence. **Local is never mandatory and never
the default.** A fresh install is Cloud-powered, the master switch is
off, every optional engine is disabled, nothing downloads by itself,
there is no wake word and no background microphone. Cloud use does
not depend on local engines; installed local engines do not depend
on the cloud. Android platform voice (SpeechRecognizer/TTS) and
document reading stay as they are.

## Layers

- `core/local/LocalIntelligence.kt` — pure logic: processing modes,
  per-capability routing policies, `LocalRouter` (the single
  local-vs-cloud decision), engine registry (built from the provider
  catalogue's local entries in `core/provider/ProviderCatalogue.kt`),
  honest engine states, performance prefs, DataStore codec.
- `core/local/ModelManager.kt` — pure model-package logic: download
  gate, confirm-sheet data, quarantine download state machine,
  package verification (type/SHA-256/provenance/licence/compat/
  structure), install-record codec.
- `core/learning/LearningCore.kt` — lesson distillation after tasks.
- `ui/local/LocalIntelligenceScreen.kt` — Settings → On-phone AI
  (sticky back chip, simple words).
- Persistence: additive DataStore keys `local_intelligence_v1` and
  `local_engine_records_v1` in `SettingsRepository`. Absent/corrupt/
  unknown values decode to cloud-powered + disabled, so an update can
  never silently enable anything. Independent reset clears only
  these two keys.
- Dispatch gate: `ProviderService.chatMessages` re-checks the router
  on every cloud call (agent, chat, project worker). `AgentRunner`
  checks before starting so Local-only blocks with a plain bubble +
  saved checkpoint (PAUSED = manual resume only), and Ask-each-time
  asks on the review card (Approve = cloud this once).

## Honest state in this build

No optional engine is bundled. Platform features (Android
SpeechRecognizer, Android TTS, local document parsers, SQLite memory
search) work today. sherpa-onnx, whisper.cpp, Vosk, Piper, Silero
VAD, openWakeWord, ML Kit, ONNX Runtime and local embeddings are
catalogued as Download required / not included, with downloads
disabled until official source + size + SHA-256 + licence are
verified per model (see LOCAL_MODEL_CATALOGUE.md). There is **no
offline AI thinking** in this version and the UI says so.
