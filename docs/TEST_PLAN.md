# LETSDIVE Test Plan

## Pyramid (spec §17.1)

- **Pure unit tests (JVM)** — the Phase 1 core: Zero-Spend decisions,
  risk classification, both state machines (including illegal-transition
  rejection), idempotency guard, attachment codec. Run:
  `./gradlew testDebugUnitTest`.
- **Lint** — `./gradlew lintDebug` (abortOnError).
- **Build** — `./gradlew assembleDebug`; record APK path, size, SHA-256.
- **Repository/data tests** — Room/DataStore behaviour: NOT RUN yet
  (needs instrumentation or Robolectric; scheduled with Phase 6 schema work).
- **Compose/UI tests** — NOT RUN yet; semantics are in place for them.
- **Real-device verification (Realme 15T)** — NOT RUN yet; owner install
  procedure is in `README.md`. Must cover: onboarding, task create →
  force-stop → task persists, attachment picker, light/dark, font
  scaling, TalkBack pass, reduced motion.

## Phase 1 acceptance matrix

| Area | Evidence required | Status |
|---|---|---|
| Logo/brand | Original SVG + adaptive/monochrome vectors + brand guide | See IMPLEMENTATION_STATUS |
| UI shell | Onboarding/home/tasks/settings on real local data, light/dark | Code complete; device check NOT RUN |
| Persistence | Room task survives process death | By construction (Room); device check NOT RUN |
| Zero-Spend logic | Unit tests: paid/unknown/expired-trial/quota blocks | Unit tests |
| Risk logic | Unit tests incl. unknown = HIGH | Unit tests |
| State machines | Unit tests incl. illegal transitions, verify-before-complete | Unit tests |
| Idempotency | Unit tests incl. uncertain → inspect-first | Unit tests |
| Build | test + lint + assembleDebug with APK hash | See IMPLEMENTATION_STATUS |
| Permissions | Manifest declares none | Inspectable in AndroidManifest.xml |
| Performance/device | Realme 15T measurements | NOT RUN |

## Regression discipline (§17.3)

After each major change: focused unit tests, lint, build, diff review,
previous milestone still works, status docs updated. Never merge a change
that breaks onboarding, task history or app startup.
