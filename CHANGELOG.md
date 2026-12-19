# Changelog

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
