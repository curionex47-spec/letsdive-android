# LETSDIVE v2 UI — frosted glass + motion

Owner direction: glassy frosted-glass blur, translucency and depth;
minimalist professional; every movement smooth; 60fps, no jank.
Clean-room: concepts from the remake matrices only, no copied code,
assets or branding. Simple words, 48dp targets, status = dot + word.

## How the frost works (honest mechanism)

- **In-app:** static pre-blurred colour mesh backdrop (soft radial
  blobs drawn once, zero per-frame cost) + translucent glass surfaces
  with diagonal sheen, gradient hairline edge and tonal depth.
  Compose blur blurs a layer's own content, not what is behind it;
  a live in-app backdrop blur would re-render the screen behind
  every card each frame. The mesh gives the frosted look at 60fps.
- **Overlay (pill, composer, review card, capsule arc):** real
  cross-window blur behind the window (`FLAG_BLUR_BEHIND` +
  `backgroundBlurRadius`, Android 12+) when the device allows it —
  there, what is behind the glass is another app.
- **Static fallback:** low-RAM devices, Android < 12, or blur
  disabled by device/battery saver → near-opaque fills, same layout
  and contrast, no continuous animation. `GlassQuality.STATIC`.

## Motion system (`ui/designsystem/Motion.kt`)

- Spatial movement (position/size/scale) = springs, interruptible:
  pill/bubble/sheet arrival slight overshoot; cards/list placement
  calm; press fast-in, springy release.
- Effects (opacity/colour) = critically damped tweens; text never
  bounces.
- Screen changes: direction-aware spring slide + fade for tabs,
  fade + slight scale for sub-screens (`AppShell` AnimatedContent).
- Lists: `diveAnimateItem()` insert/remove/reorder springs (keyed
  items only); entrances are for screen sections, never lazy items.
- AI working states: breathing status dot, three-dot working
  indicator, five listening bars — tied to real state only.
- Overlay: pill spring entrance, drag snap-to-edge spring, capsule
  arc staggered fan-out, composer/review rise, bubble springs after
  the cursor, double tap ripple, icon press overshoot.
- Reduced motion: every spec collapses to instant; final state
  always correct; nothing communicated by movement alone.

## Performance rules (audited)

- Animated values read in layer/draw phase only (deferred reads):
  press scale, entrances, nav indicator, working dots, listening
  bars, breathing dot. No recomposition storms.
- Backdrop drawn once; no infinite background animation.
- Continuous animations exist only while work is live (working /
  listening / pill status pulse) and are cancelled when idle.
- Lazy lists keep keyed items; provider catalogue stays lazy.
- Shadows only under truly floating layers (nav, back chip,
  primary button) — never under translucent cards (inner-rectangle
  glitch).

## Contrast (computed, WCAG)

- Dark glass over brightest mesh point: primary text 15.0:1,
  secondary 7.4:1, teal accent 8.7:1.
- Light glass over brightest mesh point: primary 16.7:1,
  secondary 7.0:1, teal 4.9:1.
- Overlay glass over a white app (worst case): white text 8.8:1,
  mode word 5.4:1. Over black: 17.6:1 / 10.9:1.
- All pass AA for normal text. Purple gradients removed everywhere
  (identity rule); white acts, teal means live.

## Surfaces

- Capsule arc: tap the mode word on the pill → Ask screen / Talk /
  Type / Progress / Hide, staggered spring fan-out, frosted chips,
  48dp targets. Saved-tasks shortcut joins when the saved-tasks
  store exists (no fake data).
- Ask about this screen: arc → composer in ask-screen mode
  ("Ask about this screen"), sends through the normal dispatch
  path with a look-at-my-screen instruction. Region select /
  annotate / redact not yet — needs capture-region support.
- Token usage: Providers header "Used today" from the real
  on-phone ledger (requests, in/out tokens, estimated labelled,
  no invented cost).
- Self-check: SelfTest "Phone check" rows from live probes
  (overlay, microphone, battery) + existing accessibility row.
  Looking grants nothing.
- Home: working/listening indicators, live status chip, starter
  ideas that only fill the box.

## Screen audit

Every screen inherits the glass/motion system through
`GlassCard`/`GlassButton`/`GradientButton`/`glassSurface`:
Home, Tasks + detail, Memory, Settings (+ Floating, Control &
helper, Automation), Providers, Projects, Skills, Activity,
Local intelligence, Observation, Onboarding, Self-test.
Radio/switch rows ≥56dp; buttons ≥48dp (primary 52dp); pill icons
48dp; arc chips 48dp; back chip 52dp. Dialogs/sheets keep solid
container colours for legibility over scrim, 28dp radius family.

## NOT RUN / gaps

- Device visual pass on the Realme is the gate: frost over real
  apps, blur availability, arc geometry, 60fps feel — NOT RUN.
- Region annotate/redact for ask-about-screen: not built.
- Saved tasks UI: waiting on the saved-tasks store (parallel core
  work); arc slot reserved in copy above, not faked.
- Per-task token summary / day-provider-model usage: ledger has
  the data for today/selected-AI only in UI today.
