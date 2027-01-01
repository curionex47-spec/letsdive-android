# LETSDIVE v2.0.0 — Glass, Command Mode, Task-Complete Call

Date: 2027-01-01 IST. Staging only; **no GitHub writes, no keys used**.
Version 2.0.0, versionCode 22. Normal attractive naming; no
reference-app names in release-facing text (scan clean).

## Notebook / prompt / UI comparison

- Massive notebook: `~/workspace/goals/letsdive-android-app-build/hidden_files/REMAKE_MASSIVE_NOTEBOOK.md`
  (717 lines at read; owner feature-add appended at end).
- Frontier UI prompt: `~/workspace/goals/letsdive-android-app-build/hidden_files/FRONTIER_UI_PROMPT.md`
  (ready verbatim for parent frontier comparison).
- Our UI was built in parallel (frosted glass + spring motion,
  `docs/UI_V2_GLASS_MOTION.md`). **UI comparison PENDING frontier
  outputs** — no frontier UI received/compared in this cycle.

## Extraction summary (what was taken, clean-room)

Licences govern (owner verbal permission unverifiable): no-licence
source = concepts only; MIT/Apache sources = mechanisms
reimplemented with attribution in `NOTICE`; bundled GPL/LGPL
components rejected. No copied code/assets/branding/prompts.

- P0 adopted: execution lease/takeover epoch + stale-tap refusal,
  confidence resolver (Found/Ambiguous/NotFound, EN/Hindi/Hinglish
  aliases), occlusion-aware tap point, live re-identification,
  settle/speculative-settle policies, re-grounded batch actions,
  steering states with withdraw, ask-about-screen, capsule arc,
  glassy smooth-motion UI with static fallback.
- P1 adopted as tested core models (store/UI wiring partial, see
  gaps): saved tasks with blanks, trial-skill lifecycle, multi-key
  rotation, token accounting, compatibility self-check, typed
  memory/app-tips concepts, session pinning/resume.
- P2/spike: virtual-screen feasibility model + route policy only;
  visible fallback always; device proof required. Set-of-Mark/OCR
  escalation not shipped.
- Rejected: copied companions/branding/prompts, arbitrary
  shell/MCP, wake word, account borrowing, executable
  plugins/sandbox, daily caps/limiters, auto-approval, social scope.

## This finalisation cycle

- **Capsule arc duplication reconciled**: overlay arc chips were
  hardcoded separately from the tested core model. Now the overlay
  iterates `CapsuleConfig.DEFAULT_SHORTCUTS` (single source of
  truth for set/order) and only maps each shortcut to its real
  action/fan position; Saved-tasks chip joins when its store
  exists (no fake shortcut).
- **Owner add 1 — task-complete call**: on real endings only
  (DONE/FAILED/STALLED/LOOP_DETECTED/STEP_LIMIT; owner stop/pause
  never rings) a full-screen-intent notification rings like an
  incoming call where Android allows (`USE_FULL_SCREEN_INTENT`,
  live `canUseFullScreenIntent()` check, Settings link to grant),
  otherwise heads-up/silent banner. Answer opens a full-screen
  call screen (show-when-locked/turn-screen-on) with did/didn't
  lines from the real summary/steps/journal, spoken greeting and
  human conversation grounded only in that record (local answers
  first, model for open questions, honest no-key line), Deepgram
  STT/TTS preferred with on-device fallback and barge-in (speaking
  stops speech), typing always works. Decline and Snooze 5 min
  (inexact alarm re-ring) are real notification + screen actions.
  Settings: call popup on/off; Quiet mode = silent banner option
  (default on; off = ring silently until Answer, answering is
  consent to talk). No fake info: empty step record says so.
- **Owner add 2 — intelligent low-latency command mode**: local-first
  routing (`CommandMode`): stop/pause/resume/progress instant,
  clear open/search/play fast-path with no model wait, corrections
  amend, smalltalk instant, only open-ended work waits for a model.
  Routing time measured and shown (pill caption, Home chip, agent
  status); pill label + Home chip show command-mode state.
  Snapshot reuse only inside a 400 ms freshness window with no
  screen change/action since capture and no truncation; execution
  always re-reads fresh before acting.
- Docs synced: README (v2.0.0 badge, 518-test badge, features),
  CHANGELOG, `RELEASE_NOTES_v2.0.0.md`,
  `docs/IMPLEMENTATION_STATUS.md`, `docs/ANDROID_PERMISSIONS.md`
  (full-screen intent), NOTICE attribution checked (Shizuku-API
  MIT + clean-room mechanism attributions).

## Verification (one clean cycle)

- Compile: debug unit-test Kotlin + release Kotlin PASS.
- Unit tests: **518/518 PASS** (48 classes, JUnitCore direct —
  Gradle test executor cannot connect back in this sandbox; same
  compiled classes, full count). Includes 10 new tests: call
  state machine, Quiet/banner/full-screen policy, snooze,
  summary honesty/local answers, command-mode routing + measured
  timing, snapshot-reuse rules.
- Lint (release): **0 errors** (52 warnings, 6 hints).
- Release APK: `app/build/outputs/apk/release/app-release.apk`,
  2,048,876 bytes, versionCode 22 / 2.0.0, R8 minified.
  - SHA-256 `9430a41d2c109a3ff88294e742db1bec3fa43a8e40b80c6e5e171dd1f09301d9`
  - MD5 `41c2e9c015958a37e61d4a4e93041fe3`
  - Signing cert SHA-256
    `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`
    (permanent keystore in `~/workspace/letsdive-signing`,
    updates in place; password never printed).
- Secret scan: clean. Reference-name scan (release-facing + main
  sources): clean.

## PASS / NOT RUN

- PASS: compile, 518 unit tests, lint 0 errors, signed release
  APK with expected cert/version, secret/name scans, docs sync,
  capsule single-source-of-truth, call + command-mode logic tests.
- NOT RUN (device gate, owner's Realme): glass UI visual/60fps
  feel, capsule arc geometry, task-complete call actually ringing
  full-screen (Android 14+ full-screen grant, lock-screen, ringtone
  insistence, snooze re-ring), Answer conversation with live
  Deepgram STT/TTS + barge-in, Quiet banner behaviour, command-mode
  latency feel, YouTube Search retest, No-Cursor/Cursor + helper
  pairing. Emulator/simulated results do not substitute.
- GAPS (honest): saved-tasks store/UI, trial-skill wiring,
  multi-key rotation wiring, virtual-screen spike, ask-screen
  region annotate/redact — core models tested, full wiring not
  claimed. UI comparison vs frontier outputs pending.
