# LETSDIVE Brand Guide

Original mark, created for this project in Phase 1. No stock, competitor
or copied assets. Sources: `docs/brand/letsdive-mark.svg` (primary),
`letsdive-mark-mono.svg` (one-color), `letsdive-wordmark.svg` (lockup);
Android layers in `app/src/main/res/drawable/ic_launcher_foreground.xml`
and `ic_launcher_monochrome.xml`; in-app drawing in
`ui/designsystem/BrandMark.kt` uses the same geometry.

## Concepts evaluated

1. **Route / dive path (CHOSEN).** One continuous rounded path travels,
   bends and dives to a target ring, with a start dot for intent. Says
   "assignment → process → completion" without a bot, brain or sparkle.
   Two shapes plus a dot; the silhouette survives monochrome.
2. **L/D monogram in negative space.** A bold "L" whose counter forms a
   "D". Distinctive at large sizes, but at 24 dp the counter fills in and
   it reads as a generic letter tile; also says nothing about the process.
3. **Portal ring with chevron.** A ring (entry point) with a downward
   chevron (dive). Clean, but rings + chevrons are common in download/
   VPN utilities and the chevron collapses into the ring at small sizes.

## Chosen mark — geometry and legibility

- 108-unit grid (adaptive-icon canvas); artwork kept inside the centre
  safe zone so circle/squircle/rounded masks never clip it.
- Route stroke 7 units (~6.5% of canvas, ~10% of the mark's bounding
  box), round caps; start dot r=4.4; target ring r=8, stroke 6.4.
- Small-size reasoning: at 48 dp launcher size the stroke renders ≈3 dp
  and the ring hole ≈5 dp — clearly open. At 24 dp in-app size the stroke
  is ≈1.6 dp with the dot and ring still separable shapes; there is no
  fine detail, text or thin line to collapse. Monochrome themed icon uses
  identical geometry in one color.
- Colors: deep ink-teal ground `#0C2B33`, paper route `#F7F5F0`, bright
  dive-teal dot/ring `#35B6C2`. One-color version: ink `#10222B` on
  light, paper `#F7F5F0` on dark.

## Usage rules

- Clear space: at least the target-ring diameter on all sides.
- Minimum size: 24 dp in-app, 48 dp launcher. Below 24 dp use the dot +
  ring only, never a shrunk full lockup.
- Wordmark lockup (mark + "LETSDIVE", letter-spaced semibold sans) for
  onboarding/about only; convert text to outlines before print use.
- Do not: add gradients/glow/shadows, rotate the route, recolor the ring
  separately from the dot, place on busy photography, or stretch.
- Full-color density PNG exports are intentionally not committed as
  binaries in this phase; the vector adaptive icon is the launcher asset
  on minSdk 26+, and PNGs can be exported from the SVG when a store
  listing needs them.
