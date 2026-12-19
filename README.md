# LETSDIVE

> You give the assignment once. LETSDIVE owns the process.

LETSDIVE is an Android-first autonomous assistant, phone-control surface
and persistent project/task workspace for the owner's Realme 15T. It is
local-first, silent by default, and built under a hard Zero-Spend rule:
free tools and genuinely free quotas only, with paid usage blocked
technically rather than merely discouraged.

**Current state: Phase 4 (Screen observation + low-latency engine).**
This build contains the Phase 0/1 shell and Phase 2 floating icon/cursor,
plus: a minimally-configured Accessibility service (owner-enabled in
Android Settings after an in-app disclosure; password fields never read
or acted on), semantic screen snapshots with honest capability detection,
an automation engine enforcing risk gating (medium confirms, high is
manual-only by default), ambiguity refusal, idempotency and
postcondition verification, a redacted Room action journal that survives
restart, a Full Autopilot readiness checklist with live states, a
read-only screen inspect view, and a controlled self-test that automates
only LETSDIVE's own screen, plus Phase 4: per-session consented
MediaProjection capture (frames stay on-device, in memory by default),
adaptive sampling with zero idle rate, accessibility-first/vision-fallback
routing, a validated screen-pattern cache, and real latency diagnostics.
Cross-app automation and device capture are **not yet device-proven** —
run steps 6-7 below before trusting them in ordinary apps. AI providers
and the Project Worker loop are Phases 5-7. There is still no INTERNET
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
6. Phase 3 checks: Settings → Full Autopilot readiness → read the
   disclosure → enable "LETSDIVE automation" in Android Settings →
   Accessibility, then return — readiness must show Accessibility ON.
   Open "Inspect current screen" — it must list LETSDIVE's own controls
   (password contents never shown). Open the automation self-test and
   run it: the counter must reach 1, the field must contain
   "hello letsdive", and the medium-risk step must ask for confirmation
   before marking Sent; each step must report COMPLETED with
   verification. Decline the confirmation on a second run — that step
   must not execute. Check Settings → Action journal, force-stop and
   reopen — journal entries must persist. Finally turn the Accessibility
   service off in Android Settings — readiness must show OFF, inspect
   must refuse honestly, and the rest of the app must keep working.
   Only after this passes, try Inspect in an ordinary app (e.g. Settings
   or a browser) and report what capability it shows.

7. Phase 4 checks: Settings → Screen observation & diagnostics → read
   the education dialog → Start capture session → in Android's dialog,
   share the screen (or a single app) → state must show ACTIVE and the
   ongoing notification must offer Stop. Capture one frame — a
   downscaled preview must appear. Switch to another app, capture again,
   then Stop from the notification — state must show stopped and the
   frame must be gone. Start again and decline Android's consent —
   state must show CONSENT_DENIED and nothing captured. Save a frame,
   confirm the saved note, then Delete saved frame. Open a password
   field in any app, capture, and try Save — it must be refused.
   Check Diagnostics: capture/observation metrics must show real
   counts; OCR must honestly say NOT RUN. Record results + Android
   version. Note: Android may show its own capture indicators; LETSDIVE
   must never capture without the consent dialog appearing first.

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
