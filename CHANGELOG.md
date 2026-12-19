# Changelog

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
