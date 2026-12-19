# Local Model Licences

Licence summaries below are from upstream projects as recorded in
`LOCAL_AI_ENGINES.md` (checked 2026-12-19). **Code licence and
model/voice licence are separate gates**; both must be verified for
the exact package before any download is enabled.

| Engine | Licence caution |
|---|---|
| sherpa-onnx | Apache-2.0 toolkit; per-model licences vary; espeak-ng component is GPL |
| whisper.cpp | MIT code and MIT Whisper models |
| Vosk | Apache-2.0 toolkit; some models AGPL/LGPL |
| Piper | GPL-3.0; voices carry per-voice licences, many not commercial-cleared |
| Silero VAD | MIT |
| openWakeWord | Code Apache-2.0; pretrained wake words non-commercial — custom wake word needed |
| ML Kit | Free SDK under Google terms; input/output not sent to Google servers, metrics may be |
| ONNX Runtime | MIT |
| Local embeddings | Depends on the model chosen |
| Android SpeechRecognizer / TTS / document parsers | Android platform features |

No engine or model is bundled in this build, so no attribution is
owed yet. Before bundling or enabling a download: record source,
licence and attribution here and in the catalogue entry.
