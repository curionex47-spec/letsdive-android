# Local Privacy and Permissions

- **Microphone only for voice input** the owner starts. No
  background microphone. Wake word is a separate switch, off by
  default, and no wake engine is included in this build — nothing
  listens in the background.
- **Local-only blocks cloud dispatch** in the agent path, chat and
  the project worker (`ProviderService` gate) with a plain bubble
  and a saved checkpoint. The one exception is the owner pressing
  **Test** in AI providers, an explicit connection check they
  initiate themselves; it is not a task dispatch.
- **Private content** (sensitive) is never sent to the cloud as a
  silent fallback; the router asks or stops.
- **No automatic downloads.** Downloads need owner confirmation and
  a verified official source/checksum/licence; in this build all
  model downloads are disabled with the reason shown.
- **Preferences persist** across restarts; **app updates never
  enable** local intelligence (unknown/absent data decodes to
  cloud-powered + disabled). **Independent reset** in Settings →
  On-phone AI restores defaults without touching tasks, memory or
  keys.
- Platform voice disclosure: Android SpeechRecognizer is on-device
  when the phone supports it; otherwise the phone vendor's speech
  service may use its servers. The engine test in On-phone AI
  reports which is true on this phone.
- Learning from work stores redacted lessons only; secrets are
  scrubbed and secret-shaped lines dropped (see
  `core/learning/LearningCore.kt`).
