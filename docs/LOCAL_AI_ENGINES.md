# Local AI Engines

Phase 11 update: optional local intelligence is implemented as
settings + routing + model-manager logic with honest states; no
optional engine is bundled yet. See
`LOCAL_INTELLIGENCE_ARCHITECTURE.md`, `LOCAL_ENGINE_REGISTRY.md`,
`LOCAL_MODEL_CATALOGUE.md`, `LOCAL_PROCESSING_MODES.md` and
`LOCAL_PRIVACY_AND_PERMISSIONS.md`. The evaluation notes below
remain the licence/blocker record.

Last checked: **2026-12-19**. Licence summaries are from upstream
projects (secondary summaries checked Nov–Dec 2026); verify the exact
model/voice licence before bundling anything.

## Working on-device today

| Entry | Status | Notes |
|---|---|---|
| Android SpeechRecognizer | Working (sibling wires voice) | Prefer `createOnDeviceSpeechRecognizer` when `isOnDeviceRecognitionAvailable`; the generic recognizer may stream audio to the vendor's servers — disclose in voice settings. |
| Android TextToSpeech | Working (sibling wires voice) | Phone's installed engine/voices; quality varies by device. |
| SQLite memory search | Working | LIKE matching today. FTS5 is the documented upgrade path, not yet shipped — do not claim FTS ranking. |
| Local document parsers | Working | PdfRenderer + text extraction; scanned images still need OCR. |

## Evaluated, not bundled

| Engine | Licence | Use | Blocker / caution |
|---|---|---|---|
| ML Kit text recognition | Free SDK, Google terms | OCR | Artifacts absent from the offline toolchain; NOT RUN. Input/output not sent to Google servers per terms; metrics may be. |
| On-device OCR (generic) | Depends on engine | OCR | No engine bundled; ML Kit or Tesseract-class choice pending. |
| Local embeddings | Depends on model | Memory search | No model bundled; size/quality on Realme 15T unverified. |
| sherpa-onnx | Apache-2.0 toolkit | STT/TTS/VAD | Per-model licences vary; espeak-ng component is GPL — pick models carefully. |
| Vosk | Apache-2.0 toolkit | STT | Some models AGPL/LGPL. |
| whisper.cpp | MIT (code + Whisper models) | STT | Model size vs phone performance to verify on device. |
| Piper | GPL-3.0 (current) | TTS | Voices carry per-voice licences, many not commercial-cleared. |
| Silero VAD | MIT | Voice activity | Small; good first bundle candidate with voice. |
| openWakeWord | Code Apache-2.0; pretrained wake words non-commercial | Wake word | No always-listening hotword by default (Prompt §9.3); custom wake word training needed for clean licence. |
| ONNX Runtime | MIT | Runtime | Would host local models; adds APK size. |

## Evaluation dimensions (per engine, before any bundle)

Licence (code + model/voice separately), Android ABI support
(arm64-v8a required for Realme 15T), download size, checksum
verification for optional downloads, RAM/latency on device.
Optional downloads only — none forced, none bundled in this build.

## Rules

- Nothing above is claimed working until it is bundled and tested on
  the Realme 15T (PASS/FAIL/NOT RUN stated honestly).
- Per-model/voice licence check is a gate, not paperwork after the
  fact (Roadmap §10.4): record source, licence and attribution before
  reuse.
- Local routes are preferred for sensitive content; cloud fallback
  only to providers the owner keyed (see PROVIDER_PRIVACY_MATRIX.md).
