# Voice Fallback Sequence

STT: Android SpeechRecognizer → whisper.cpp → sherpa-onnx → Vosk →
Groq Whisper → AssemblyAI → Azure Speech → Deepgram → Gladia →
Sarvam → AWS Transcribe. Cloud microphone only when the owner
enables it (toggle in Provider Center, default OFF); local engines
whisper.cpp/sherpa-onnx/Vosk are not bundled yet.

TTS: Android TTS → Piper → Azure → Cartesia → ElevenLabs → AWS
Polly → Deepgram Aura → Sarvam. Silent mode is the default; the TTS
chain is inert until voice output is enabled. Piper not bundled;
Cartesia/Azure/Polly/Aura/Sarvam registry-only; ElevenLabs REST
adapter built (needs voice ID).

Realtime: Gemini Live evaluated, registry-only. STT+TTS is never
labelled duplex/realtime. Code: `CapabilityChains.kt`.
