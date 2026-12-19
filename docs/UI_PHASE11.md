# Phase 11 — Owner-feedback fixes (1.2.0-phase11)

Owner tested Phase 10 on device and reported: rectangle-in-rectangle
glass glitch, header under the status bar, bottom nav behind system
buttons, bubble above the cursor, nonsense annotations, YouTube search
failing with random clicks, no voice, hated zero-spend UI and max-steps,
pill Stop not removing the pill, composer with no close sitting behind
the keyboard, tiny/clipped back button, Android back closing the app,
lag, and jargon. This phase fixes each one.

## Root causes

1. **Inner-rectangle glitch.** `GlassCard`, the nav bar and buttons
   stacked `Modifier.shadow(elevation, clip = false)` under a
   near-transparent fill (alpha 0.07). The elevation shadow is a dark
   rounded rectangle drawn behind the surface; through the translucent
   fill its inset shape showed as a second, inner rectangle. Fix: glass
   surfaces carry **no elevation shadow** (border + slightly deeper fill
   give the edge); the only shadow left is under the fully opaque
   gradient button. Second source — opaque Material `Card` surfaces in
   Projects/Skills and glass-in-glass nesting — flattened to `GlassCard`.
2. **Header/nav clipping.** `enableEdgeToEdge()` with no inset padding
   anywhere. Fix: immersive mode hides the system navigation bar always
   in-app (swipe from the bottom edge reveals it briefly,
   `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`, re-hidden on focus return);
   content pads for the status bar and, when revealed, the nav bar.
3. **YouTube search.** Every step waited on the model, the prompt had no
   element centres/types, there was no keyboard-submit action, and
   unlabelled taps were allowed. Fix: deterministic local fast path
   (open → labelled Search → type exact query → submit key → verify
   results), indexed elements with type + centre in the prompt, a
   `submit` action (IME enter, labelled-button fallback), and a hard
   refusal of unlabelled taps while labelled controls exist.
4. **Lag.** Full-screen aurora Canvas + per-card press animations +
   3 s permission polling + 650 ms cursor dwell + unpruned snapshots.
   Fix: mesh drawn once and drifted by compositor transform (no
   recomposition/redraw), dead press-scale removed, polling 10 s,
   dwell 420 ms, snapshot pruned/deduped/capped at 60, history capped,
   step latency measured and shown only when real.

## What changed

- **UI:** glass without shadows; cheap animated gradient mesh + grain;
  immersive nav bar; status-bar-safe layout; sticky 56 dp back control
  on sub-screens; Android back navigates inside the app (double-back on
  Home exits with a toast); simple words everywhere; dev tools
  (checks, screen check, "What I did", demos, timings) under
  **Advanced**. No zero-spend chips/toggles/badges anywhere — the
  free-route mechanism stays on, invisible. No max-steps UI or limit.
- **Pill:** bubble **below** the cursor (flips above only with no
  room); annotations/highlight/drawing only when explaining or asked —
  default is cursor + tiny ripple + bubble; **Stop removes the pill**,
  stops the agent and screen-watching (bring back via Home button,
  notification "Show pill", or Settings); Pause keeps the pill;
  composer has ✕, tap-outside closes without pass-through (scrim), and
  rises above the keyboard (IME insets). One big Home
  **Start autopilot** button: screen-share consent → minimize to phone
  home → pill + cursor appear, states synced.
- **Agent:** indexed elements (id, label, type, centre), strict JSON
  schema, verify + re-observe after every action, recovery ladder
  (switch strategy/skill → back → scroll) with the bubble explaining,
  **unlimited steps**, 18 built-in skills as data (YouTube search/play,
  WhatsApp review, Chrome search, Settings toggle, Gmail
  compose-review, Maps, Play Store, attach, form fill,
  scroll-read-summarize, files, calendar, translate, shopping compare,
  notifications, …) auto-selected and auto-switched mid-task by task +
  foreground app + screen labels. Attachments are read on-device:
  md/txt/json/csv text, ZIP listed + small text entries read under
  traversal/duplicate/size guards, APK inspected via PackageManager
  archive info (never installed), images honest-uninspected without a
  vision route, PDF honest. Provider fallback shows
  "Switching to X…" in the bubble (`ProviderService.switchEvents`).
- **Voice:** real speech in from the pill mic and Home (education →
  `RECORD_AUDIO` → live partial words in bubble/composer → sent as a
  task), spoken replies behind **Speak replies** (off by default),
  modes Quiet / Talk to LETSDIVE / Talk both ways. "Voice coming
  later" deleted everywhere.

## Inspiration (brief research)

- Android immersive mode + edge-to-edge insets:
  developer.android.com/develop/ui/views/layout/immersive —
  `WindowInsetsControllerCompat`, transient-bars-by-swipe.
- Glass performance: translucent surfaces over a static/slow mesh read
  as frosted glass without backdrop blur; blur over scrolling content
  is the frame-rate killer on mid-range phones, so glass here is
  fill + border only, motion is transform/opacity only.

## Authority cross-check + owner overrides

Read for this phase: Roadmap v6 (784 lines, verbatim in
`docs/LETSDIVE_MASTER_ROADMAP_V6.md`), Ultra Master Prompt v1
(1,917 lines), and the Provider Ecosystem direction (sibling-owned;
interaction = `chat`/`chatMessages` signatures preserved +
`switchEvents` bubble text consumed here).

Covered: Roadmap §4.1–4.5 (minimal pill, cursor only while acting,
semantic-first, voice optional/silent default, task interface with
attachments), §5.3–5.4 (risk policy, observe→verify→checkpoint,
semantic selectors first), §6 (local fast path, latency measured),
§11 (skills as versioned data, quarantine preserved), §12–13
(least-privilege mic permission, no polling, bounded work);
Prompt §2.6/2.9B/2.9E/2.9F (safe areas, calm Home, compact pill,
cursor rules), §3 (motion tokens, reduced motion, no idle animation
cost), §4.4–4.8 (semantic observation, selector policy, risk,
idempotency), §5 (fast path first, real latency numbers), §9
(voice modes, independent in/out, failure never blocks), §11.2
(skill format), §12.3–12.4 (archive guards, never install APKs),
§14 (resource budget), §17 (pure tests for new logic).

**Latest owner directives override the authorities where they clash:**
zero-spend UI removed / mechanism invisible (overrides Prompt §8.3
"visible global zero-spend switch" and §2.9I/L indicators); unlimited
steps (overrides bounded-retry readings — recovery per strategy is
still bounded, steps are not); any keyed provider + fallback
(sibling area; overrides free-only routing where the owner keyed a
provider); voice now (overrides "voice later" sequencing); pill Stop
removes the pill; glass aurora look kept (overrides Prompt §2.2
anti-glassmorphism guidance, per Phase 10/11 owner direction).

## Honest gaps

- Device verification NOT RUN (Realme 15T): immersive behaviour,
  composer-above-keyboard, YouTube search, voice recognition quality,
  and frame pacing all need the README Phase 11 checklist.
- Images are not inspected until the provider layer exposes a vision
  route (`AttachmentContent` has the hook); PDFs are not text-read.
- Provider screen's own back control is sibling-owned and still small;
  Android back + sticky headers cover the rest.
- Live Narrator mode (Roadmap §4.4) is not separate: spoken replies
  cover final answers; progress stays in the bubble.

## Three modes (owner follow-up, same phase)

Roadmap §4.4 / Prompt §9.1 three modes, owner-clear labels, persisted
(DataStore `voice_mode`, additive; legacy `VOICE_IN[_OUT]` values map to
Talk with me on read, so update-in-place keeps the owner's choice):

1. **Quiet** (default, deepest polish) — cursor, click ripple, bubble
   and status only. Zero speech, zero mic: the mic button is hidden in
   the pill, composer and Home; the mode button stays reachable.
2. **Talk with me** — owner speaks; LETSDIVE listens and replies
   naturally (bubble + optional **Speak replies** toggle, off by
   default). Never narrates taps. Partial transcript in the bubble,
   clear "Listening… speak now" state, barge-in: tap mic while it is
   speaking to interrupt into listening; tap again to stop listening.
   Smalltalk fast path ("hello", "thanks", "what can you do") replies
   instantly with no provider call and no task; general questions go to
   the provider for a short natural reply; task commands use the same
   agent engine.
   **Talk AND do (owner clarification):** a spoken/typed command
   dispatches execution immediately (cursor/task) while the natural
   reply ("On it — searching YouTube now") is shown/spoken in parallel
   — never chat-only, never waiting for the conversation to end.
   Barge-in follow-ups adapt the running task: "stop" halts it,
   corrections ("no, search jazz instead") queue into the agent loop,
   show "Adjusting: …" in the bubble, and apply next step without
   restarting. Narrator speech is async TTS and never blocks execution.
3. **Tell me as you work** — short spoken progress on longer tasks,
   meaningful milestones only (started, app opened, searching, waiting,
   switching provider, review needed, done/failed), throttled to one
   per 6s, deduped, urgent milestones (done/failed/review) bypass the
   gap. Never every tap/type/scroll. Bubble mirrors the spoken text.

Switching: pill mode button (three-bars icon) or long-press mic, Home
**Mode:** chip, Settings → Mode. Mid-task safe everywhere; switching to
Quiet instantly stops TTS and microphone (`ModeState` kill switch +
`Speaker` refuses to speak in Quiet as a last guard). Pure state
machine in `core/ui/ModesLogic.kt` (`ModeMachine`, `NarratorPolicy`,
`NarratorThrottle`, `ChatIntent`, `ConversationalDispatch`) with tests
in `ModesLogicTest`, including voice-command dispatch + concurrent
reply and barge-in stop during speech+task.
