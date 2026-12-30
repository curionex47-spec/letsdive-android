# LETSDIVE v1.6.0 — Final Report (2026-12-30)

Version 1.6.0, versionCode 20, minSdk 26, targetSdk 36. One release, all owner directives.

## PASS
- No app request limiter (part 1): daily cap UI/setting/code removed; provider RPM auto-learn, self-throttle, 429 switch, unlimited wait-and-resume kept.
- Mid-task model switch continuation: same messages + vision frame + redacted handoff to next model; plain bubble line.
- Black-gradient UI across app/pill/bubble/Provider Center/tasks/onboarding; dark default; teal/violet signature; light theme retained.
- UI visual audit (layout/code audit + contrast math; NO_EMULATOR, no screenshots): 23 UI/overlay/MainActivity files fixed — overflow, squeeze, overlap, contrast, alignment, dead controls, hardcoded light colors across Home, Providers incl. Deepgram/model-team, Tasks, Skills, Settings, Onboarding, AppShell, pill/bubble/cursor, dialogs. Final clean visual cycle done.
- Auto model team: key save auto-assigns best main + vision (+voice) from keyed providers, zero-spend eligible, usable-only, persisted routes, shown in Provider Center; per-role fallback order; main-can-see tolerance.
- Deepgram first-class: dedicated card, Test->Save existing flow, streaming STT (nova-3, live partials, whole-command endpointing), Aura TTS sentence streaming in Voice mode, barge-in stop, usage counters shown, failure fallback to on-device speech/TTS mid-session with plain line. Documented API verified via web search 2026-12-30.
- Quiet/Voice toggle, Quiet default, remembered; Settings + Provider Center.
- Fast: FastMatch Hinglish/Devanagari ladder + numbered disambiguation wired into FastPath label finding (unique only), latency budget types/tests, tree/snapshot reuse existing.
- Repo synced: README richer + badges 1.6.0/435 tests, CHANGELOG, RELEASE_NOTES_v1.6.0.md, docs, black-gradient assets. Release text names no reference apps (grep clean). Secret scan clean.

## Evidence
- Unit tests: OK (435 tests), JUnitCore on Gradle-compiled classes, 41 test classes.
- Lint: lintDebug PASS, 0 errors (39 warnings/hints pre-existing class).
- assembleDebug + assembleRelease BUILD SUCCESSFUL.
- Release APK: 1,982,968 bytes, SHA-256 a45db56620dc3d32da508d770fd252244121d02deef8754114c62b9fe812c4c5
- Cert SHA-256 c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8 (permanent keystore, updates in place).
- Audit cycles: test failures 5 -> fixed (Devanagari marks, numbered-choice noun, sentence splitter, main vision bonus) -> 1 -> fixed (decimal hold) -> 435/435 clean. Necessary rechecks only.

## NOT RUN / honest gaps
- Device (Realme) visual pass, Deepgram live STT/TTS with owner key, provider live calls, GitHub Actions: NOT RUN.
- Model team assignment is catalogue-based on key save; custom fetched-model pair assignment + live test-call gate beyond existing Test-before-Save not fully wired.
- Steering/ask-about-screen rely on existing amendment/queue/composer; multi-key rotation/saved tasks/self-check not added (destabilisation risk).
- Parent: push, PR/merge, publish single v1.6.0 release, delete v1.5.0+v1.5.1 releases entirely.
