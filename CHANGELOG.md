## 2.0.0 (versionCode 22) — Glass, command mode, task-complete call

- **Task-complete call**: when a task finishes (or honestly cannot),
  LETSDIVE rings like an incoming call — full-screen where Android
  allows the full-screen intent, heads-up/silent banner otherwise.
  Answer to talk about what it did and didn't do, grounded in the
  real task summary, steps and journal (nothing invented);
  conversation uses Deepgram voice when connected with on-device
  fallback and barge-in, typing always works. Decline, or Snooze
  5 minutes. Settings: call popup on/off, and Quiet mode = silent
  banner (default) or ring silently until you Answer. Owner
  stop/pause never rings.
- **Intelligent command mode**: commands route on the phone first —
  stop/pause/resume/progress and clear open/search/play shapes act
  instantly with no AI wait; corrections amend the running task;
  only open-ended work waits for a model. Local routing time is
  measured and shown; pill and Home show command-mode state.
  Snapshot reuse only inside a 400 ms freshness window with no
  screen change or action since — stale screens are re-read.
- **Frosted-glass UI + spring motion**: translucent glass over a
  static colour mesh (real blur behind overlay windows on
  Android 12+), white primary buttons, one teal live accent,
  direction-aware transitions, reduced-motion support, static
  fallback for low-RAM / older Android / blur-disabled. Simple
  words, 48dp targets, computed AA contrast.
- **Shortcut arc**: tap the pill mode word — Ask screen / Talk /
  Type / Progress / Hide fan out with a staggered spring, driven
  by one tested core shortcut model.
- **Steadier core**: snapshot generation/revision stamps with
  stale-action refusal, Stop takeover epoch invalidating queued
  taps, confidence target resolution (English/Hindi/Hinglish
  aliases, ambiguous = ask, covered = refuse/re-aim), settle
  policies, batch actions that re-ground every step, steering
  states with withdraw, saved-tasks/trial-skill/key-rotation/
  token-accounting models with unit tests.
- **Phone check + Used today**: live-probe self-check rows and a
  real on-phone usage ledger (reported vs estimated labelled, no
  invented cost, no limiter).
- **4 seeing routes, auto-switching**: accessibility tree normally;
  live vision on the background virtual screen switches on by itself
  when a step needs a real look, then back to the tree — repeatable,
  no manual screen sharing, no interruption. Optional Shizuku helper
  powers the virtual screen and display-targeted input; unavailable
  routes fall back plainly. Auto fallback + retry across provider,
  model role, voice, seeing route and tap method.
- **Mic tap-once**: one listening session stays open for the whole
  command; the repeated mic-opening beep (recognizer restart per
  utterance) is fixed with beep suppression and idle backoff.
- **Permissions checklist**: guided, live-detected, deep-linked,
  least-privilege (overlay, accessibility, mic, notifications,
  per-session capture, full-screen call, optional default assistant /
  battery / helper), graceful refusal on every row.
- **Repository presentation**: fresh glass-design banner, poster,
  logo, architecture diagram, demo storyboard and animated demo GIF
  (all labelled illustrations, no fake screenshots); README expanded
  with seeing-routes/modes/permissions tables and honest NOT RUN list.
- Everything from v1.7.0 stays: seamless tap ladder, No-Cursor /
  Cursor modes, optional Shizuku helper (off by default), model
  team, Deepgram Quiet/Voice, no request limiter, zero-spend.

## 1.7.0 (versionCode 21) — Seamless taps, calm new look, optional helper

- **Tap fixing**: icon-only buttons (like YouTube's top-right Search)
  are found and tapped reliably — own click, centre tap, offset tap,
  optional helper tap, then vision. A failed tap is never repeated
  the same way, and success is verified on the real screen.
- **Quiet Obsidian look**: calm near-black design, white primary
  buttons, one teal accent for live state, hairline borders, simple
  words on every screen. Smoother scrolling (lazy lists) and faster
  first launch (no heavy work while drawing).
- **Two control modes**: No cursor (default, seamless; bubble +
  ripple, drawing only when explaining) and Cursor (travels to each
  target). Settings toggle, pill shows the mode, choice remembered.
  A failed no-cursor step borrows the cursor for one retry, then
  switches back by itself.
- **Optional Shizuku helper** (off by default): fixed tap/swipe/hold/
  key/screenshot/app-launch primitives only — no commands, no text
  typing, never on password/code/security screens. Step-by-step
  wireless-debugging setup in Settings; without it everything works
  as before. Shizuku-API is MIT (see NOTICE).

## 1.6.0 (versionCode 20) — Faster, smarter, beautiful new look

- **Black-gradient look** across app, pill and bubble; dark by default,
  light still selectable.
- **Model team**: enter any API key and LETSDIVE fetches its models,
  auto-chooses the best reasoning + vision pair (tested before
  switching) and syncs them on one task; a role that stops is
  replaced mid-step from the same checkpoint.
- **Deepgram voice section**: streaming listening with live words,
  natural sentence-streamed spoken replies in Voice mode, barge-in,
  plain usage counters; credit/network failure falls back to
  on-device voice automatically. Quiet mode (default) is silent.
- **Quiet/Voice toggle** in Settings and Provider Center, remembered.
- **Speed**: deterministic Hinglish fast matching, screen-tree reuse,
  millisecond latency budgets, per-step timings in Activity History.
- Steering while working, needs-you state and ask-about-screen via
  the pill composer.

### Also in 1.6.0 — no app request limiter

- **Removed the request limiter completely** (owner directive): the
  Provider Center daily-limit card, slider and setting are gone, and
  no LETSDIVE-side counting rests, skips or deprioritises a provider
  any more — not the local daily cap/reserve, not published free
  requests/day, not learned per-day numbers, not a quota budget.
  A task uses as many requests as it needs.
- Provider-imposed limits are unchanged and still respected:
  per-key RPM auto-learn + sliding-window self-throttle, 429
  cooldown/Retry-After, fallback switching, and unlimited
  wait-and-resume when providers themselves rate-limit.
- Learned per-day limits may still show as plain information in
  Provider Center; they never gate routing. Zero-spend unchanged.
- Legacy limiter settings in older installs are ignored on read;
  updates install in place, data preserved.

## 1.5.1 (versionCode 19) — RPM self-throttling + unlimited reconnect

- **Learns your key's real limit automatically.** On Test/connect and
  on every response, LETSDIVE reads the provider's own rate-limit
  headers (`x-ratelimit-*`, Anthropic `anthropic-ratelimit-*`,
  `Retry-After`) and learns that key's requests-per-minute / per-day
  limit and reset time. Nothing is invented when a provider sends no
  headers; the catalogue's published RPM seeds the limiter until then.
  Learned limits persist (Room v11, additive) and show in Provider
  Center in plain words.
- **Works inside the RPM limit.** A per-provider sliding window
  acquires a permit before each model call; when the window is full
  LETSDIVE waits for a slot (bubble: "Waiting for Gemini limit,
  resumes in 12s") instead of firing and eating a 429. A route with
  a free slot is preferred over a throttled one.
- **Unlimited reconnect.** On 429 it honours Retry-After/cooldown and
  switches to the next fallback provider. If every route is cooling
  down or daily-exhausted, it waits until the earliest reset and
  retries the whole chain — unlimited rounds, never giving up after
  5 or 10 — until the limit restores, you press Stop/Pause, or a
  permanent error (bad key, refusal, safety) ends it. Waits have a
  floor, jitter and a recheck cap: reconnecting, never retry-storming.
  Daily limits wait for the known reset (or recheck periodically).
  Task, todo and checkpoint are preserved across every wait.
- Zero-spend unchanged: waiting never pays, trial/paid routes never
  auto-join, refusals are never bypassed by switching or waiting.

## 1.5.0 (versionCode 18) — First stable release

- Professional repository: README fully rewritten (banner, poster,
  architecture diagram, honest limitations), MIT LICENSE, CONTRIBUTING,
  SECURITY, CODE_OF_CONDUCT, issue/PR templates, release notes.
- Deep audit fix cycles: false "no internet permission" privacy copy
  corrected in accessibility/capture education; dead Settings switches
  wired for real ("Pause everything" pauses the agent, "Talking bubble"
  and "Show action cursor" gate captions/cursor during tasks); stale
  voice-reply/speaking/version copy removed; dead local-engine Stop
  button removed; skill Delete and custom-provider Remove now confirm;
  editing an approved/built-in skill returns it to draft for review.
- UI: all design-system buttons meet 48dp touch targets; gradient teal
  darkened so white button text passes contrast (~5.0:1); onboarding
  and loading respect status-bar/cutout/nav insets; task-list entrance
  animation capped; Back chip announces its real destination.
- Manifest: stale comments and the unused TTS query removed; privacy
  comment now matches actual vision-provider behaviour.
- Security cycle: review card now stamps a per-action owner approval
  the model cannot forge; vision/FastPath/coordinate taps go through
  the same review gate and are classified by the real node under the
  point; confirmation policy catches consent/consent-like labels and
  message-submit; screen/history/skill/attachment/memory content is
  fenced as untrusted data in prompts; vision frames require a fresh
  non-password snapshot before and after capture and are never served
  from a stale cache; FastPath only types into positively-identified
  search fields and never taps sponsored results; bounded reads for
  skill archives/GitHub/picker; import gate wired (rejected packs save
  nothing, imported ids cannot overwrite built-ins, always
  quarantined); restored memory is unconfirmed; data wipe also clears
  custom providers, routing prefs, project files, cache and all URI
  grants; notifications hidden on the lock screen; custom-provider
  URLs reject userinfo/private hosts and support non-default ports;
  provider test results are bound to the exact fields tested.
- Reliability cycle: no-op taps no longer verify as success; voice
  partials block dispatch while still speaking; provider-switch
  collector is run-scoped; agent runs off the UI thread; pause/resume
  can no longer resurrect a stopped checkpoint; uncertain-submission
  auto-resume now notifies instead of acting; gesture dispatch has a
  timeout; session rotation fixed; Room schema export enabled.
- Evidence: see RELEASE_NOTES_v1.5.0.md and the v1.5.0 audit report.
  Device/live behaviour NOT RUN at release preparation.

## 1.4.2-phase13 (versionCode 17) — Stable signing, updates fixed

- Root cause of "conflicting, can't update": ephemeral debug
  certificate changed per build (verified fingerprints differed
  1.1/1.2/1.3/1.4). Now ONE persistent keystore signs debug AND
  release forever (cert SHA-256 c7e67f52de31d140e6030d96dd2a9bc43e06
  ba8ddfe2de9c330cd75175d286f8); keystore/passwords outside git,
  release build fails without them. One-time uninstall of the old
  conflicting build required (Android rule); every future update
  installs over the top, data kept. See docs/SIGNING.md.
- Evidence: 339/339 unit tests, lint 0 errors, two consecutive
  rebuilds identical cert + APK hash. Device NOT RUN.

## 1.4.2-phase13 — Clickable provider URLs

- Every provider URL is now tappable and opens in Chrome (default
  browser fallback, plain message if no browser): "Get a key"
  console links on all cards (usable, registry-only, local), Docs /
  Pricing / console links in Details, custom provider endpoint, and
  the typed base URL in the add-provider form. Underlined link
  colour, external arrow, 48dp touch target, screen-reader label.
  Https-only validation; placeholder/credential/http URLs never
  become links.
- Evidence: unit tests incl. ExternalLinkTest. Device NOT RUN.

## 1.4.1-phase13 — Usable-model fetch for custom providers

- Custom provider form: enter base URL + key, tap Detect & fetch
  models. Kind auto-detected (OpenAI/Anthropic-compatible), model
  list fetched from the entered host only, and ONLY models usable in
  the LETSDIVE workflow are shown (chat/text; vision/tools/JSON
  preferred, auto-picked best preselected). Embedding, rerank,
  speech, image/video, moderation, realtime and deprecated models
  are hidden with an honest count. Manual model entry only when
  fetching fails, with the plain reason. URL/key edits invalidate
  list/selection/test. Test selected model green before Save.
- Built-in providers deliberately do not fetch /models: catalogue
  models are already curated usable/free-verified (zero-spend).
- Evidence: 333/333 unit tests. Device/live fetch NOT RUN.

## 1.3.0-phase12 — Skills B-H

Manifest v2, auto/multi-skill planning, Activity History, persistent todo, ZIP/GitHub import with quarantine, 82 built-in skills, declarative plugins, recorded skill/provider switching. 282 unit tests.

# Changelog

## 1.2.0-phase11 — Owner-feedback fixes (2026-12-19)

- GLASS GLITCH FIXED: elevation shadow showed through translucent fill
  as an inner rectangle; glass is now border + fill only, opaque M3
  cards flattened. Cheap animated gradient mesh + grain.
- INSETS/IMMERSIVE: system nav bar hidden in-app (swipe reveals),
  status bar padded, nothing clipped. Sticky big back control;
  Android back navigates inside; double-back Home exits with toast.
- PILL: bubble below cursor; drawing/highlight only when explaining;
  Stop removes pill + stops agent + screen-watching (bring back via
  Home/notification/Settings); Pause keeps pill; composer ✕,
  tap-outside scrim, rises above keyboard; one big Home
  "Start autopilot" (consent -> phone home -> pill + cursor).
- AGENT: indexed elements with centres, strict schema, verify +
  re-observe, recovery ladder with bubble explanations, NO step limit,
  deterministic open/search/play fast path (YouTube fixed), 18
  built-in skills auto-selected/switched mid-task, attachments read
  on-device (text/zip/apk-inspect; image/PDF honest), provider
  fallback bubble "Switching to X…", real step latency in Advanced.
- VOICE: speech in from pill mic + Home with live partial words,
  Speak replies toggle (off by default), Quiet/Talk/Talk-both-ways.
- SIMPLE WORDS: zero-spend UI and max-steps removed app-wide
  (mechanism invisible), jargon renamed, dev tools under Advanced.
- PROVIDERS: 51-entry catalogue, 16 chat + 8 REST adapters,
  capability chains, master fallback order with trial/research
  gates, health/circuit-breaker/dedup, tabs + manual order.
- MODES: Quiet (default) / Talk with me (talk AND do, barge-in) /
  Tell me as you work (milestone narration, never blocks action).
- ON-PHONE AI (optional, off by default): cloud/hybrid/local-only,
  model manager with verified-download gate (honestly disabled
  until a model is verified), learning-from-work feed.
- Update-in-place: same package/debug signing, versionCode 12,
  additive settings only. Evidence: 258/258 tests, lint 0 errors,
  APK sha256 73f76b13. Device re-test NOT RUN — README steps 14-15.

## 1.1.0-phase10 — Glass aurora redesign + owner-feedback fixes (2026-12-19)

- CRASH FIXED: Save Key crashed every time — Keystore randomized-
  encryption forbids caller IVs; SecretCrypto now uses cipher-generated
  IV. Save is validation-first, IO-thread, never throws.
- STOP FIXED: pill Stop cancels the agent job, completes pending
  review, clears bubble/pill state synchronously; idle stop settles
  instantly. Settings stop control reflects live service state.
- TASKS FIXED: Room v8 reason/result, RUNNING status, create-and-run
  wired to the record, pill submissions create records, plain reason +
  one-tap fix, detail scrollable with attachments.
- Overlay: floating icon + white popup REMOVED. Compact glass pill
  (status dot, gradient Ask, mic, pause, stop), draggable, position
  remembered. Ask composer: write + attach any file + send. AI speech
  is a talking bubble attached to the cursor (flips at edges).
- Providers: one minimal glass card per provider (name, model dot,
  key box, Test -> Connected, Save), human quota line + bar, details
  behind expandable.
- App-wide: one aurora gradient (indigo->violet->teal), frosted glass
  cards, floating glass pill nav (Home/Tasks/Memory/Settings),
  staggered entrances, minimal plain copy everywhere. Memory shows
  auto-learned entries + "Shared with every provider".
- Docs: docs/UI_PHASE10.md (inspiration, licences, root causes).
  Device re-test NOT RUN — README step 13.

## 1.0.0-rc1 — Phase 9 security hardening, performance, release readiness (2026-12-19)

- Manifest audit: all 7 permissions justified, exported components
  reviewed (launcher, accessibility under BIND_ACCESSIBILITY_SERVICE,
  boot receiver for protected broadcasts). Cloud backup/device transfer
  DISABLED (`allowBackup=false`, extraction rules exclude everything) —
  memory/journal never leave the phone silently.
- Secret scan of source/docs/gradle: 0 hits; no Log/println in main
  sources; keystore files gitignored; provider-id filename validation.
- Unsafe-file guard: executable/script + double extensions, MIME
  spoofing, traversal/absolute archive paths, duplicate zip entries and
  oversize rejected in backup restore + attachment intake; bounded
  reads everywhere (zip bomb cannot OOM): backup, skill import,
  extraction, provider response.
- Privacy: Settings Danger zone one-confirm wipe (Room, keys, settings,
  workspace pointer + permission, captures; LETSDIVE_HOME files kept).
  Battery guidance opens Android settings only (no exemption permission).
- Performance: StrictMode log-only in debug; overlay invalidates only
  while animating (verified in code); no FPS claimed (not measured).
- Release: R8 minify + resource shrink; signing only via owner
  keystore.properties (docs/RELEASE.md), unsigned otherwise — never
  faked. SBOM + audit + consolidated RC checklist documented.
- Evidence: see docs/IMPLEMENTATION_STATUS.md Phase 9. Device regression,
  live provider, CVE scan NOT RUN.

## 0.9.0-phase8 — Skills, app adapters and learning (2026-12-19)

- Versioned skill schema (id/version/triggers/preconditions/steps/
  selector strategy/risk/verification/failure recovery/provenance/trust);
  skills are guidance DATA injected into the agent prompt, never code —
  every step still observed/verified. Validator rejects bad schema and
  smuggled shell/URL/credential content.
- 4 built-in guides as data: open-app-and-search, compose-and-review-send
  (HIGH, review card), settings-toggle, file-attach. Room v7 additive
  MIGRATION_6_7 (skills, app_adapters).
- Skills bottom-nav destination: review/quarantine UI (approve/reject/
  edit-version-bump/disable/delete), import pack (SHA-256 checksum,
  tamper rejected, always QUARANTINED until owner approves), export pack
  via SAF or LETSDIVE_HOME/04_SKILLS.
- Agent loop skill matching (intent -> usable skill only; quarantined/
  draft/stale/disabled never injected). Learning: DONE traces distilled
  (redacted) into DRAFT proposals, never auto-activated.
- App adapter registry with selector hit/miss drift detection
  (>=8 samples, >=50% miss => STALE adapter + dependent skills STALE),
  owner revalidation flow. Planner/researcher/executor/reviewer/recovery
  prompt modes + single-executor RoleLock.
- Evidence: compile PASS, 152/152 tests PASS (10 new skill tests; first
  run 151/152 exposed learner redaction gap, fixed via MemoryRedactor),
  lint 0 errors/9 warnings/6 hints, assembleDebug PASS.
  Device/migration/live NOT RUN.

## 0.8.0-phase7 — Autonomous Project Worker + auto-resume (2026-12-19)

- Projects bottom-nav destination: assignment intake (goal/context/SAF
  attachments; txt/md extracted with 2 MB + 60k-char guards and redaction,
  other types inventoried UNINSPECTED with reason, duplicates flagged),
  research question planner (provider-driven, labelled OFFLINE_TEMPLATE
  fallback), source-ledger integration, editable versioned acceptance
  criteria, versioned work packages in LETSDIVE_HOME/projects/<slug>/
  (app-private labelled fallback), duplicate-safe submission (persisted
  idempotency keys; uncertain = inspect, never repeat), pause/resume/
  stall detection with per-project locks and checkpointed stages
  (Room v6 MIGRATION_5_6: project_work/project_events/project_submissions),
  result retrieval to workspace, independent QA (automated checks +
  NEEDS_MANUAL owner approval, never auto-passed), bounded correction
  loop (max 2), evidence report markdown in workspace + in-app.
  Provider-absent blocks honestly at submission; no fake completion.
  Execution via verified-free provider route + existing agent loop
  ("Run agent in apps"); no external-site adapter claimed.
- Auto-resume (owner directive): RUNNING-interrupted tasks resume by
  themselves — no card tap — on app launch, AccessibilityService
  connect, overlay FGS start, BOOT_COMPLETED/MY_PACKAGE_REPLACED
  (RECEIVE_BOOT_COMPLETED added, justified in ANDROID_PERMISSIONS.md)
  and an inexact 30-min AlarmManager watchdog. Owner pause/stop persists
  immediately (PAUSED_BY_OWNER/STOPPED_BY_OWNER) and never auto-resumes.
  Grants/key/quota verified first; missing items named in caption +
  notification, task stays resumable; Android 12+ background-FGS block
  falls back to high-priority "Tap to resume task" notification; tasks
  interrupted >24 h (configurable) marked STALE + notified. Active
  projects auto-continue on the same triggers. Force-stop blocks all
  auto-start until manual launch (Android rule, documented); resume then
  fires immediately.
- NOT RUN: device Project Worker flow, boot/watchdog/FGS auto-resume,
  Room v5->v6 migration on Realme 15T (README step 10), live provider
  call, Actions CI.

## 0.7.0-phase6 — LETSDIVE_HOME + persistent memory (2026-12-19)

- SAF workspace picker (persisted URI permission, DocumentsContract, no
  new dependency, no broad storage permission); full §7.2 folder
  structure + seed files created only when absent, never overwritten;
  revoked/moved folder reported honestly with re-pick path.
- Room v5 additive MIGRATION_4_5: memory_entries, task_checkpoints,
  source_ledger, provider_handoffs, projects.
- Memory search (documented LIKE-fallback + pure token ranking; no FTS
  table whose migration could not be device-verified, no cloud
  embeddings) and selective context assembly (≤8 entries, ≤2,400 chars,
  redacted, provenance-labelled) injected into every agent step prompt.
- Agent checkpoints before first step and after every step; resume after
  process death from Memory screen (bounded redacted history, re-observe
  marker); episodic memory + provider handoff generated per run;
  provider switch preserves task state by construction.
- Secret redaction before storage/prompt/export (key shapes,
  password/OTP/PIN, card-shaped digits); API keys never in memory/backup.
- Export/backup zip with manifest.json SHA-256 per file; restore preview
  verifies every checksum, rejects traversal/unlisted/oversize, applies
  nothing until owner confirms. Backup to file or LETSDIVE_HOME/10_BACKUPS.
- Memory bottom-nav destination: workspace, interrupted-task resume,
  backup/restore, handoff generation, memory search/add/correct/delete
  with provenance + confirmed/inferred labels.
- NOT RUN: device SAF/migration/restore-into-clean-install on Realme 15T
  (README step 9), live provider call, Actions CI.

## 0.6.0-agent — Providers, cursor/pill UX, end-to-end agent loop (2026-12-19)

- Phase 5: typed provider registry (OpenRouter `openrouter/free`
  VERIFIED_FREE 20 RPM/50 RPD no card; Gemini/Groq UNKNOWN-disabled,
  official sources in docs/PROVIDER_REGISTRY.md), capability/privacy/
  health routing over the Zero-Spend Firewall, Room quota ledger
  (local estimate, cap 20 + reserve 2 defaults), Keystore AES-GCM key
  storage (noBackup, masked entry, delete), real OpenAI-compatible
  adapter (pinned host, no redirects with auth, timeouts, transient-only
  bounded retry, 429 cooldown), Provider Center UI. INTERNET added,
  cleartext disabled. Streaming NOT RUN.
- Owner device feedback: white pointer cursor (outline+shadow) travels
  with easing, hovers, press-dips over the tap ripple; annotation
  draw-on with glow, arrow head and label chip; freehand drawing
  primitive + drawPath API (smoothing/resampling/taper, cursor on pen
  tip) with demo button; Settings lag fixes (LazyColumn sections, 2 s
  poll removed, slider persistence debounced to drag-finish);
  first-launch permission screen redesigned (contrast fixed in light
  and dark, real Enable cards for overlay/accessibility/notifications,
  capture explained per-session, progress, skip, shown once — gate
  logic unit-tested; onboarding flash on launch fixed).
- Reference-video targets (clean-room, LETSDIVE identity): persistent
  travelling cursor, bottom control pill (mic opt-in/silent default,
  text input, pause, red stop, draggable), caption narration bubble
  (toggleable), teal rounded-rect target highlight draw-on, status
  cards with Enable buttons, labelled demo sequence.
- Agent loop: Home + pill intake; observe -> model JSON action ->
  validate (repair-once, else safe stop) -> cursor/highlight/caption ->
  execute via AutomationEngine -> re-observe; tap/long-press/swipe/
  scroll/set-text/back/home/open-app/wait/done/fail; step limit
  (default 30), loop + stall detection, pause/resume/stop; review card
  (Approve/Edit/Stop, exact content) only for send/post/submit/
  payment/delete; no-key honest state with demo still available.
- Room v4 (quota ledger + provider health). Version 0.6.0-agent.
- NOT RUN: live provider call (needs owner key), device re-test of
  cursor/pill/onboarding/agent on Realme 15T, Actions CI.

## 0.4.0-phase4 — Screen observation + low-latency engine (2026-12-19)

- MediaProjection capture with modern lifecycle for targetSdk 36:
  education before Android's per-session consent dialog (single-use
  token, owner chooses what to share), `mediaProjection` foreground
  service with ongoing Stop notification, callback-before-VirtualDisplay,
  single VirtualDisplay/ImageReader, resize handling, system-stop ⇒
  EXPIRED with fresh consent required. Never hidden, never idle.
- Selective capture: on-demand single frame plus adaptive sampling
  (idle = 0 fps, uncertainty raises a capped rate, sufficient
  accessibility semantics halve it; bounded queue, over-rate frames
  dropped unread, downscale to 720px for analysis).
- Accessibility-first / vision-fallback decision logic: resolved
  semantic target never triggers a screenshot; partial/unsupported/
  ambiguous/missing targets justify one local frame, honestly labelled.
- Frames in memory only by default; optional explicit save of one frame
  to app-private storage with delete, refused when a password field is
  present. No INTERNET permission; nothing is uploaded to any provider.
- Latency instrumentation from real operations (local feedback,
  observation, capture cost, action dispatch→verify, screenshot count),
  persisted as bounded Room samples with P50/P95 diagnostics screen;
  empty states instead of invented numbers. No FPS claims.
- Validated screen-pattern cache (Room + pure logic): exact
  package/window/signature match, TTL, context-change invalidation.
- OCR evaluated: ML Kit not in offline toolchain / bundled-model size —
  not added, not faked; `OcrPort` seam labelled NOT RUN.
- Room schema v3 (additive migration). Version 0.4.0-phase4.
- Not device-proven yet: capture consent/session behaviour on the
  Realme 15T (README step 7). Not in this build: providers, Project
  Worker execution, LETSDIVE_HOME workspace.

## 0.3.0-phase3 — Accessibility bridge + safe basic automation (2026-12-19)

- Accessibility service with minimal config (window events only,
  retrieve-content, report-view-ids, interactive windows; no touch
  exploration, key filtering or screenshots), honest Android Settings
  disclosure, in-app education before handoff, live enabled-state
  detection, graceful revocation handling.
- Semantic node snapshots (text/description/class/bounds/flags/view-id),
  event-driven debounced invalidation, capability detection
  (SUPPORTED/PARTIAL/UNSUPPORTED — protected screens reported, not faked).
- Password contents dropped at capture, never displayed/stored/
  journalled; password fields never acted on.
- Automation engine: selector policy (view-id > description > text >
  fresh coordinates), ambiguity refusal, tap/long-press/swipe/scroll/
  set-text via semantic actions with bounds-validated gesture fallback,
  risk gating (medium confirms by default, high manual-only by default),
  idempotency with uncertain-outcome inspection, postcondition
  verification on re-observed screens.
- Redacted action journal in Room (schema v2, additive migration from
  v1) — intent persisted before execution, history survives restart.
- Full Autopilot readiness checklist with live overlay/accessibility/
  notification/zero-spend/silent states; read-only screen inspect;
  controlled in-app self-test (tap + type + medium-risk confirmation).
- Not device-proven yet: cross-app automation on the Realme 15T
  (README step 6). Not in this build: screen capture, providers,
  Project Worker execution, LETSDIVE_HOME workspace.

## 0.2.0-phase2 — Floating icon + cursor overlay (2026-12-19)

- Floating assistant foreground service (`specialUse` type for
  targetSdk 36) with ongoing notification (Pause/Resume, Stop).
- Tiny brand icon over other apps: draggable, edge docking on release,
  position persisted (edge + vertical fraction, rotation/restart-safe),
  size 40-64 dp and opacity 35-100% settings, paused marker.
- Compact control surface: live task status from Room, Pause/Resume,
  Open app, Collapse, Test cursor, Stop. Not a dashboard.
- Separate non-touchable cursor layer: tap pulse, swipe trail,
  long-press ring, target highlight, annotation primitives; visible
  only while playing, fades idle, reduced-motion respected. Driven
  only by the labelled in-app demo in this phase — no automation yet.
- Permission education before the Android "Display over other apps"
  settings handoff; live grant-state checks; denial/revocation leaves
  the app fully usable and stops the overlay service.
- Settings: floating enable/pause, icon size/opacity, cursor toggle,
  global stop. Pure overlay geometry/state/cursor logic unit-tested.
- Docs: ANDROID_PERMISSIONS.md, REFERENCE_REPOS.md (Step D clean-room
  decision: Freedive MIT concepts only, CellClaw 404/no reliance).
- Not in this build: Accessibility automation, screen capture, AI
  providers, Project Worker execution, LETSDIVE_HOME workspace.

## 0.1.0-phase1 — Phase 0/1 shell (2026-12-19)

- Repository reconnaissance completed; target confirmed as
  `curionex47-spec/letsdive-android`; baseline and feature branches created
  by the owner, `main` untouched.
- Original LETSDIVE logo (route/dive mark), adaptive + monochrome launcher
  icons, brand guide with three evaluated concepts.
- Design system: light/dark tokens, type scale, spacing, motion tokens
  with reduced-motion support.
- Onboarding with permission education (requests no permissions).
- Home task composer with document-picker attachments (inventory only).
- Tasks list/detail/search backed by Room persistence; pause/resume/delete.
- Settings: theme choice, Zero-Spend ON by default (confirmation to turn
  off), Silent mode default, reduced motion, honest future-phase states.
- Core policy logic with JVM unit tests: Zero-Spend Firewall, risk
  classification, automation + project-worker state machines, idempotency
  guard, attachment codec.
- Lean GitHub Actions workflow (manual + main/feature pushes, JDK 17,
  tests + lint + debug APK artifact, 7-day retention).
- Not in this build: overlay, Accessibility automation, screen capture,
  AI providers, Project Worker execution, LETSDIVE_HOME workspace.
