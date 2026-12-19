# Changelog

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
