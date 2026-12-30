# Local Engine Registry

Source of truth in code: `LocalEngineRegistry` in
`core/local/LocalIntelligence.kt`, built from the local entries of
the 51-entry provider catalogue (`ProviderRegistry`), so names,
licence cautions and bundled/not-bundled truth stay in one place.
See also `LOCAL_AI_ENGINES.md` (evaluation notes, 2026-12-19).

| Capability | Engines (preferred order) | State in this build |
|---|---|---|
| Speech to text | Android SpeechRecognizer, sherpa-onnx, whisper.cpp, Vosk | Platform works; others download required |
| Text to speech | Piper, Android TextToSpeech, sherpa-onnx | Platform works; Piper/sherpa download required |
| Voice activity | Silero VAD, sherpa-onnx | Download required |
| Wake word | openWakeWord, sherpa-onnx (KWS) | Download required; off by default |
| OCR / documents | ML Kit, local document parsers, on-device OCR | Parsers work; ML Kit/OCR download required |
| On-phone AI thinking | ONNX Runtime, local embeddings | Download required; no model included |

Engine states shown in the UI: Installed / Ready / Running /
Disabled / Download required / Incompatible / Unsupported / Failed.
**Ready only after integrity verification + successful load + an
actual functional test**, recorded per engine. Platform features can
be tested in Settings → On-phone AI (real availability/functional
checks; the note says exactly what was checked). Size, languages and
performance stay "not confirmed / not measured" until a verified
package exists — never invented.
