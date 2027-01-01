# LETSDIVE v2.0.0 — Final UI + routes + mic + permissions report

No GitHub writes. vc22 / 2.0.0.

## Final UI (combined glass design)
- Obsidian glass base: bg #07090D, raised #0D1017, mint
  #3EE6C4, text #F2F5F9/#9AA6B5 (contrast 18.2:1 / 8.1:1 / mint
  12.6:1, AA+), radius 12/16/20/28/pill.
- Springs exact: press 700/.82, nav 380/.92, sheet 320/.86,
  pill/bubble 420/.78; entrance stagger 28ms.
- Teal-glass graft: canvas #07110F, teal #59E6CF, glass #13211E at 72%,
  overlay blur 22dp, Hinglish plain labels ("What should I do?",
  "Bolo kaam — bas.", YouTube example), arc stagger 25ms.
  Rejected purple, blur-every-card, jargon.
- Token/motion graft: teal #00D9B5 in gradient, token/motion audit,
  platform blur-behind + static fallback (Haze Apache-2.0 and
  Lucide ISC evaluated, not bundled — NOTICE records why;
  Material icons Apache-2.0 used).
- Applied via design system (Theme/Glass/Motion) so every screen,
  pill, bubble, call popup inherits; 48dp targets, 360dp-safe
  existing layouts retained.

## 4 synced ways of seeing/working
Accessibility tree + live vision + background virtual screen +
Shizuku helper, one task state (PerceptionSync). Helper now
creates virtual display (720x1600@320, OWN_CONTENT_ONLY+
PRESENTATION+PUBLIC, ImageReader frames), display-targeted
tap/swipe, launch-on-display, virtual screenshot. Background
screen setting default ON, auto-create attempt on Autopilot when
helper ready, main-screen fallback plain words. Device probe
NOT RUN; detached task never silently moves to real screen.

## Mic bug fix
Tap once, stays listening, whole command. Root cause of repeated
beep: recognizer destroy/create/start per utterance. Fix: single
recognizer session, beep suppression around start (restore on
ready/650ms), idle backoff 600ms→8s, silence windows 2.5s/2s,
min listen 3s, Deepgram streaming preferred.

## Permissions (least-privilege)
Guided onboarding checklist, live grant detection, deep links,
skip-any/degrade: overlay, accessibility, notifications, mic,
screen capture per-session, default assistant role (optional,
API29-guarded), battery unrestricted (optional). Added
FOREGROUND_SERVICE_MICROPHONE. No contacts/SMS/location/storage.
Note: DeepX zip itself was not unpacked in this pass
(execution-risk check); prior deep-pass analysis used.

## Deep source pass (coverage)
DeepX 258 files/85,053 lines; Freefall 358/144,051; Mika tree
6,144 files (5,326 text extracted, prompts counted only);
OpenPhoneUse 573/83,549; OpenDroid 540/109,075. Files:
DEEP_PASS_DEEPX_FREEFALL.md, DEEP_PASS_MIKA.md, DEEP_PASS_OPEN.md
in goal hidden_files; notebook updated.

## Evidence
- Tests: 525/525 PASS (JUnitCore, 50 classes)
- Lint: 0 errors (lintRelease BUILD SUCCESSFUL)
- assembleRelease PASS; APK 2,048,908 B
  SHA-256 1300844b788f4537770cd0c51fde5ef639bb107c09dd3d8b776ffabd4cf60532
- Cert SHA-256 c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8
- Secret scan clean; docs/README/release notes synced
- NOT RUN: Realme visual/60fps, virtual display probe, mic beep
  on device, assistant role, Deepgram live, YouTube retest.
