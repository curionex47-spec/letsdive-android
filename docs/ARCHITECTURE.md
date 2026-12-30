# LETSDIVE Architecture

## Shape (Phase 4)

Single Gradle module (`:app`) with package-level boundaries per spec
§15.1. Dozens of modules now would add build complexity without benefit;
boundaries are enforced by package and dependency direction, and modules
split out when a subsystem (overlay, accessibility, providers) lands.

```
app.letsdive
├── MainActivity / LetsdiveApplication   entry + manual composition
├── capture/                             Phase 4 platform layer
│   └── ScreenCapture.kt                 MediaProjection FGS + controller
├── accessibility/                       Phase 3 platform layer
│   ├── LetsdiveAccessibilityService      minimal config, debounced invalidation
│   └── AccessibilityBridge               live state, snapshotter, executor
├── overlay/                             Phase 2 platform layer (Views)
│   ├── FloatingAssistantService          FGS: icon window + panel + notification
│   ├── CursorOverlayView                 separate non-touchable cursor layer
│   └── OverlayPermission                 live grant check + Settings handoff
├── ui/                                  Compose presentation
│   ├── designsystem/                    tokens, theme, brand mark, components
│   ├── onboarding/  home/  tasks/  settings/  automation/ (self-test, inspect, journal)
│   └── AppShell.kt                      onboarding gate + bottom navigation
├── domain/                              TaskItem, TaskStatus, AttachmentRef
├── data/                                Room (tasks) + DataStore (settings)
└── core/                                pure-Kotlin policy logic, JVM-tested
    ├── zerospend/    ZeroSpendFirewall (§8.3)
    ├── risk/         RiskClassifier (§4.7)
    ├── automation/   state machine + semantic snapshot/selector + engine (§4.5-4.8)
    ├── project/      ProjectWorkerStateMachine (§6.1)
    └── idempotency/  IdempotencyGuard (§4.8, §6.6)
```

Dependency direction: `ui → data/domain/core`; `core` depends on nothing
Android; `data` depends on `domain`. UI never makes provider network
calls (there are none yet); core task logic never imports Compose.

## Persistence choice

- **Room/SQLite** for tasks and the action journal (spec §7.3, §4.5):
  structured, queryable records that must survive process death.
  Database `letsdive.db`, schema v3 (`tasks` + `action_journal` +
  `metric_samples` + `screen_patterns`, additive `MIGRATION_1_2` and
  `MIGRATION_2_3`; journal rows are redacted by construction — no field
  can hold a text payload or password contents; patterns store selector
  keys/bounds only, never screen text or frames).
  Attachments are a compact length-prefixed encoding (`AttachmentCodec`,
  unit-tested) until the file workspace phase gives them their own table.
- **DataStore Preferences** for small typed settings: onboarding flag,
  theme choice, Zero-Spend (default ON), Silent mode (default ON),
  reduced motion.
- Attachment URIs use the Storage Access Framework document picker with
  persistable read permission; Phase 1 inventories name/type/size only
  and does not inspect file contents.

## Toolchain (pinned, stable, verified 2026-12-19)

| Component | Version | Source / justification |
|---|---|---|
| JDK | 17 (Temurin 17.0.21.1+2 locally; CI temurin 17) | AGP 8.13 requires JDK 17 (official AGP 8.13 release notes) |
| Gradle | 8.13 (wrapper) | AGP 8.13 minimum/default Gradle is 8.13 (official release notes) |
| Android Gradle Plugin | 8.13.2 | Latest stable 8.13 patch in Google Maven metadata; supports API 36.1 max |
| Kotlin | 2.2.21 (+ Compose compiler plugin, same version) | Last 2.2.x patch in Maven Central metadata; proven with AGP 8.13 |
| KSP | 2.2.21-2.0.5 | KSP release matched to Kotlin 2.2.21 in Maven Central metadata (Room compiler) |
| Compose BOM | 2025.12.01 | Google-tested Compose library set in Google Maven metadata, paired with Kotlin 2.2 |
| compileSdk / targetSdk | 36 / 36 | Highest API supported by AGP 8.13 line |
| minSdk | 26 | Spec Phase 0/1 brief; covers the Realme 15T class of devices with margin |
| build-tools | 35.0.0 | AGP 8.13 minimum/default |
| Room | 2.8.4 | Stable in Google Maven metadata |
| DataStore | 1.1.7 | Stable in Google Maven metadata |
| core-ktx / activity-compose / lifecycle | 1.17.0 / 1.12.2 / 2.9.4 | Stable, era-matched to compileSdk 36 |

**Why not AGP 9.5.x?** AGP 9.5.3 is the current stable line (Google Maven
metadata, 2026-12-19) and requires Gradle 9.6+. AGP 9 also makes
built-in Kotlin the default (the `org.jetbrains.kotlin.android` plugin
must be removed), exposes only the new DSL, and removes old variant APIs
(official "Migrate to built-in Kotlin" guidance). For a first shell whose
priority is a genuinely building, testable foundation, the proven
AGP 8.13.2 / Gradle 8.13 set was chosen deliberately, as the Phase 0/1
brief allowed. Migration to AGP 9.x is a planned, isolated change once
the shell is verified on device — not combined with feature work.

**Wrapper jar note.** `gradle/wrapper/gradle-wrapper.jar` and `gradlew`
are generated locally. The jar is binary and cannot travel through a
text-only snapshot push; CI regenerates the wrapper if the jar is absent
(`.github/workflows/android.yml`), and any local Gradle can do the same
with `gradle wrapper --gradle-version 8.13`. Committing the jar through a
normal git push remains the long-term fix.

## Overlay design (Phase 2)

Classic Android Views, not Compose, inside the service: two
`TYPE_APPLICATION_OVERLAY` windows (icon/panel container, and a
full-screen non-touchable cursor layer). This keeps the local fast path
(§5.1) free of Compose lifecycle-owner plumbing and per-frame
recomposition; drawing is isolated to the cursor view and only while a
primitive plays. All decisions (docking, clamping, restore, surface
transitions, cursor visibility/timing) live in `core/overlay` as pure
Kotlin with JVM tests; the service only applies them. Position persists
as edge + vertical fraction in DataStore, so rotation/restart restore
is proportional, not pixel-fragile. The service is a user-started
foreground service of type `specialUse` (the only type covering a
user-enabled assistant overlay when targeting Android 14+; subtype
declared in the manifest) with an ongoing Pause/Stop notification.
Grant state is checked live (`Settings.canDrawOverlays`) on start,
resume and a 3-second watch while visible; revocation stops the service.

## Accessibility bridge + automation engine (Phase 3)

Clean-room implementation against spec §4 and official Android APIs; no
reference-repository code copied (see REFERENCE_REPOS.md). Layers:

- `core/automation` (pure Kotlin, JVM-tested): `NodeSnapshot`/
  `ScreenSnapshot` semantic model with capture-time password redaction,
  `SelectorMatcher` (view-id > description > text/class > fresh
  coordinates; ambiguity refuses), capability detection
  (SUPPORTED/PARTIAL/UNSUPPORTED — protected screens are reported, never
  faked), and `AutomationEngine`, which drives the §4.5 state machine
  over injected `ActionExecutor`/`JournalStore` ports. The engine — not
  callers — enforces risk gating (medium confirms by default, high is
  manual-only unless explicitly opted into point-of-action confirmation),
  password-field refusal, idempotency (uncertain ⇒ inspect, never blind
  retry) and postcondition verification on a re-observed screen.
  Dispatch is never treated as success.
- `accessibility/` (Android): `LetsdiveAccessibilityService` with minimal
  config (window events only, retrieve-content, report-view-ids,
  interactive-windows for keyboard detection; no touch exploration, key
  filtering or screenshots). Events only invalidate the snapshot
  (150 ms debounce); event payloads are never read. Snapshots are bounded
  (400 nodes / depth 40, truncation reported) and redacted at capture.
  `AccessibilityActionExecutor` re-resolves the live node on a fresh tree,
  prefers semantic actions (click/long-click/scroll/set-text), and uses
  bounds-validated gesture dispatch only as fallback. Enabled state is
  checked live against Android's enabled-services list plus the service
  connection; revocation stops automation immediately.
- Journal: intent persisted to Room before execution, every transition
  updated, outcome + verification recorded — action history survives
  process death (Phase 3 exit criterion, by construction; device check
  in README step 6).
- Controlled validation: Settings → Automation self-test runs tap +
  set-text + a medium-risk confirmation step inside LETSDIVE's own UI
  through the real engine. Inspect-current-screen is read-only.
  Cross-app automation in ordinary apps is implemented behind the same
  engine but is **NOT device-proven** until the owner pass.

## Screen observation + low-latency engine (Phase 4)

Clean-room against spec §4.4/§5/§14. `core/observation` (pure, tested)
decides: adaptive sampling (idle = 0 fps, uncertainty raises a capped
rate, sufficient semantics halve it), accessibility-first/vision-fallback
routing (resolved semantic target ⇒ no screenshot; partial/unsupported/
ambiguous/missing ⇒ one-frame fallback, honestly labelled), bounded
frame queue with drop counting, downscale-to-720 analysis frames,
capture-session state machine (consent denied/expired are first-class),
frame-save password guard, latency aggregation (P50/P95 from bounded
real samples), and the validated screen-pattern cache (exact
package+window+signature match, TTL, context-change invalidation).

`capture/ScreenCaptureService` executes it: per-session Android consent
(single-use token), `mediaProjection` foreground service started before
projection use, callback registered before `createVirtualDisplay`,
single VirtualDisplay + ImageReader (2 images), resize handling,
`onStop` ⇒ EXPIRED with fresh consent required, ongoing notification
with Stop. Frames are in-memory only; idle/over-rate frames are dropped
unread. Saving one frame is explicit, app-private, password-guarded and
deletable. Phase 13 exception: one downscaled frame to the owner's keyed vision provider while sharing is active and semantics are empty, to ground a tap; never password screens, never stored.

Metrics (`time_to_first_local_feedback`, `observation_latency`,
`capture_cost`, `action_dispatch_verify`, `screenshot_count`) are
recorded from real operations into Room and shown in Settings → Screen
observation & diagnostics; empty states say so. No FPS claims are made.

OCR: ML Kit on-device was evaluated; its artifacts are absent from the
offline toolchain and it would bundle a model into the APK, so it is
**not added and not faked** — `OcrPort`/`UnavailableOcr` is the seam,
labelled NOT RUN in-app.

## Providers + agent loop (Phase 5 / 0.6.0-agent)

`core/provider` (pure, tested): typed registry with verified pricing
states, capability/privacy/health routing over the Zero-Spend Firewall,
quota math, error classification, redaction, AES-GCM secret crypto,
hand-rolled OpenAI-compatible JSON (no new dependency). `provider/`
executes: pinned-host HttpURLConnection adapter (no redirects with
auth, transient-only bounded retry, 429 cooldown) and ProviderService
orchestration (router -> key -> firewall pre-flight with fresh ledger
count -> call -> ledger/health record; no paid fallback path exists).
Keys: Keystore AES-GCM, ciphertext in noBackupFilesDir.

`core/agent` (pure, tested): JSON action protocol + confirmation
policy + loop orchestration over model/device/review ports (step limit,
loop/stall detection, repair-once). `agent/AgentRunner` wires the
provider model, Accessibility executor via AutomationEngine, overlay
visualisation/captions/pill/review card. `core/overlay/CursorMotion`
holds travel easing, freehand smoothing/resampling/taper, caption/pill
state, demo sequence; `core/onboarding` the show-once gate.

## LETSDIVE_HOME + memory (Phase 6)

`core/memory` (pure, tested): search ranking, bounded redacted context
assembly, handoff generation, checkpoint resume policy, workspace layout,
checksum-verified backup archive. `data/MemoryData` = Room v5 entities/
DAO/repository (memory, checkpoints, source ledger, handoffs, projects;
additive MIGRATION_4_5; LIKE-fallback search — see DATA_AND_MEMORY.md for
why no FTS table). `data/WorkspaceManager` = SAF tree via
DocumentsContract, persisted permission, structure creation, backup write.
Agent runner checkpoints before/after every step and injects memory
context into prompts; Memory UI is a bottom-nav destination.

## Project Worker + auto-resume (Phase 7)

`core/project` (pure, tested): intake guards, research planner,
versioned criteria/work packages, duplicate-submission decisions, stall
detection, QA evaluation, bounded correction, evidence report, and the
checkpointed pipeline over provider/store ports. `data/ProjectData` =
Room v6 (`project_work`, `project_events` audit, `project_submissions`
idempotency; additive MIGRATION_5_6). `project/ProjectWorkerRunner`
wires SAF extraction, Zero-Spend provider calls, LETSDIVE_HOME/projects
artefacts (app-private labelled fallback), source-ledger recording and
per-project locks. `core/agent/AutoResume` (pure, tested) distinguishes
RUNNING-interrupted from PAUSED/STOPPED-by-owner; `agent/AutoResumeManager`
+ boot/watchdog receivers implement every Android-legal resume trigger
(see docs/PROJECT_WORKER.md). Projects is a bottom-nav destination.

## Phase boundaries (what is NOT here)

No analytics SDK. Vision frames are not uploaded (verified-free route
is text-only); OCR remains NOT RUN. No external-site adapter is claimed
for the Project Worker (provider route + agent loop only). Streaming
provider responses NOT RUN. Device behaviour (incl. boot/watchdog
auto-resume) is NOT RUN until the owner pass (README steps 7-10).

## Phase 8 skills/adapters (0.9.0-phase8)
`core/skills/SkillCore` (schema/validator/builtins/matcher/pack/learner/
drift/roles, pure), `data/SkillData` (Room v7 skills+app_adapters,
repository), `ui/skills/SkillsScreen` (quarantine review, import/export,
adapter revalidation). AgentLoop gains bounded `skillContext`; AgentRunner
matches intent, records selector hit/miss per step, drafts learned skills
on DONE. See docs/SKILLS_AND_ADAPTERS.md.

## Phase 9 hardening (1.0.0-rc1)

`core/security` (UnsafeFileGuard + BoundedRead, pure/JVM-tested) gates
every import path; `data/DataWiper` backs the Settings danger zone.
Release build: R8 minify + resource shrink, signing only from owner
`keystore.properties` (gitignored), unsigned otherwise. Cloud backup and
device transfer disabled. StrictMode log-only in debuggable builds.
Audit/SBOM/release docs: docs/SECURITY_AUDIT_PHASE9.md, docs/SBOM.md,
docs/RELEASE.md.
