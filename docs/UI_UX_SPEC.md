# LETSDIVE UI/UX Specification (Phase 1 implementation)

Design concept (spec §2.1): **quiet intelligence, visible control** — a
calm utility instrument, not a chatbot. Anti-patterns avoided (§2.2): no
glowing AI orb, no gradient cards, no glassmorphism/neon, no emoji
navigation, no fake graphs/quota/activity, no identical-card grids.

## Design tokens (`ui/designsystem/Theme.kt`)

- **Color roles:** ink `#10222B` / paper `#F7F5F0` neutrals; signature
  dive-teal `#0E7C86` (light) / `#35B6C2` (dark) reserved for active and
  important actions; amber warning, green success, red danger, blue
  information. Status is always color **plus text** (StatusPill), never
  color alone. Full light and dark Material 3 schemes; theme choice is
  System / Light / Dark in Settings and persists.
- **Type scale:** system sans (no bundled font licence risk), hierarchy by
  weight and spacing: display 32, headline 24, title 20/16, body 16/14,
  small 12.5, labels 14/12. Respects Android font scaling; layouts scroll
  rather than clip.
- **Spacing:** 4 dp base rhythm (`DiveSpacing`), 20 dp screen margins,
  ≥48 dp touch targets, edge-to-edge with system insets via Scaffold.
- **Motion tokens (§3):** fast 120 ms, standard 200 ms, emphasized
  280 ms, settle 240 ms, exposed via `LocalMotionTokens`. Reduced-motion
  setting collapses all durations to 0; no information rides on animation.
  Destination changes crossfade at the standard token.

## Screens

- **Onboarding (§2.9A):** brand + value proposition, Silent/Zero-Spend/
  local-first explanation, and permission *education* (overlay,
  Accessibility, screen capture) with explicit "nothing is requested on
  this screen" and what LETSDIVE cannot bypass. Skip and continue both
  finish onboarding; the flag persists in DataStore.
- **Home (§2.9B):** brand row with truthful Silent/Zero-Spend state, one
  dominant outcome-oriented composer, Attach via Android document picker
  (multi-select, inventory chips with name/type/size and remove action),
  validation error state, recent real tasks (max 5) or honest empty state.
  Saving creates a Room record and routes to Tasks.
- **Tasks (§2.9G):** search over title/objective, loading state, empty
  state with route home, no-match state, task rows with status pill and
  updated time.
- **Task detail:** objective, attachment inventory ("inventoried, not yet
  inspected"), honest not-started state, created/updated times,
  pause/resume acting on the stored record, delete with confirmation
  (attached files themselves are not deleted), error state if the record
  is gone.
- **Settings (§2.9M):** grouped — Appearance (theme radio group, reduced
  motion), Zero-Spend (ON state explained; turning off requires a
  confirmation dialog stating the charge risk), Voice (Silent default),
  Automation & permissions (future phases stated honestly; "permissions
  held now: none"), Providers (none connected), Privacy & security,
  About with phase scope.

Workspace is intentionally not a bottom-nav destination yet; it joins
when LETSDIVE_HOME lands (Phase 6) instead of shipping a dead tab.

## Accessibility

TalkBack content descriptions on brand mark, composer, attach/remove,
task rows (title + status), search, theme radios and switches (with
on/off state); live regions on loading/error states; labels paired with
navigation icons; status never conveyed by color alone; font scaling
supported by scrollable layouts and sp-based type. On-device TalkBack and
large-font verification on the Realme 15T is still NOT RUN (see
`IMPLEMENTATION_STATUS.md`).
