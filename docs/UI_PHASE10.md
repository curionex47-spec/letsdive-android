# UI Phase 10 — glass aurora redesign

Owner device feedback (19 Dec 2026, 10 screenshots): beautiful, minimal,
user-friendly, glassy liquid fluid animations, ONE gradient theme, cut
developer text. This document records inspiration, the chosen system,
and licences. Everything is implemented natively in Jetpack Compose /
classic overlay Views — **no web assets, fonts, icons or code were
copied** from any site.

## Inspiration researched (accessed 2026-12-19)

- Apple Liquid Glass (iOS 26 / visionOS): controls float on glass,
  content leads, text on solid-enough layers, hairline light borders,
  soft diffuse shadows.
- Glassmorphism practice: translucent fill (8–18% white on dark,
  45–65% on light), 1px low-alpha light border, saturated colour
  behind the glass so surfaces read as frosted panes.
- Aurora / mesh gradients: indigo + violet + cyan/teal blooms over
  deep navy are the current premium AI-product backdrop family.
- React Bits-style elements (owner-suggested): gradient text, glass
  cards, animated pill navigation, staggered entrances — recreated
  natively as Compose components (`Glass.kt`), not ported code.
  React Bits is MIT-licensed; no code was taken regardless.
- Reference video (owner-supplied): travelling cursor, bottom control
  pill, speech bubble attached to the cursor, target highlight.
  Clean-room, LETSDIVE identity.

Sources consulted: glassmorphism research notes (GitHub lookbook),
sleek.design glassmorphism styles, digitalheroesco glassmorphism 2026,
skillsadd ui-design-2026. Design *ideas* only; no assets reused.

## Chosen system

- **Signature gradient (one, everywhere):** indigo `#4F46E5` →
  violet `#9333EA` → teal `#14B8A6`. Used for primary actions, active
  nav indicator, hero word, Ask button, progress accents.
- **Backdrop:** deep navy `#070B1E` (dark) / soft periwinkle
  `#F1F4FF` (light) with three static aurora orbs (indigo, violet,
  teal) drawn once per frame on Canvas — no animation loop, cheap on
  mid-range phones.
- **Glass surfaces:** translucent fill (white 7% dark / 58% light) +
  1dp light border + soft shadow, 24dp radius. No real backdrop blur:
  Compose blur does not sample what is behind a surface, and true
  blur is GPU-expensive on the owner's Realme-class device; the
  translucent-over-aurora recipe gives the same read at a fraction of
  the cost.
- **Type:** system sans, hierarchy by weight; hero display size on
  Home only.
- **Motion:** staggered fade+rise entrances (55ms steps), press scale
  on cards, animated nav selection, crossfade between tabs. All
  collapse to instant under reduced-motion.
- **Copy rule:** plain human language, one-line descriptions, details
  behind expandables. Developer vocabulary (quota ledger, epoch day,
  adapter, pricing state) removed from user surfaces.

## Overlay

- Floating icon and white popup **removed** (owner request). The
  compact glass control pill is the only surface: status dot, gradient
  Ask button, mic, pause/resume, red stop. Draggable, position
  remembered across restarts/rotation.
- Ask opens a glass composer: write anything, attach any file type
  (system picker via transparent trampoline activity), send.
- AI speech is a **talking bubble attached to the cursor**: moves with
  the pointer, flips side near edges, tail points at the cursor tip,
  wraps to 3 lines. No fixed-position caption.

## Bugs fixed alongside (root causes)

1. **Save Key crash:** Keystore key required randomized encryption but
   `SecretCrypto` supplied its own IV → `InvalidAlgorithmParameter
   Exception` on every save, uncaught in the click handler. Fix: let
   the cipher generate the IV, read `cipher.iv`; save is now
   validation-first, IO-thread, outcome-typed, never throws.
2. **Stop stranded on "Stopping…":** stop was a cooperative flag only;
   job never cancelled; idle stop was a no-op stranding the caption.
   Fix: flag + job cancellation + review-deferred completion +
   synchronous status/caption/pill settle (`PillStopMachine`).
3. **Stale "Stop floating assistant":** button rendered
   unconditionally. Fix: live `runningFlow` service state; stop
   control exists only while the pill actually runs.
4. **"Received — not started" forever:** task record was disconnected
   from execution (no RUNNING status, no reason field, run path threw
   away the task id). Fix: Room v8 `statusReason`/`resultSummary`,
   RUNNING status, create-and-run as one operation, pill submissions
   create records, agent transitions the record at every stage, plain
   reason + one-tap fix everywhere, detail fully scrollable with
   attachments listed.
