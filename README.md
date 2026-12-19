# LETSDIVE

> You give the assignment once. LETSDIVE owns the process.

LETSDIVE is an Android-first autonomous assistant, phone-control surface
and persistent project/task workspace for the owner's Realme 15T. It is
local-first, silent by default, and built under a hard Zero-Spend rule:
free tools and genuinely free quotas only, with paid usage blocked
technically rather than merely discouraged.

**Current state: Phase 0/1 shell.** This build contains the original
brand and design system, onboarding with permission education, a home
task composer with document-picker attachments (inventory only), a task
list/detail backed by real on-device persistence (Room), settings with
theme choice and the Zero-Spend Firewall switch (ON by default), and the
tested core policy logic (Zero-Spend decisions, action risk
classification, automation and project-worker state machines, idempotency
guard). It does **not** yet contain the floating overlay, Accessibility
automation, screen capture, AI providers, or the Project Worker execution
loop — those are Phases 2–7. The app declares no Android permissions and
makes no network calls in this phase.

## Repository

- Target: `curionex47-spec/letsdive-android` (private), confirmed by the
  owner on 2026-12-19. Product/display name: LETSDIVE.
- Baseline: `baseline/phase-0` from the initial commit `ae93afd…`.
- Development branch for this phase: `muse/phase-0-1-shell`. `main` is not
  merged to without owner approval.
- Specification: LETSDIVE Ultra Master Execution Prompt v1 and Master
  Roadmap v6 (verbatim copy in `docs/LETSDIVE_MASTER_ROADMAP_V6.md`).

## Build

Requirements: JDK 17, Android SDK platform 36, build-tools 35.0.0.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Toolchain is pinned in `gradle/libs.versions.toml` (AGP 8.13.2, Gradle
8.13, Kotlin 2.2.21, Compose BOM 2025.12.01, compileSdk/targetSdk 36,
minSdk 26). Rationale and sources: `docs/ARCHITECTURE.md`.

The Gradle wrapper jar is a binary. If it is missing after a text-only
snapshot push, regenerate it once with any local Gradle
(`gradle wrapper --gradle-version 8.13`) — CI does this automatically.

## Install on the Realme 15T (owner test)

1. Download the `letsdive-debug-apk` artifact from the GitHub Actions run
   (or take `app/build/outputs/apk/debug/app-debug.apk` from a local build).
2. Verify its SHA-256 against `apk-sha256.txt` in the same artifact.
3. Transfer the APK to the phone and install it (Android will ask to allow
   installs from that source; this is a debug build, not a store release).
4. First launch shows onboarding. No permissions are requested. Create a
   task from Home, attach a file if you like, then force-stop and reopen
   the app — the task must still be there (Room persistence check).

## Documentation

- `PROJECT_RULES.md` — non-negotiable engineering and safety rules.
- `docs/ARCHITECTURE.md` — modules, toolchain, data flow.
- `docs/UI_UX_SPEC.md` — design system, screens, motion, accessibility.
- `docs/BRAND_GUIDE.md` — logo concepts, chosen mark, usage rules.
- `docs/SECURITY_MODEL.md` — threat model and trust boundaries.
- `docs/TEST_PLAN.md` — test pyramid and acceptance matrix.
- `docs/IMPLEMENTATION_STATUS.md` — done / in progress / blocked, with evidence.
- `docs/REPOSITORY_RECONNAISSANCE.md` — Step A findings.
- `CHANGELOG.md` — owner-visible changes.
