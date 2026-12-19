# LETSDIVE

> You give the assignment once. LETSDIVE owns the process.

LETSDIVE is an Android-first autonomous assistant, phone-control surface
and persistent project/task workspace for the owner's Realme 15T. It is
local-first, silent by default, and built under a hard Zero-Spend rule:
free tools and genuinely free quotas only, with paid usage blocked
technically rather than merely discouraged.

**Current state: Phase 2 (floating icon + cursor), completing Roadmap
Phase 1.** This build contains everything from the Phase 0/1 shell
(original brand/design system, onboarding, home composer, Room-backed
tasks, Zero-Spend settings, tested core policy logic) plus the floating
assistant: a tiny draggable brand icon over other apps (edge docking,
persisted position, size/opacity settings), a compact control surface
(task status from Room, pause/resume, open app, collapse, stop), an
ongoing notification with Pause/Stop, and a separate non-touchable
cursor/annotation layer. The cursor is currently driven only by the
explicitly labelled in-app demo — LETSDIVE cannot yet read, tap or
control other apps. Accessibility automation, screen capture, AI
providers and the Project Worker loop are Phases 3-7. Permissions are
limited to display-over-apps (owner-granted in Android Settings),
foreground service and notifications; there is still no INTERNET
permission and the app makes no network calls. See
`docs/ANDROID_PERMISSIONS.md`.

## Repository

- Target: `curionex47-spec/letsdive-android` (private), confirmed by the
  owner on 2026-12-19. Product/display name: LETSDIVE.
- Baseline: `baseline/phase-0` from the initial commit `ae93afd…`.
- Development branch: `muse/phase-0-1-shell` (Phase 0/1 pushed at `cab746e`; Phase 2 prepared in staging for the next push). `main` is not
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
5. Phase 2 checks: Settings → Floating assistant → enable "Show floating
   icon". Read the permission education, then grant "Display over other
   apps" in Android Settings and return — the tiny icon must appear.
   Drag it (it docks to the nearest edge), tap it (compact panel with
   your task status), Collapse, Pause/Resume, and Stop from the panel,
   Settings and the notification. Try each "Test cursor (demo)" button —
   the labelled demo primitive must show briefly and disappear. Rotate
   the phone and restart the app — the icon position must be restored.
   Finally revoke "Display over other apps" in Android Settings while
   the icon is showing — the icon must disappear and the app must keep
   working normally. Record the phone's Android version with your result.

## Documentation

- `PROJECT_RULES.md` — non-negotiable engineering and safety rules.
- `docs/ARCHITECTURE.md` — modules, toolchain, data flow.
- `docs/UI_UX_SPEC.md` — design system, screens, motion, accessibility.
- `docs/BRAND_GUIDE.md` — logo concepts, chosen mark, usage rules.
- `docs/SECURITY_MODEL.md` — threat model and trust boundaries.
- `docs/TEST_PLAN.md` — test pyramid and acceptance matrix.
- `docs/IMPLEMENTATION_STATUS.md` — done / in progress / blocked, with evidence.
- `docs/REPOSITORY_RECONNAISSANCE.md` — Step A findings.
- `docs/ANDROID_PERMISSIONS.md` — every permission, why, and how to revoke it.
- `docs/REFERENCE_REPOS.md` — Freedive/CellClaw Step D decision (clean-room).
- `CHANGELOG.md` — owner-visible changes.
