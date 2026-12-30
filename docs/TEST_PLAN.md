# LETSDIVE Test Plan

## Pyramid (spec §17.1)

- **Pure unit tests (JVM)** — Zero-Spend decisions, risk classification,
  both state machines (including illegal-transition rejection),
  idempotency guard, attachment codec, overlay logic, and (Phase 3)
  selector matching/ambiguity refusal, password redaction, capability
  detection, and the automation engine end-to-end against fakes (risk
  gating, uncertain outcomes, journal redaction). Run:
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

## Phase 3 acceptance matrix

| Area | Evidence required | Status |
|---|---|---|
| Accessibility declaration | Minimal config XML, BIND_ACCESSIBILITY_SERVICE, honest description | Inspectable in manifest/config/strings |
| Semantic snapshot | Node model + redaction + capability unit tests | Unit tests |
| Selector policy | Priority + ambiguity refusal + stale-coordinate refusal tests | Unit tests |
| Risk gating | Medium confirms, high manual-only, declined = no dispatch | Unit tests (fake executor) |
| Verification | Dispatch != success; uncertain never auto-retried | Unit tests |
| Journal | Room v2 + migration; intent-first; redacted rows | Code + unit tests; device persistence NOT RUN |
| Self-test workflow | Tap/type/confirm inside LETSDIVE UI on device | NOT RUN (README step 6) |
| Cross-app automation | Reversible workflows in ordinary apps on Realme 15T | NOT RUN — not claimed proven |
| Revocation | Disable service → honest refusal, app usable | NOT RUN (README step 6) |

## Phase 4 acceptance matrix

| Area | Evidence required | Status |
|---|---|---|
| Consent lifecycle | Education before dialog; per-session consent; denied ⇒ CONSENT_DENIED, nothing captured; system stop ⇒ EXPIRED, fresh consent required | Unit tests PASS (state machine); device NOT RUN (README step 7) |
| Transparency | Ongoing notification with Stop for whole session; in-app state always visible | Implemented; device NOT RUN |
| Selective capture | Idle sampling 0 fps; adaptive cap; over-rate frames dropped; downscale 720 | Unit tests PASS |
| Accessibility-first | Resolved semantic target ⇒ no screenshot; partial/unsupported/ambiguous ⇒ fallback | Unit tests PASS |
| Frame handling | In-memory bounded queue; explicit save app-private + delete; password-present save refused | Unit tests PASS (guard); device NOT RUN |
| Metrics | Real samples only, P50/P95, empty state; no FPS claims | Unit tests PASS (aggregation); device values NOT RUN |
| Pattern cache | Exact context match, TTL, invalidation on package/window change | Unit tests PASS |
| OCR | ML Kit evaluated; not bundled | NOT RUN (port seam, labelled in-app) |
| Permissions | FOREGROUND_SERVICE_MEDIA_PROJECTION justified; still no INTERNET | aapt2 check at build |

## Phase 9 acceptance matrix (1.0.0-rc1)

| Area | Evidence required | Status |
|---|---|---|
| Permission/manifest audit | docs/SECURITY_AUDIT_PHASE9.md | Done; allowBackup disabled |
| Secret scan | Pattern grep source/docs/gradle | 0 hits |
| SBOM | docs/SBOM.md exact pins + licences | Done; CVE scan NOT RUN |
| Archive quarantine | UnsafeFileGuardTest: executable/double-ext/traversal/duplicate/bomb | Unit tests |
| Privacy wipe | Settings Danger zone | Implemented; device NOT RUN |
| Battery/interruption | Guidance UI, no exemption permission | Implemented; device NOT RUN |
| Performance | Code audit + StrictMode debug | Done; device profiling NOT RUN |
| Release build | assembleRelease minified/shrunk, unsigned w/o owner keystore | Build evidence in IMPLEMENTATION_STATUS |
| Full regression | All unit tests + lint + debug/release APK aapt2 | See IMPLEMENTATION_STATUS |
| Accessibility/usability | TalkBack device pass | NOT RUN (README step 12o) |
