# LETSDIVE Implementation Status

## Current state — v2.0.0 (versionCode 22), 2027-01-01

- **Version:** 2.0.0 (versionCode 22), stable-signed (cert SHA-256
  `c7e67f52…f8`); updates install in place over v1.7.0.
- **v2.0.0 remake:** frosted-glass UI + spring motion (static
  fallback, reduced motion), capsule shortcut arc driven by the
  tested core model, snapshot generation/revision + stale refusal,
  Stop takeover epoch, confidence target resolver with
  English/Hindi/Hinglish aliases and occlusion-aware taps, settle
  policies, re-grounded batch actions, steering states, Phone
  check live probes, Used-today ledger. Saved-tasks, trial-skill,
  key-rotation and token-accounting are tested core models; their
  full store/UI wiring is partial (see report NOT RUN/gaps).
- **Owner add (v2):** task-complete call (full-screen intent where
  Android allows, silent banner in Quiet mode by default, Answer
  conversation grounded in task summary/steps/journal via
  Deepgram-or-phone voice with barge-in, Decline/Snooze 5 min,
  Settings on/off + quiet-banner option) and intelligent
  low-latency command mode (local-first routing, measured routing
  time, pill/Home state, 400 ms snapshot-reuse window).
- **Evidence:** 518/525 unit tests PASS (48 classes, JUnitCore), lintRelease 0 errors (52 warnings, 6 hints), assembleRelease PASS, APK 2,048,908 bytes SHA-256 `1300844b788f4537770cd0c51fde5ef639bb107c09dd3d8b776ffabd4cf60532`, apksigner cert `c7e67f52…f8`, secret + reference-name scans clean — see `reports/(latest) V2_0_0_REMAKE_REPORT.md`.
- **NOT RUN:** device visual/feel, full-screen-intent grant and
  ringing on the owner's phone, Deepgram live call conversation,
  YouTube Search retest, helper pairing. Unit tests are not a
  device pass.

## Previous state — v1.6.0, 2026-12-30 (history)

- **Version:** 1.6.0 (versionCode 20), stable-signed (cert SHA-256
  `c7e67f52…f8`); updates install in place over v1.5.1/v1.5.0.
- **v1.6.0 final:** black-gradient UI (dark default), auto model
  team (best reasoning + vision synced, test-before-switch, per-role
  fallback), Deepgram streaming voice section with on-device fallback,
  Quiet/Voice toggle (Quiet default), deterministic Hinglish
  FastMatch + latency budgets, steering/needs-you/ask-screen.
  Device/live NOT RUN.
- **v1.6.0:** app-imposed request limiter removed completely
  (daily-limit card/slider/setting, local cap/reserve, published/learned
  RPD routing gates, quota-budget firewall guard, auto-resume quota
  gate). Tasks use as many requests as they need; provider-imposed
  limits still handled by RPM self-throttle, 429 cooldown, fallback,
  unlimited wait-and-resume. Learned RPD is display-only information.
- **v1.5.1:** per-key RPM/RPD learning from provider rate-limit
  headers on Test + every response (persisted, Room v11 additive),
  per-provider sliding-window self-throttling before each model call,
  and unlimited wait-and-resume rounds when all routes are
  rate-limited/cooling (floor + jitter + recheck cap,
  permanent errors never retried). Provider Center shows learned
  limits. Device/live NOT RUN.
- **What shipped since the history below:** Phase 13 grounding overhaul
  (wait-for-stable, merged window roots, vision coordinate grounding,
  human-like icon tap), voice replies and all modes removed (one silent
  mode, mic tap-once continuous listening, whole-command endpointing),
  session-grouped tasks (Room v10), custom providers with
  OpenAI/Anthropic auto-detection + usable-model fetch,
  test-first-then-save, clickable provider URLs, permanent stable
  signing, and the v1.5.0 audit/fix cycles (dead switches wired, false
  privacy copy corrected, 48dp targets, contrast fixes, confirm dialogs).
- **Evidence:** 351/351 unit tests PASS (37 classes), lint 0 errors,
  assembleDebug + assembleRelease PASS, apksigner cert `c7e67f52…f8`
  on both APKs — see `RELEASE_NOTES_v1.5.0.md` for exact hashes.
- **NOT RUN:** on-device behaviour of v1.5.0 and live provider/vision
  calls at release-prep time. Unit tests are not a device pass.
- **Known partial:** skill discovery (policy/gate, no autonomous web
  search), declarative-only plugins, built-in catalogue 82 skills,
  on-device model downloads disabled until verified.

Everything below this section is **history** (per-phase record as it was
written at the time). Where it disagrees with the current state above —
three modes, floating icon, zero-spend toggle, "tasks are stored, not
executed", unsigned release — the current state wins; those designs were
superseded.

---

Last updated: 2026-12-19 (1.3.0-phase12 Skills B-H; previously 1.2.0-phase11 owner-feedback fixes, local staging; 1.0.0-rc1 pushed at `a4cdc17` on `muse/phase-0-1-shell`)

## Provenance

- Repository: `curionex47-spec/letsdive-android` (private), confirmed by
  the owner 2026-12-19. Baseline `baseline/phase-0` and feature branch
  `muse/phase-0-1-shell` created from initial commit `ae93afd…`; `main`
  untouched. This milestone was prepared in local staging for review
  before snapshot push; no GitHub writes were made by the staging agent.
- Specification: Ultra Master Execution Prompt v1 (1,917 lines).
- Roadmap: `docs/LETSDIVE_MASTER_ROADMAP_V6.md` is a **verbatim
  byte-identical copy** of the owner-supplied
  `LETSDIVE_Master_Roadmap_v6.txt` (784 lines, SHA-256
  `7e228d5129c83dc3679d26c684c7f8850dc004b2c83dd5eec8dc6106feb35b3b`,
  verified by hash after copying; provenance recorded here, not by
  editing the roadmap).

## Phase numbering mapping (roadmap vs prompt)

| Work | Roadmap v6 | Prompt | This milestone |
|---|---|---|---|
| Brand, design system, app shell | part of Phase 1 | Phase 1 | **Done (this build)** |
| Floating icon + cursor overlay | part of Phase 1 | Phase 2 | **Done in staging (this build); device test NOT RUN** |
| Accessibility automation | Phase 2 | Phase 3 | **Done in staging (this build); device test NOT RUN** |
| Screen observation | later | Phase 4 | **Done in staging (this build); device capture NOT RUN** |
| Providers + Zero-Spend enforcement | later | Phase 5 | **Done in staging (0.6.0-agent); live call NOT RUN (owner key)** |
| Agent loop (owner directive, ahead of Project Worker) | later | Phase 7-adjacent | **Done in staging; device cross-app NOT RUN** |
| LETSDIVE_HOME / memory | later | Phase 6 | **Done in staging (0.7.0-phase6); device NOT RUN** |
| Project Worker + auto-resume | later | Phase 7 | **Done (0.8.0-phase7); device NOT RUN** |
| Skills, adapters, learning | later | Phase 8 | **Done in staging (0.9.0-phase8); device NOT RUN** |
| Security, performance, release | later | Phase 9 | **Done in staging (1.0.0-rc1); device regression NOT RUN** |

Execution order follows the prompt (brand/shell first, overlay next),
which satisfies both documents. Phase 2 completes Roadmap Phase 1;
Phase 3 is Roadmap Phase 2.

## Done in 1.2.0-phase11 — owner-feedback fixes (2026-12-19, staging)

Glass inner-rectangle root-caused (shadow through translucent fill)
and fixed; immersive nav bar + status insets; sticky big back +
in-app Android back; bubble below cursor; explain-only drawing; pill
Stop removes pill + stops watching; composer ✕/scrim/IME; Home Start
autopilot; agent fast path + recovery ladder + unlimited steps + 18
auto-switching built-in skills; attachments read on-device; voice
in/out; zero-spend/max-steps UI removed; simple words, Advanced for
dev tools. Details + authority cross-check: docs/UI_PHASE11.md.
Also: 51-entry provider ecosystem (16 chat adapters + 8 REST,
capability chains, master fallback order, trial/research gates,
invisible spend guard), three modes (Quiet/Talk/Tell-me, talk-and-do
conversational), optional on-phone AI (cloud default, downloads
honestly disabled until verified), learning-from-work feed.
Evidence (fix-recheck cycles): cycle 1 compile FAIL 13 errors fixed;
cycle 2 compile PASS, tests 252/258 (6 fixed: result-match editable
field, open-app verification, manual-primary order, skill count,
summary wording); cycle 3 lint 0 errors (29 warnings) + assembleDebug
PASS, tests 257/258 (fast-path test task corrected); cycle 4
**258/258 tests PASS** via JUnitCore, remnant grep clean (internal
code only). APK 13,557,852 bytes SHA-256
73f76b1367c94d55b276fe288bfda5f9f5be382de82c6e16ecfcb163cbd7e192,
vc12 1.2.0-phase11, +RECORD_AUDIO. Device/live NOT RUN — README
steps 14-15.

## Done in 1.1.0-phase10 — owner-feedback redesign (2026-12-19, staging)

Glass aurora UI (indigo->violet->teal, frosted cards, floating glass
pill nav), pill-only overlay with Ask composer + cursor talking
bubble, minimal provider cards, plain copy. Critical fixes: Save Key
crash (Keystore IV), pill Stop lands, live Settings stop state, task
reason/RUNNING wiring (Room v8). Details: docs/UI_PHASE10.md.
Evidence: compile PASS, 169/169 unit tests PASS via JUnitCore
(159 + 10 new Phase10Logic), lint + APK below. Device re-test
NOT RUN — README step 13.

## Done in 1.0.0-rc1 — Phase 9 (2026-12-19, staging, not yet pushed)

Security hardening, performance, release readiness. Details:
docs/SECURITY_AUDIT_PHASE9.md, docs/SBOM.md, docs/RELEASE.md.

- Manifest/permission audit: 7 permissions all justified, exported
  components reviewed; cloud backup + device transfer DISABLED
  (allowBackup=false; was including Room DB + DataStore).
- Secret scan (keys/tokens/private-key patterns + hardcoded assignments):
  0 hits; no Log/println in main; keystore gitignored; provider-id
  filename validation.
- UnsafeFileGuard + BoundedRead: executable/double-extension/MIME-spoof/
  traversal/duplicate/oversize rejection in backup restore + attachment
  intake; bounded reads on backup/skill-import/extraction/provider
  response (zip-bomb OOM fixed).
- Privacy: Settings Danger zone wipe (Room, keys, settings, workspace
  pointer+permission, captures; LETSDIVE_HOME files kept). Battery
  guidance via Android settings only, no exemption permission.
- Performance: StrictMode log-only in debuggable builds; overlay
  invalidation audit (animating-only); no FPS claimed.
- Release: R8 minify + shrink; signing only from owner
  keystore.properties, unsigned otherwise (verified DOES NOT VERIFY —
  honest, not faked). Install/update/backup/uninstall + iOS assessment
  in docs/RELEASE.md. Consolidated RC checklist README step 12.

### Evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile debug+release+unit-test | PASS | Gradle offline in-process (2 real errors found/fixed: Properties import shadowing, DataWiper package shadowing; BuildConfig dropped for FLAG_DEBUGGABLE) |
| Unit tests | PASS | **159/159** via JUnitCore (152 prior + 7 UnsafeFileGuard). First runs exposed classpath gaps + duplicate-zip test construction, fixed; 1 existing assertion updated for stricter message |
| Lint | PASS | 0 errors, 10 warnings, 7 hints; lintVitalRelease PASS |
| assembleDebug | PASS | APK 13,115,304 bytes, SHA-256 d6dc575716f61fca4eef2754ed95bb4e1c33b38cb8c15e92e250d6d9b8eec434, apksigner verify OK (debug key) |
| assembleRelease | PASS (unsigned) | APK 1,708,312 bytes (R8+shrink), SHA-256 1b503424365b180bb601dea5f13eb208b3e91f51d1f4877b8c9bbcfda090d0e2, apksigner DOES NOT VERIFY (no owner keystore — by design) |
| aapt2 both | PASS | app.letsdive vc10 1.0.0-rc1 min26 target36; same 7 permissions + AndroidX signature, both variants |
| Device regression/profiling/TalkBack | NOT RUN | README step 12, Realme 15T |
| Live provider / CVE scan / Actions | NOT RUN | Owner key / offline / workflow permission |

## Final per-phase verdict (honest, 2026-12-19)

| Phase | Build/tests | Device | Verdict |
|---|---|---|---|
| 0 Repo/baseline/build | PASS | n/a | PASS (Actions BLOCKED: workflow permission) |
| 1 Brand/shell | PASS | Partial (owner screenshots; onboarding fixed after) | PASS pending RC checklist |
| 2 Floating icon/cursor | PASS | Partial (ripple seen; cursor/pill re-test pending) | NOT RUN full |
| 3 Accessibility automation | PASS | NOT RUN | NOT RUN |
| 4 Screen observation | PASS | NOT RUN | NOT RUN |
| 5 Providers/Zero-Spend | PASS | NOT RUN | Live call BLOCKED on owner key |
| 6 LETSDIVE_HOME/memory | PASS | NOT RUN | NOT RUN |
| 7 Project Worker + auto-resume | PASS | NOT RUN | NOT RUN |
| 8 Skills/adapters/learning | PASS | NOT RUN | NOT RUN |
| 9 Security/perf/release | PASS | NOT RUN | RC ready; signed release BLOCKED on owner keystore |

Nothing above claims device, provider, store or merge readiness. Merge
to `main` only after owner RC checklist passes (owner decision).

## Done in 0.9.0-phase8 (2026-12-19, staging, not yet pushed)

Phase 8 Skills/app adapters/learning. Details: docs/SKILLS_AND_ADAPTERS.md,
CHANGELOG 0.9.0-phase8. Versioned skill schema + validator (anti-smuggling),
4 built-in guides as data, Room v7 (skills/app_adapters), Skills UI with
quarantine review, checksum import/export (SAF + LETSDIVE_HOME/04_SKILLS),
agent-loop intent matching (usable only), DONE-trace -> DRAFT learning
(redacted, never auto-activated), adapter drift (>=8 samples, >=50% miss
=> STALE + dependent skills STALE) + revalidation, role prompt modes +
single-executor lock.

### Evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile (debug + unit test) | PASS | Gradle offline in-process |
| Unit tests | PASS | 152/152 via JUnitCore (Gradle executor BLOCKED in sandbox). New skills 10: schema/anti-smuggling, quarantine matching gate, pack checksum/tamper, encode round-trip, learner draft+redaction, drift thresholds/revalidation, stale-skill marking, role lock. First run 151/152: learner used provider Redactor (missed password=), fixed to MemoryRedactor |
| Lint | PASS | 0 errors, 9 warnings, 6 hints |
| assembleDebug | PASS | APK 13,098,816 bytes, SHA-256 039c4c2ba7dff6c7a916c724c4c49c8ec0686116e1d358c4800a38a81ccc7906 |
| APK metadata/permissions | PASS | aapt2: app.letsdive vc9 0.9.0-phase8 min26 target36; permissions unchanged |
| Device skills/drift/migration v6->v7 | NOT RUN | README step 11, Realme 15T |
| Live provider call / Actions | NOT RUN | No owner key / workflow permission |

## Done in 0.8.0-phase7 (2026-12-19, staging, not yet pushed)

Phase 7 Autonomous Project Worker MVP + owner auto-resume directive.
Details: docs/PROJECT_WORKER.md, CHANGELOG 0.8.0-phase7.

- Full §6 pipeline checkpointed in Room v6 (additive MIGRATION_5_6:
  project_work, project_events audit, project_submissions idempotency):
  intake + SAF txt/md extraction guards, research planner (provider or
  labelled offline template) + source ledger, editable versioned
  criteria, versioned work packages in LETSDIVE_HOME/projects/<slug>/,
  duplicate-safe submission (uncertain = inspect, never repeat),
  pause/resume/stall + per-project locks, result persistence,
  independent QA (NEEDS_MANUAL never auto-passed), correction loop
  max 2, evidence report. Provider-absent = explicit BLOCKED.
  Projects bottom-nav UI: create/detail/progress/QA/report.
- Auto-resume: RUNNING-interrupted only (PAUSED_BY_OWNER /
  STOPPED_BY_OWNER persist immediately, never auto-resume); triggers =
  app launch, accessibility connect, overlay FGS start,
  BOOT_COMPLETED/MY_PACKAGE_REPLACED (RECEIVE_BOOT_COMPLETED justified),
  inexact AlarmManager watchdog; grants/key/quota verified, missing
  named via caption+notification, FGS-block tap-notification fallback,
  >24 h (configurable) stale marking, active projects auto-continue.
  Force-stop honesty documented (blocks until manual launch).

### Evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile (debug + unit test) | PASS | Gradle offline in-process; 1 real error found/fixed (missing Icons.Add import) |
| Unit tests | PASS | 142 tests via JUnitCore (Gradle executor BLOCKED in sandbox). New project 14: intake guards, planner, criteria/work-package versioning, duplicate guard, QA, correction bound, stall, report, full pipeline with correction cycle, provider-absent block, manual-QA pause, uncertain inspect-only. New auto-resume 8: interrupted resumes, owner pause/stop never, stale window, missing-grant defer, uncertain inspect-only, disabled |
| Lint | PASS | 0 errors (warnings/hints minor, pre-existing classes) |
| assembleDebug | PASS | APK size/SHA in staging report to parent |
| APK metadata/permissions | PASS | aapt2: app.letsdive vc8 0.8.0-phase7 min26 target36; prior permissions + RECEIVE_BOOT_COMPLETED |
| Device project flow / boot+watchdog auto-resume / migration v5->v6 | NOT RUN | README step 10, Realme 15T |
| Live provider call | NOT RUN | No owner key |
| GitHub Actions | NOT RUN | Workflow permission still blocked |

## Done in 0.7.0-phase6 (2026-12-19, staging, not yet pushed)

Phase 6 LETSDIVE_HOME + persistent memory. Details:
docs/DATA_AND_MEMORY.md, CHANGELOG 0.7.0-phase6.

- SAF workspace picker (persisted URI permission, DocumentsContract, no
  new dependency/permission), §7.2 folder structure + seed files
  (create-only, never overwrite), live revoked/moved status.
- Room v5 additive MIGRATION_4_5: memory_entries, task_checkpoints,
  source_ledger, provider_handoffs, projects.
- Search = documented LIKE-fallback + pure token ranking (no FTS table:
  migration could not be device-verified; no cloud embeddings).
  Selective context assembly (≤8 entries, ≤2,400 chars, redacted,
  provenance-labelled) injected into every agent step prompt.
- Checkpoints before first step + after every step + final; resume after
  process death from Memory screen; episodic memory + provider handoff
  per run; provider switch preserves state.
- Secret redaction before storage/prompt/export; keys never in backup.
- Backup zip + manifest.json SHA-256 per file; restore preview verifies
  checksums, rejects traversal/unlisted/oversize, owner confirms before
  import. Export to file or LETSDIVE_HOME/10_BACKUPS.
- Memory bottom-nav: workspace, resume, backup/restore, handoff,
  search/add/correct/delete with provenance labels.

### Evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile (debug + unit test) | PASS | Gradle offline in-process; 1 real error found/fixed (entity vs domain in export) |
| Unit tests | PASS | 120 tests via JUnitCore (Gradle executor BLOCKED in sandbox). New memory 8: search ranking, context bounds/redaction, credential scrub, backup round-trip/tamper/traversal, checkpoint resume, handoff, layout. Initial run 116/120 — real bugs fixed (confirmed-boost matched everything; resume marker split by list-plus) |
| Lint | PASS | 0 errors, 12 warnings, 6 hints |
| assembleDebug | PASS | APK 12,869,221 bytes, SHA-256 16aee6d76e0fb6e5cbf73b94378b8b357c204c5299afe1fe8e4feb04b7a48f77 |
| APK metadata/permissions | PASS | aapt2: app.letsdive vc7 0.7.0-phase6 min26 target36; permissions unchanged (SAF needs none) |
| Device SAF/migration v4→v5/restore-clean-install | NOT RUN | README step 9, Realme 15T |
| Live provider call | NOT RUN | No owner key |
| GitHub Actions | NOT RUN | Workflow permission still blocked |

## Done in 0.6.0-agent (2026-12-19, staging, not yet pushed)

Phase 5 providers + owner device-feedback UX + reference-video targets +
full agent loop (owner directive override). Details: CHANGELOG
0.6.0-agent, docs/PROVIDER_REGISTRY.md, docs/AGENT_PROTOCOL.md.

- Provider research (official sources, 2026-12-19): OpenRouter
  `openrouter/free` VERIFIED_FREE (20 RPM / 50 RPD, no card for `:free`);
  Gemini free tier exists but exact quota unpublished => UNKNOWN
  disabled; Groq free tier exists but official table fetched was
  Developer-plan => UNKNOWN disabled. No quotas invented.
- Registry/routing/firewall/quota ledger (Room v4, MIGRATION_3_4),
  Keystore AES-GCM key storage in noBackupFilesDir, real
  OpenAI-compatible adapter (pinned host, no auth redirects, timeouts,
  transient-only retry, 429 cooldown), Provider Center UI, INTERNET +
  cleartext off. Streaming NOT RUN.
- Cursor: white pointer travels/hover/press-dip over ripple; annotation
  draw-on + glow + arrow + label chip; freehand primitive + drawPath
  API; caption bubble; teal highlight draw-on; bottom control pill
  (mic opt-in, text input, pause, red stop, draggable); labelled demo
  sequence. Clean-room, LETSDIVE identity.
- Onboarding redesigned: contrast fixed light+dark (root Surface),
  real permission cards launching Android flows, live resume refresh,
  progress, skip, shown once (gate unit-tested; launch flash fixed).
- Settings lag: LazyColumn sections, 2 s accessibility poll removed
  (resume-only), slider persistence debounced to drag-finish
  (floating icon, provider cap/reserve). No FPS claimed — not measured.
- Agent loop: Home + pill intake; observe -> model JSON action ->
  validate/repair-once -> cursor/caption -> AutomationEngine execute ->
  re-observe; step limit default 30; loop/stall detection;
  pause/resume/stop (pill/notification/Home); review card
  Approve/Edit/Stop only for send/post/submit/payment/delete;
  no-key honest state, demo still available.

### Evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile (debug + unit test) | PASS | Gradle offline in-process build |
| Unit tests | PASS | 106 tests via JUnitCore (Gradle test executor BLOCKED in sandbox; CI runs testDebugUnitTest). New: provider 19, agent loop/protocol 10, cursor/freehand/onboarding 6 |
| Lint | PASS | 0 errors, 9 warnings (1 pre-existing ObsoleteSdkInt; rest minor) |
| assembleDebug | PASS | APK 12,846,302 bytes, SHA-256 df36a2a1d48fd687826f4a1e8b21c254062650600b0e4265471cc401a6284397 |
| APK metadata/permissions | PASS | aapt2: app.letsdive vc6 0.6.0-agent min26 target36; permissions prior set + INTERNET + AndroidX signature |
| Live provider call | NOT RUN | No owner key (never requested in chat) |
| Device re-test (cursor/pill/onboarding/agent, Realme 15T) | NOT RUN | README step 8 procedure |
| Room migration v3->v4 on device | NOT RUN | Additive migration, compile-verified only |
| GitHub Actions | NOT RUN | Workflow push still blocked (App lacks workflows permission) |


## Done in Phase 4 (2026-12-19, staging, not yet pushed)

- MediaProjection with modern lifecycle (targetSdk 36): education
  dialog before Android's per-session consent (single-use token, owner
  chooses share scope), `mediaProjection` foreground service started
  before projection use, callback registered before
  `createVirtualDisplay`, single VirtualDisplay + ImageReader(2),
  captured-content resize handling, `onStop` ⇒ EXPIRED (fresh consent
  required, never silent restart), ongoing notification with Stop plus
  in-app Stop. Explicit start/stop UI; visible state at all times;
  no hidden or idle capture.
- Selective capture: on-demand single frame; adaptive sampling
  controller (idle 0 fps, CHANGING 2 / UNCERTAIN 8 capped at 10,
  sufficient semantics halve, BLOCKED 0), bounded frame queue (2,
  drop-counted), idle/over-rate frames dropped unread, downscale to
  720px max dimension for analysis.
- Accessibility-first / vision-fallback policy (pure, tested): resolved
  semantic target ⇒ SEMANTIC (no screenshot); ambiguous/missing/
  PARTIAL/UNSUPPORTED ⇒ VISION_FALLBACK with reason; no snapshot ⇒
  BLOCKED. Route + reason shown in-app.
- Frames in memory only by default; explicit save of one frame to
  app-private `files/captures/` with delete, refused when a password
  field is present or no snapshot exists to check. No INTERNET
  permission added; no provider upload exists in this phase.
- Latency instrumentation from real operations only:
  `time_to_first_local_feedback`, `observation_latency`,
  `capture_cost`, `action_dispatch_verify` (self-test steps),
  `screenshot_count`; bounded Room samples (200/metric), P50/P95/mean
  diagnostics screen with honest empty states and clear control.
  No FPS claims.
- Validated screen-pattern cache: pure logic + Room (signature =
  package+window+selector keys; exact context match, 10-min TTL,
  package/window change invalidation). Stores selector keys/bounds
  only — never screen text or frames.
- OCR: ML Kit on-device evaluated — artifacts absent from the offline
  toolchain and bundled-model APK growth; **not added, not faked**.
  `OcrPort`/`UnavailableOcr` seam, labelled NOT RUN in-app and docs.
- Room schema v3, additive `MIGRATION_2_3`. Version 0.4.0-phase4
  (versionCode 4). New permission only
  `FOREGROUND_SERVICE_MEDIA_PROJECTION`, justified in
  ANDROID_PERMISSIONS.md; still no INTERNET.

### Phase 4 evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile (main + unit tests) | PASS | `compileDebugUnitTestKotlin` BUILD SUCCESSFUL (2 pre-existing deprecation warnings) |
| Unit tests (77) | PASS | Direct JUnitCore: `OK (77 tests)` — 63 prior + 14 new observation. One initial failure was a wrong test expectation (324×720 is correct for 720 max-dimension), fixed in the test, 76/77 → 77/77 |
| `testDebugUnitTest` via Gradle executor | BLOCKED (sandbox) | Same localhost-TCP worker limitation as Phases 1-3; CI runs it normally |
| Lint | PASS | `lintDebug` BUILD SUCCESSFUL; 0 errors, 1 pre-existing warning (ObsoleteSdkInt). 2 new UseKtx warnings found and fixed |
| Debug APK | PASS | `assembleDebug` BUILD SUCCESSFUL; size/hash recorded in the staging report to parent (APK is a build output, excluded from VCS) |
| APK metadata/permissions | PASS | aapt2: `app.letsdive`, versionCode 4, `0.4.0-phase4`, minSdk 26, targetSdk 36; permissions = prior set + `FOREGROUND_SERVICE_MEDIA_PROJECTION` + AndroidX signature. No INTERNET |
| Room migration v2→v3 on device | NOT RUN | Additive SQL reviewed; needs owner upgrade install |
| Capture consent/session/save-refusal on Realme 15T | NOT RUN | Owner procedure in README step 7 |
| OCR | NOT RUN | Not bundled (see above); port seam only |
| GitHub Actions run | NOT RUN | Workflow push still blocked (403, App lacks workflows permission) |


## Done in Phase 3 (2026-12-19, staging, not yet pushed)

- AccessibilityService, clean-room, minimal config (window state/content
  events only, retrieve-window-content, flagReportViewIds,
  flagRetrieveInteractiveWindows for keyboard detection; no touch
  exploration, key filtering, include-not-important-views or screenshot
  capability). Honest disclosure in Android Settings description and
  in-app before the `ACTION_ACCESSIBILITY_SETTINGS` handoff; live
  enabled-state detection (Android enabled-services list + connection
  state, re-checked on resume and every 2 s in Settings); revocation
  stops automation and is reported honestly.
- Semantic node snapshots (text/description/class/bounds/clickable/
  editable/enabled/focused/view-id), package/window context, keyboard
  visibility, 150 ms debounced event invalidation (event payloads never
  read), bounded tree (400 nodes/depth 40, truncation reported),
  capability detection SUPPORTED/PARTIAL/UNSUPPORTED.
- Password contents dropped at capture, never displayed/stored/
  journalled; password fields never acted on (engine + executor checks).
- Automation engine over testable ports: selector policy
  (view-id > description > text/class > fresh coordinates), ambiguity
  refusal, tap/long-press/swipe/scroll/set-text via semantic actions
  with bounds-validated gesture fallback, existing state machine +
  RiskClassifier (medium confirms by default, high manual-only unless
  explicitly opted into point-of-action confirmation) + IdempotencyGuard
  (uncertain ⇒ inspect, never blind retry), postcondition verification
  on re-observed screens (dispatch != success).
- Redacted action journal in Room: schema v2 with additive
  `MIGRATION_1_2`, intent persisted before execution, transitions and
  verification recorded; history survives process death by construction.
- Full Autopilot readiness checklist (live overlay/accessibility/
  notification/zero-spend/silent states + last-verified time),
  read-only inspect-current-screen, action journal viewer, and a
  controlled self-test inside LETSDIVE's own UI (tap + set-text +
  medium-risk confirmation step) through the real engine.
- Version bumped to versionCode 3 / `0.3.0-phase3`.

### Phase 3 evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile (main + unit tests) | PASS | `compileDebugUnitTestKotlin` BUILD SUCCESSFUL (2 deprecation warnings: `AccessibilityNodeInfo.obtain`, pre-existing `Icons.Filled.List`) |
| Unit tests (63) | PASS | Direct JUnitCore run: `OK (63 tests)` — 45 prior + 18 new (selector/ambiguity/redaction/capability, engine risk gating/uncertain/journal). One initial failure found/fixed in the new password-target test setup (62/63 → 63/63) |
| `testDebugUnitTest` via Gradle executor | BLOCKED (sandbox) | Same localhost-TCP worker limitation as Phases 1-2; CI runs it normally |
| Lint | PASS | `lintDebug` BUILD SUCCESSFUL; 0 errors, 1 warning (pre-existing ObsoleteSdkInt on `mipmap-anydpi-v26`; one new ModifierParameter warning found and fixed) |
| Debug APK | PASS | `assembleDebug` BUILD SUCCESSFUL; 12,516,580 bytes, SHA-256 `69c8858e131236085331076e1fa387c638ead01e4ae7f99ae7e3cf00928afa1b` |
| APK metadata | PASS | aapt2: `app.letsdive`, versionCode 3, `0.3.0-phase3`, minSdk 26, targetSdk 36 |
| APK permissions/services | PASS | Permissions unchanged (SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE, FOREGROUND_SERVICE_SPECIAL_USE, POST_NOTIFICATIONS + AndroidX signature). No INTERNET. Accessibility service present in manifest dump: exported, `BIND_ACCESSIBILITY_SERVICE`, meta-data config resource |
| Room migration v1→v2 on device | NOT RUN | Additive SQL reviewed; needs owner upgrade install (README step 6) |
| Self-test / inspect / revocation on Realme 15T | NOT RUN | Owner procedure in README step 6 |
| Cross-app automation in ordinary apps | NOT RUN | Implemented behind the same engine; explicitly not claimed proven until device pass |
| GitHub Actions run | NOT RUN | Workflow push still blocked (403, App lacks workflows permission) |


## Done in Phase 2 (2026-12-19, staging, not yet pushed)

- Permission education + Android Settings handoff
  (`ACTION_MANAGE_OVERLAY_PERMISSION`), live grant-state checks on
  start/resume and a 3-second watch while visible; denial/revocation
  leaves the main app fully usable and stops the overlay service.
- Foreground service (`specialUse` type + subtype property for
  targetSdk 36) with ongoing notification (Pause/Resume, Stop).
- Tiny brand icon (~48 dp default, 40-64 dp setting): draggable,
  edge docking on release with settle animation (instant under reduced
  motion), position persisted as edge + y-fraction in DataStore and
  restored after rotation/restart, opacity 35-100%, paused marker.
- Compact control surface (not a dashboard): live task status from
  Room, Pause/Resume, Open app, Collapse, Test cursor, Stop.
- Separate non-touchable cursor window: tap pulse, swipe trail,
  long-press ring, target highlight, annotation primitives; visible
  only while playing, fades idle, reduced-motion shortened/static.
  Driven only by the labelled in-app demo ("DEMO" tag drawn on the
  overlay) — no Accessibility/MediaProjection, no phone control claimed.
- Settings: floating enable/pause, icon size/opacity sliders, cursor
  toggle, demo buttons, global stop.
- Pure overlay logic (`core/overlay`) with 10 new JVM unit tests:
  docking, clamping, restore sanitising, drag slop, surface state
  machine, cursor timing/visibility.
- Docs: `docs/ANDROID_PERMISSIONS.md` (every permission justified),
  `docs/REFERENCE_REPOS.md` (Step D: Freedive MIT concepts only,
  clean-room, no copied code; CellClaw 404, no reliance), README
  device-test procedure, ARCHITECTURE/CHANGELOG updated.
- Version bumped to versionCode 2 / `0.2.0-phase2`.

### Phase 2 evidence (local staging, 2026-12-19)

| Check | Result | Evidence |
|---|---|---|
| Compile (main + unit tests) | PASS | `compileDebugKotlin` + `compileDebugUnitTestKotlin` BUILD SUCCESSFUL (one real error found/fixed: `quadTo`) |
| Unit tests (45) | PASS | Direct JUnitCore run: `OK (45 tests)` — 35 Phase 1 + 10 new overlay |
| `testDebugUnitTest` via Gradle executor | BLOCKED (sandbox) | Same localhost-TCP worker limitation as Phase 1; CI runs it normally |
| Lint | PASS | `lintDebug` BUILD SUCCESSFUL; 0 errors, 1 warning (pre-existing ObsoleteSdkInt on `mipmap-anydpi-v26`). 6 new warnings found and fixed (DrawAllocation x4, UseKtx, SetTextI18n) |
| Debug APK | PASS | `assembleDebug` BUILD SUCCESSFUL; 12,383,395 bytes, SHA-256 `d5106befda9aca0ebbd3831ef91c9ee02e1a5a3d5585a5d5ea6ed0d2a19cef8a` |
| APK metadata | PASS | aapt2: `app.letsdive`, versionCode 2, `0.2.0-phase2`, minSdk 26, targetSdk 36 |
| APK permissions | PASS | Exactly: `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` + AndroidX signature permission. No INTERNET/accessibility/capture. Justified in ANDROID_PERMISSIONS.md |
| Overlay/cursor on Realme 15T | NOT RUN | Owner procedure in README step 5; frame pacing/main-thread cost unmeasured until then (Phase 2 exit criterion partially open) |
| GitHub Actions run | NOT RUN | Workflow push still blocked (403, App lacks workflows permission); owner adds via web UI |


## Done in this milestone

- Original logo (3 concepts evaluated, route/dive mark chosen), SVG
  sources, adaptive + monochrome launcher icons, `docs/BRAND_GUIDE.md`.
- Design tokens: light/dark color schemes, type scale, spacing, motion
  tokens with reduced-motion setting.
- Onboarding with permission education; requests no permissions.
- Home composer with SAF document-picker attachments (inventory only:
  name/type/size, persistable URI permission, contents not inspected).
- Tasks list/search/detail backed by Room; pause/resume/delete with
  confirmation; empty/loading/error/no-match states.
- Settings: theme (System/Light/Dark), Zero-Spend ON default with
  confirmation to disable, Silent mode default, reduced motion, honest
  future-phase categories.
- Core logic (pure Kotlin): Zero-Spend Firewall, risk classifier,
  automation state machine, project-worker state machine, idempotency
  guard, attachment codec.
- Lean GitHub Actions workflow (manual + main/feature/muse pushes,
  JDK 17, Gradle cache, tests + lint + assembleDebug, APK artifact,
  7-day retention, cancel-in-progress, $0 spending-limit caution).
- Docs: README, PROJECT_RULES, ARCHITECTURE, UI_UX_SPEC, BRAND_GUIDE,
  SECURITY_MODEL, TEST_PLAN, REPOSITORY_RECONNAISSANCE, ROADMAP (verbatim),
  CHANGELOG, this file.

## Evidence (local staging, 2026-12-19)

Toolchain installed under staging only (nothing system-wide):
Temurin JDK 17.0.21.1+2 (SHA-256 verified against Adoptium),
Gradle 8.13 (SHA-256 verified against services.gradle.org),
Android SDK platform 36 + build-tools 35.0.0 + platform-tools from
official dl.google.com zips. AGP 8.13.2 / Kotlin 2.2.21 /
Compose BOM 2025.12.01 / compileSdk 36 / targetSdk 36 / minSdk 26
(rationale in `docs/ARCHITECTURE.md`).

Sandbox note: this environment intercepts TCP from Java processes, so
Gradle could not reach Google Maven/Maven Central or its own daemon.
Workarounds used **locally only** (not in project files): in-process
Gradle execution, and a file Maven repository populated by curl from the
official registries, consumed offline via a local init script. CI and
normal machines need none of this.

| Check | Result | Evidence |
|---|---|---|
| Main + unit-test Kotlin compile (incl. KSP/Room, Compose) | PASS | `compileDebugUnitTestKotlin` BUILD SUCCESSFUL |
| Unit tests (35) | PASS | Direct JUnitCore run of the Gradle-compiled test classes: `OK (35 tests)`. One real bug found and fixed first (attachment codec newline handling; initially 34/35). |
| `testDebugUnitTest` via Gradle executor | BLOCKED (sandbox) | Gradle Test Executor worker cannot connect back over localhost TCP in this sandbox (`resultProcessor is null` / worker exit 1). Tests themselves pass as above; CI runs the Gradle task normally. |
| Lint | PASS | `lintDebug` BUILD SUCCESSFUL; 0 errors, 1 warning (ObsoleteSdkInt on `mipmap-anydpi-v26`, which is required for adaptive icons — merging it breaks resource linking, verified) |
| Debug APK | PASS | `assembleDebug` BUILD SUCCESSFUL; `app-debug.apk` (size/hash below) |
| APK metadata | PASS | aapt2: package `app.letsdive`, versionCode 1, versionName `0.1.0-phase1`, minSdk 26, targetSdk 36, compileSdk 36, label LETSDIVE |
| APK permissions | PASS | Only the AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; no INTERNET, overlay, accessibility or capture permission |
| GitHub Actions run | NOT RUN | Workflow committed in staging; runs after push, owner-triggered/verified |
| Realme 15T install/device test | NOT RUN | Owner procedure in README; device Android version/RAM still to confirm |
| TalkBack / large-font / visual inspection on device | NOT RUN | Semantics implemented; needs device pass |
| Malware/dependency scan | NOT RUN | Not scanned — not claimed clean (see SECURITY_MODEL) |

APK: `app/build/outputs/apk/debug/app-debug.apk`, 12,767,780 bytes,
SHA-256 `9aa91caa624550b73cfecf978dcde34369eae1722d1c9c12c55820f1790ec0bb`
(local staging build; CI rebuild will differ in hash). The APK is a
build output, excluded from version control.

## Known limitations

- Tasks are stored, not executed by the Project Worker yet. No
  provider, voice or workspace browser in this build. Screen capture
  exists but frames go nowhere yet (no model sees them until Phase 5)
  and device capture is not yet proven. The cursor is demo-driven only
  and labelled as such. Accessibility automation exists but cross-app
  control is not yet device-proven.
- `applicationId` `app.letsdive` is a placeholder pending final store
  identity confirmation.
- Attachment contents are inventoried, not inspected/scanned.
- Gradle wrapper jar is binary and cannot travel through a text snapshot
  push; CI regenerates it if absent (documented in ARCHITECTURE.md).
- Release signing/minification not configured (Phase 9).

## Next concrete step

Push Phase 4 to `muse/phase-0-1-shell` after review; owner installs on
the Realme 15T and runs README steps 6-7 (Accessibility self-test, then
capture consent/decline/stop/save-refusal/diagnostics). Then Prompt
Phase 5 (provider registry + Zero-Spend) only after device gates are
honestly assessed.

## Phase 12 Skills B-H (2026-12-19, staging)

Manifest v2 JSON + CRITICAL + risk recalculation; intent/auto-selection/multi-skill DAG/recorded switching; Room v9 activity events + persistent todo + invocations; Activity screen; ZIP + GitHub import quarantine; 82 built-in skills; declarative plugins; Demos A-H as automated tests. Evidence: compile PASS, 282/282 JUnitCore tests, lint/APK in final report. Device/live GitHub fetch NOT RUN.
