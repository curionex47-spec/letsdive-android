# LETSDIVE

> You give the assignment once. LETSDIVE owns the process.

LETSDIVE is an Android-first autonomous assistant, phone-control surface
and persistent project/task workspace for the owner's Realme 15T. It is
local-first, silent by default, and built under a hard Zero-Spend rule:
free tools and genuinely free quotas only, with paid usage blocked
technically rather than merely discouraged.

**Current state: 1.2.0-phase11 (Phase 11 owner-feedback fixes: glass glitch, immersive insets, pill stop removes pill, bubble below cursor, YouTube fast path, unlimited steps, voice in/out, simple words — docs/UI_PHASE11.md; on top of 1.1.0-phase10, on top of 1.0.0-rc1 (Phase 9 security/performance/release hardening, on top of 0.9.0-phase8 (Phase 8 Skills/adapters/learning, on top of 0.8.0-phase7 Project Worker +
auto-resume, on top of 0.7.0-phase6 LETSDIVE_HOME/memory and 0.6.0-agent
providers + agent loop).** Projects tab: assignment intake with SAF
attachments, research planner, versioned criteria/work packages,
duplicate-safe provider submission, independent QA with bounded
corrections, evidence reports in LETSDIVE_HOME/projects. Interrupted
RUNNING tasks auto-resume by themselves (launch, accessibility connect,
overlay start, boot/update, watchdog); owner pause/stop never does;
force-stop blocks auto-start until manual launch (Android rule), then
resume fires immediately — see docs/PROJECT_WORKER.md. On top of the Phase 0-4 foundation (shell,
floating icon, Accessibility automation engine, consented capture):
provider registry with one verified-free route (OpenRouter
`openrouter/free`, published 20 RPM / 50 RPD, no card; Gemini/Groq
UNKNOWN and disabled until quotas verify — `docs/PROVIDER_REGISTRY.md`),
Zero-Spend firewall pre-flight on every request with a Room quota
ledger (local estimate, configurable cap + reserve, safe pause, no paid
fallback in code), Keystore-encrypted API-key storage with masked
in-app entry, travelling white pointer cursor with captions, annotation
and freehand drawing, bottom control pill (mic opt-in, text input,
pause, red stop), redesigned first-launch permission setup (shown
once), Settings performance fixes, and the full agent loop
(observe -> model JSON action -> cursor/highlight/caption -> execute ->
re-observe; step limit, loop/stall detection, review card only for
send/post/submit/payment/delete — `docs/AGENT_PROTOCOL.md`).
INTERNET permission is now used only for owner-keyed HTTPS calls to
pinned official provider hosts; cleartext is disabled and capture
frames leave the phone only as one downscaled vision-grounding
frame to the owner's keyed vision provider while screen-sharing is
active and the screen has no readable controls (Phase 13; never on
password screens, never stored). Live provider call, cross-app agent tasks
and device re-test are **NOT RUN** yet — they need the owner's free key
(step 8) and the Realme 15T checks below.

## Repository

- Target: `curionex47-spec/letsdive-android` (private), confirmed by the
  owner on 2026-12-19. Product/display name: LETSDIVE.
- Baseline: `baseline/phase-0` from the initial commit `ae93afd…`.
- Development branch: `muse/phase-0-1-shell` (Phase 0/1 pushed at `cab746e`; Phase 2 prepared in staging for the next push). `main` is not
  merged to without owner approval.
- Specification: LETSDIVE Ultra Master Execution Prompt v1 and Master
  Roadmap v6 (verbatim copy in `docs/LETSDIVE_MASTER_ROADMAP_V6.md`).

## Build

Requirements: JDK 17, Android SDK platform 36, build-tools 35.0.0.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Toolchain is pinned in `gradle/libs.versions.toml` (AGP 8.13.2, Gradle
8.13, Kotlin 2.2.21, Compose BOM 2025.12.01, compileSdk/targetSdk 36,
minSdk 26). Rationale and sources: `docs/ARCHITECTURE.md`.

The Gradle wrapper jar is a binary. If it is missing after a text-only
snapshot push, regenerate it once with any local Gradle
(`gradle wrapper --gradle-version 8.13`) — CI does this automatically.

## Install on the Realme 15T (owner test)

1. Download the `letsdive-debug-apk` artifact from the GitHub Actions run
   (or take `app/build/outputs/apk/debug/app-debug.apk` from a local build).
2. Verify its SHA-256 against `apk-sha256.txt` in the same artifact.
3. Transfer the APK to the phone and install it (Android will ask to allow
   installs from that source; this is a debug build, not a store release).
4. First launch shows the one-time setup with real permission cards
   (grant or skip; it must not reappear on later launches, and text must
   be readable in light and dark). Create a
   task from Home, attach a file if you like, then force-stop and reopen
   the app — the task must still be there (Room persistence check).
5. Phase 2 checks: Settings → Floating assistant → enable "Show floating
   icon". Read the permission education, then grant "Display over other
   apps" in Android Settings and return — the tiny icon must appear.
   Drag it (it docks to the nearest edge), tap it (compact panel with
   your task status), Collapse, Pause/Resume, and Stop from the panel,
   Settings and the notification. Try each "Test cursor (demo)" button —
   the labelled demo primitive must show briefly and disappear. Rotate
   the phone and restart the app — the icon position must be restored.
   Finally revoke "Display over other apps" in Android Settings while
   the icon is showing — the icon must disappear and the app must keep
   working normally. Record the phone's Android version with your result.
6. Phase 3 checks: Settings → Full Autopilot readiness → read the
   disclosure → enable "LETSDIVE automation" in Android Settings →
   Accessibility, then return — readiness must show Accessibility ON.
   Open "Inspect current screen" — it must list LETSDIVE's own controls
   (password contents never shown). Open the automation self-test and
   run it: the counter must reach 1, the field must contain
   "hello letsdive", and the medium-risk step must ask for confirmation
   before marking Sent; each step must report COMPLETED with
   verification. Decline the confirmation on a second run — that step
   must not execute. Check Settings → Action journal, force-stop and
   reopen — journal entries must persist. Finally turn the Accessibility
   service off in Android Settings — readiness must show OFF, inspect
   must refuse honestly, and the rest of the app must keep working.
   Only after this passes, try Inspect in an ordinary app (e.g. Settings
   or a browser) and report what capability it shows.

7. Phase 4 checks: Settings → Screen observation & diagnostics → read
   the education dialog → Start capture session → in Android's dialog,
   share the screen (or a single app) → state must show ACTIVE and the
   ongoing notification must offer Stop. Capture one frame — a
   downscaled preview must appear. Switch to another app, capture again,
   then Stop from the notification — state must show stopped and the
   frame must be gone. Start again and decline Android's consent —
   state must show CONSENT_DENIED and nothing captured. Save a frame,
   confirm the saved note, then Delete saved frame. Open a password
   field in any app, capture, and try Save — it must be refused.
   Check Diagnostics: capture/observation metrics must show real
   counts; OCR must honestly say NOT RUN. Record results + Android
   version. Note: Android may show its own capture indicators; LETSDIVE
   must never capture without the consent dialog appearing first.

8. Phase 5 + agent checks: get a free OpenRouter key from
   https://openrouter.ai/keys (no card for free models), then in
   LETSDIVE Settings → Provider Center paste it (never into chat), Save
   key, Run connection test — it must report success with latency, or an
   honest classified failure. Check the local quota ledger counts the
   request. Then Settings → Floating assistant → Demo sequence: cursor
   must travel between targets with captions, highlight, annotation,
   freehand check-mark and the control pill visible; Stop/Pause on the
   pill must respond. Finally give a real task from Home ("Run agent")
   or the pill, e.g. "Open Settings and turn on airplane mode" is
   high-risk — prefer "Open the Clock app and show alarms": watch the
   cursor travel, captions update, and the run end with Done or an
   honest stop. Try a send task and confirm the review card shows the
   exact text before anything is sent; decline it and confirm nothing
   was sent. Report results + Android version.

9. Phase 6 checks: open the new Memory tab → Choose folder, pick/create
   a LETSDIVE folder — structure creation must report success; check the
   folder in a file manager for 00_CORE…12_CACHE and seed files. Add a
   memory (e.g. a preference), search for it, correct it, delete a
   throwaway one. Export backup to a file, then Restore it — preview must
   show all checksums OK before you confirm; entries import. Run an agent
   task, force-stop the app mid-run (or after), reopen Memory — an
   interrupted-task card with Resume must appear if it did not finish.
   Also confirm upgrading from 0.6.0 keeps tasks/settings (Room v4→v5
   migration) and report results + Android version.

10. Phase 7 + auto-resume checks: open the Projects tab → New assignment
   (e.g. "Write a 1-page guide to free Android automation tools"), attach
   a .txt/.md file → worker must progress through stages with evidence;
   without a provider key it must BLOCK at submission with the exact
   reason (not fake-complete), and Resume after adding the key must
   continue the same project. Check QA verdicts, edit criteria (new
   version), and the evidence report; look in LETSDIVE_HOME/projects for
   work-package/result/report files. Auto-resume: start an agent task,
   kill the app process mid-task (swipe from recents / adb), reopen —
   it must resume by itself with "Resuming task…" (no card tap). Pause a
   task, kill and reopen — it must NOT resume. Reboot the phone with a
   task interrupted — it must resume or post "Tap to resume task".
   Force-stop LETSDIVE, confirm nothing auto-starts (Android rule), then
   launch manually — resume must fire immediately. Report results +
   Android version.

11. Phase 8 skills checks: open the Skills tab — 4 built-in guides must
    list as BUILT_IN; export a pack, re-import it — copies must land
    QUARANTINED (not usable) until you Approve; edit a skill (version
    bumps); run a successful agent task (e.g. "open Settings and search
    bluetooth") — a DRAFT learned skill must appear for your approval,
    never auto-active; check App adapters section records the app with
    hit/miss counts. Confirm upgrading from 0.8.0 keeps data (Room
    v6→v7). Report results + Android version.

12. **Consolidated RC checklist (1.0.0-rc1) — run top to bottom, record
    PASS/FAIL + Android version for each:** (a) install over previous
    build, data/settings/key survive, no onboarding re-show; (b) fresh
    install: onboarding once, readable light+dark, real permission
    toggles; (c) floating icon drag/dock/expand/collapse/pause/stop,
    revoke overlay; (d) cursor demo: travel, ripple, annotation,
    freehand, pill pause/stop; (e) accessibility readiness, inspect,
    self-test incl. decline path, journal persists, revoke refuses;
    (f) capture consent/frame/stop/decline/password-save-refusal;
    (g) Provider Center: save free key, connection test, quota counts,
    delete key; (h) real agent task cross-app + send-task review card
    decline; (i) Memory: workspace pick, add/search/correct/delete,
    backup export + restore preview checksums; (j) Project: assignment
    progresses or BLOCKS honestly without key, QA + report files;
    (k) auto-resume: kill mid-task resumes itself, owner-paused does
    not, reboot resumes or notifies, force-stop blocks then launch
    resumes; (l) Skills: built-ins list, import lands QUARANTINED,
    approve, learned DRAFT after a task; (m) Settings scroll smooth,
    battery guidance opens Android settings; (n) Danger zone wipe on a
    throwaway install: data/keys gone, LETSDIVE_HOME files remain,
    onboarding shows again; (o) TalkBack pass over Home/Settings/pill.
    Merge to `main` only after this passes (owner decision 2026-12-19).

13. **Phase 10 checklist (1.1.0-phase10)** — (a) Providers: paste
    OpenRouter key, Save (must NOT crash), Test shows green Connected;
    (b) pill: no floating icon/popup anywhere, pill small + draggable,
    position survives restart; Ask opens composer, attach any file
    (apk/md/txt), send creates task; (c) say "hey" in composer: cursor
    bubble replies "Hi there!"; run a task: bubble moves WITH cursor,
    flips at edges; (d) Stop mid-task and while idle: stops instantly,
    bubble clears, no stuck "Stopping…"; (e) Settings after stopping:
    no stale stop button; (f) Home/Tasks/Memory/Settings glass look,
    bottom pill nav, smooth scroll, light + dark; (g) task without key
    says why + Add key button; detail scrolls fully, attachments listed;
    swipe task deletes; (h) Memory: auto-learned entry after a run,
    "Shared with every provider" visible.

14. **Phase 11 checklist (1.2.0-phase11)** — install OVER the Phase 10
    build (same package/signing; tasks, keys and settings must survive).
    (a) No rectangle-inside-rectangle on any card; header clear of the
    status bar; system nav buttons hidden in-app (swipe up from the
    bottom edge brings them back briefly); bottom pill nav fully
    visible. (b) Back: big Back control pinned top-left on sub-screens;
    Android back goes back inside the app, never straight out;
    double-back on Home exits with a toast. (c) Home → **Start
    autopilot**: allow screen sharing → app minimizes to phone home,
    pill + cursor appear. (d) Pill: bubble sits BELOW the cursor;
    normal work shows only cursor + tiny ripple + bubble (no boxes or
    drawings unless you ask it to explain); composer ✕ closes, tapping
    outside closes without tapping the app underneath, composer rises
    above the keyboard. (e) Stop on the pill: agent stops AND pill
    disappears AND screen-watching stops; bring it back from the
    notification "Show pill", Home, or Settings. Pause keeps the pill.
    (f) YouTube: "open youtube and search lofi beats" — opens YouTube,
    taps Search, types, submits, results show; no random video taps.
    Then "play lofi beats on youtube". (g) Voice: Home 🎤 Talk (allow
    microphone after the explanation), speak a task — words appear as
    you speak; pill mic does the same; Settings → Voice → Speak replies
    reads the final answer aloud; Quiet is the default. (h) No
    zero-spend or max-steps controls anywhere; long task keeps going
    past 30 steps; if it gets stuck it says it is trying another way.
    (i) Attach a .md, .zip and .apk: task context summarizes them; the
    APK is inspected, never installed. Record results + Android version.

15. **Phase 11 local intelligence + learning checklist** — (a) fresh
    install / update-in-place: Settings → **On-phone AI (optional)**
    shows Cloud-powered, master switch off, every capability off,
    wake word off, nothing downloaded; cloud tasks still work with
    your key. (b) On-phone AI screen: sticky Back chip, mode cards
    in simple words; each capability lists engines with honest
    states (platform = Installed, others = Download required);
    Test on Android listening/speaking/document reading records a
    real result + time. (c) Download… on any engine: confirm sheet
    shows size/storage/languages/licence/limits and Download stays
    disabled with the unverified reason — nothing downloads.
    (d) Hybrid: set On-phone thinking to Ask me each time, run a
    task — review card asks; Approve runs on cloud once, Stop stops
    with a saved place. (e) Local-only: run a task — plain bubble
    says Local-only is on, nothing is sent, task shows Blocked,
    checkpoint saved; switch back to Cloud-powered and resume.
    (f) Performance/privacy choices survive an app restart; Reset
    on-phone AI returns to defaults without touching tasks/keys.
    (g) Learning: finish a task (and fail one) — Memory →
    **Learned from your work** shows the lesson (what worked / app
    patterns / mistakes, no secrets); Correct/Delete work; a draft
    skill appears in Skills, does nothing until approved, then is
    used automatically. Record results + Android version.

## Documentation

- `PROJECT_RULES.md` — non-negotiable engineering and safety rules.
- `docs/ARCHITECTURE.md` — modules, toolchain, data flow.
- `docs/UI_UX_SPEC.md` — design system, screens, motion, accessibility.
- `docs/BRAND_GUIDE.md` — logo concepts, chosen mark, usage rules.
- `docs/SECURITY_MODEL.md` — threat model and trust boundaries.
- `docs/TEST_PLAN.md` — test pyramid and acceptance matrix.
- `docs/IMPLEMENTATION_STATUS.md` — done / in progress / blocked, with evidence.
- `docs/REPOSITORY_RECONNAISSANCE.md` — Step A findings.
- `docs/ANDROID_PERMISSIONS.md` — every permission, why, and how to revoke it.
- `docs/PROVIDER_REGISTRY.md` — verified-free provider research + sources.
- `docs/AGENT_PROTOCOL.md` — agent loop + JSON action protocol.
- `docs/DATA_AND_MEMORY.md` — LETSDIVE_HOME, schema v5, backup/restore.
- `docs/SKILLS_AND_ADAPTERS.md` — Phase 8 schema, quarantine, drift, learning, roles.
- `docs/PROJECT_WORKER.md` — Phase 7 pipeline, QA/corrections, auto-resume paths + force-stop honesty.
- `docs/REFERENCE_REPOS.md` — Freedive/CellClaw Step D decision (clean-room).
- `CHANGELOG.md` — owner-visible changes.
- `docs/SECURITY_AUDIT_PHASE9.md` — Phase 9 audit findings + fixes.
- `docs/SBOM.md` — dependency inventory + licences.
- `docs/UI_PHASE10.md` — Phase 10 design system, inspiration, licences, bug root causes.
- `docs/UI_PHASE11.md` — Phase 11 fixes, root causes, authority cross-check, honest gaps.
- `docs/LOCAL_INTELLIGENCE_ARCHITECTURE.md` — optional on-phone AI: modes, router, honest states.
- `docs/LOCAL_ENGINE_REGISTRY.md` / `docs/LOCAL_MODEL_CATALOGUE.md` / `docs/LOCAL_MODEL_LICENSES.md` — engines, packages, licences.
- `docs/LOCAL_PROCESSING_MODES.md` / `docs/LOCAL_PRIVACY_AND_PERMISSIONS.md` — Cloud/Hybrid/Local-only, mic/wake/privacy rules.
- `docs/LOCAL_ENGINE_BENCHMARKS.md` / `docs/LOCAL_ENGINE_TEST_REPORT.md` — NOT RUN honestly until engines ship.
- `docs/RELEASE.md` — signing, install/update/backup/uninstall, iOS assessment.

## Phase 12 test checklist (Skills B-H, v1.3.0-phase12)

Install over Phase 11 (data kept). Then check:
1. Home → Activity card opens; run a task and watch real steps, skill names and todo progress appear.
2. Skills: search, filter chips, Details; count is 82 built-ins.
3. Say/type a normal question — conversation reply, no task. Give a multi-step job — plan + skills chosen automatically.
4. "Open YouTube and search Techno Gamer" still works; bubble shows chosen skill chain in Activity.
5. Import a skill ZIP and a public GitHub skill link — both wait for your OK, never run by themselves.
6. Kill the app mid-task, reopen — task/todo/activity preserved, auto-resume as before.
7. Provider failure (bad key on first provider) — switches to next, same task continues, Activity shows the switch.

## Phase 13 test checklist (deep fix, v1.4.2-phase13)

0. Providers: tap any "Get a key" / Docs / Pricing link — it opens
   in Chrome. Custom provider endpoint and typed base URL too.

**Updating (Phase 13.3 stable signing, versionCode 17):** builds before
this used a changing debug certificate, so Android blocked updates with
a "conflicting" error. This build starts ONE permanent signing key
(cert SHA-256 `c7e67f52…6f8`, docs/SIGNING.md). One time only: export a
backup (Memory tab), uninstall the old app, install this build,
restore + re-enter provider keys. **Every future version then updates
over the top with no conflict and no data loss — never uninstall for
an update again.** Then check:

1. **YouTube search by voice**: Start autopilot → share entire screen →
   tap mic ONCE → say the whole command in one go: "Open YouTube and
   search Techno Gamer". It must hear the whole sentence first (no
   acting mid-sentence), cursor travels to the YouTube icon and taps
   it, then finds Search (even from Shorts), types, submits, results
   show. No "can't read this screen" dead-end while sharing.
2. **WhatsApp**: say "Open WhatsApp" — cursor goes to the icon, taps,
   WhatsApp opens. Then give another command without tapping mic
   again — listening stayed open.
3. **Play short**: open YouTube Shorts yourself, say "tap this short
   to play it" — cursor moves to the video centre and taps.
4. **Continuous listening**: tap mic once, give two or three commands
   back-to-back, say "stop" mid-task (stops at once), tap mic again
   to stop listening. Replies are text under the cursor only — no
   voice replies, no mode button anywhere.
5. **Custom provider**: Providers → Your providers → Add. Name, base
   URL, key, position — kind stays on **Auto-detect** (Phase 13.1:
   no model ID to type). Tap **1 · Detect & fetch models**: it works
   out OpenAI-compatible vs Anthropic-compatible itself, fetches the
   model list, and shows **only models usable here** (chat models;
   embedding/speech/image models are hidden, with a count like
   "12 models found, 5 usable here"). Best model is preselected —
   change it if you like — then **2 · Test selected model** must go
   green before **3 · Save provider** unlocks. If fetching fails it
   says why in plain words and only then lets you type a model ID.
   Changing the URL or key clears the list — fetch again. Same
   test-first rule on every built-in provider: Test first, Save
   second, never save-then-test.
6. **Sessions**: Home "Recent sessions" and Tasks show one box per
   talking session with a headline; tap to expand commands; Delete is
   solid red, asks first, and works.
7. **UI**: Run/chips/Delete/Export text never squeezes vertical;
   nothing hides under the bottom bar; header clear of status/camera;
   check Skills, Activity, Home, Tasks, Memory, Settings, Providers
   in light and dark.
