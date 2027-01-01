# LETSDIVE v1.7.0 — Click fix + Quiet Obsidian UI + control modes + optional helper

Date: 2027-01-01 IST. Staging only; **no GitHub writes, no keys used**.
Version 1.7.0, versionCode 21.

## Click root causes (prior phase, fixed and carried into this build)

The YouTube failure (app opened, top-right Search never clicked, same
tap repeated, then "can't") traced to: (1) ambiguous "Search" selector
— labelled icon + clickable parent both matched, so resolution refused
instead of tapping; (2) icon-only nodes excluded from candidates;
(3) the control buried deep in the tree listing; (4) semantic
ACTION_CLICK returning true without effect, counted as success and
repeated identically; (5) active-window-only observation missing
controls in other windows; (6) bounds refusal for partly off-screen
top-bar controls instead of clamping to the visible centre;
(7) overlay scrim/pill covering the tap point; (8) vision grounding
too narrow/late. Fixes shipped in the click phase (450 tests) and
kept: tap ladder (own click → centre gesture → offset gesture →
helper → vision), never repeat strategy+coordinates, success verified
on the re-observed screen.

## 1. UI redesign — "Quiet Obsidian Dive"

Tokens from the UI/UX research applied as the single system:
bg/base #050607, gradient-top #0B0E10 (top 40% only, flat canvas
under lists/forms), surfaces #0D1013/#111417/#171B1F/#1E2328,
hairline white@8%, text #F4F6F8/#A7B0B8/#7C868F, one teal accent
#2DD4BF for live/agent state only, white primary buttons (ink in
light theme), status hues always paired with a word, radius family
8/12/16/24/full, type scale per research (body 15/22, nothing below
11sp). Violet/purple gradient removed everywhere (theme, chips, nav,
bubble edge, selected states). Light theme retokenised to match.

Every-screen audit/fixes: Home, Tasks, Memory, Settings, Providers,
Projects, Skills, Local, Activity, Observation, Automation/Self-test,
Onboarding — emoji-as-icons removed, simple words, tonal nav selected
pill, card radius/padding unified, no rectangle-in-rectangle (solid
fills + hairline, no shadow under translucent fill), 48dp targets.

Performance: static backdrop (infinite mesh drift + grain removed),
Providers converted to a keyed LazyColumn (only visible cards
compose; per-card entrance animation removed), key-existence check
moved off the composition thread (first launch/tab switch), seamless
mode shortens pre-tap delay 420ms → 120ms.

**UI/UX Pro Max skill: NOT installed, copied or run.** It is MIT, but
install was flagged as needing owner approval; this build used the
research report's concepts/tokens only. Approval still open.

## 2. Optional Shizuku helper

- Deps `dev.rikka.shizuku:api/provider:13.1.5` (MIT; attribution in
  new `NOTICE`). Manifest `ShizukuProvider` + package visibility.
- Permission flow mirrors Shizuku's: ping binder, check grant,
  request via Shizuku's dialog, rationale guidance. Status state
  machine: Off / Not installed / Not running / Needs your OK / Ready.
- UserService (daemon=false, process suffix "helper", stable tag,
  R8 keep rules verified in mapping) with a fixed-primitive Binder
  surface (hand-written Stub/Proxy, destroy = 16777114): tap,
  long-press, swipe, allowlisted keys (Back/Home/Enter/Del/Tab/
  D-pad/App-switch), screenshot, app launch. **No shell strings, no
  text injection, no settings changes can be expressed.** Arguments
  validated app-side and again helper-side (bounds, durations,
  keycode allowlist, package-name format).
- Injection via reflectively connected UiAutomation
  (`FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES`, so LETSDIVE's own
  accessibility service keeps events), InputManager fallback; every
  reflective call guarded, failure = false, never crash.
- Setup card in Settings: plain-words what/why, live status chip,
  opt-in switch (**default off**), Open/Get Shizuku, Allow, Test
  helper (real ping), and 8-step wireless-debugging pairing guide
  incl. reboot restart, home-Wi-Fi warning, how to stop/revoke.
- Tap ladder rung after accessibility gestures, before vision (both
  model taps and the fast search path). Absent/stopped/not-granted/
  dead → rung skipped silently, work continues as before.
- Never bypasses security: gate refuses password targets and
  CAPTCHA/OTP/MFA/security-check screens; review gate unchanged;
  LETSDIVE never starts Shizuku, grants itself anything, or enables
  accessibility.

## 3. Two control modes

- **No-Cursor (default)**: seamless gestures, bubble + landing
  ripple, freehand/annotation ink only when explaining.
- **Cursor**: travelling cursor to the exact landing point, bubble
  below it.
- Settings → "How I tap" toggle, remembered in DataStore; pill shows
  the live mode ("No cursor" / "Cursor" / "Cursor for this step").
- Auto-switch: a failed No-Cursor step borrows the cursor for the
  retry; when that step finishes (or task stops) it switches back.
  Cursor is never borrowed beyond one step and never becomes default.
- Same gesture set in both modes (tested).

## Verification

- Unit tests: **465/465 PASS** (450 click-phase + 15 new: control
  modes/auto-switch/switch-back/gesture set, simulated helper
  primitives/refusals/gate/fallback, ladder rung ordering/point).
  Note: Gradle's test executor cannot connect back in this sandbox,
  so the compiled suite was run directly with JUnitCore — same
  classes, full count.
- Lint (release): **0 errors** (37 warnings, 6 hints, pre-existing
  classes).
- Release APK: `app/build/outputs/apk/release/app-release.apk`,
  2,015,944 bytes, versionCode 21 / 1.7.0, R8 minified, helper class
  name preserved in mapping.
  - SHA-256 `f98f210a8e9bb2e9b22ecf00ecf4595361c0e2d07f57fdf426cfc609832facfe`
  - MD5 `e0a574ec9d70cc42efbf54738b6cdc26`
  - Signing cert SHA-256
    `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`
    (permanent keystore in `~/workspace/letsdive-signing`, updates
    in place).
- Secret scan: clean (only redaction-test fixtures and the
  redactor's own patterns matched).
- README/badges (v1.7.0, 465 tests), CHANGELOG, RELEASE_NOTES_v1.7.0.md,
  NOTICE, docs/ANDROID_PERMISSIONS.md synced. Repo otherwise synced
  in staging; nothing pushed.

## PASS / NOT RUN

- PASS: compile (debug+release), 465 unit tests, lint 0 errors,
  signed release APK with expected cert, secret scan.
- NOT RUN (device gate, owner's Realme): visual approval of the new
  UI, YouTube Search retest, No-Cursor/Cursor feel + auto-switch on
  real steps, Shizuku pairing/grant/helper tap on this unit
  (incl. ColorOS/MediaTek helper-crash risk noted in research),
  accessibility events while helper connected, reboot → guided
  restart. Emulator/simulated results do not substitute.
