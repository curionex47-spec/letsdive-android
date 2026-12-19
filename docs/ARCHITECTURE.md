# LETSDIVE Architecture

## Shape (Phase 0/1)

Single Gradle module (`:app`) with package-level boundaries per spec
§15.1. Dozens of modules now would add build complexity without benefit;
boundaries are enforced by package and dependency direction, and modules
split out when a subsystem (overlay, accessibility, providers) lands.

```
app.letsdive
├── MainActivity / LetsdiveApplication   entry + manual composition
├── ui/                                  Compose presentation
│   ├── designsystem/                    tokens, theme, brand mark, components
│   ├── onboarding/  home/  tasks/  settings/
│   └── AppShell.kt                      onboarding gate + bottom navigation
├── domain/                              TaskItem, TaskStatus, AttachmentRef
├── data/                                Room (tasks) + DataStore (settings)
└── core/                                pure-Kotlin policy logic, JVM-tested
    ├── zerospend/    ZeroSpendFirewall (§8.3)
    ├── risk/         RiskClassifier (§4.7)
    ├── automation/   AutomationStateMachine (§4.5)
    ├── project/      ProjectWorkerStateMachine (§6.1)
    └── idempotency/  IdempotencyGuard (§4.8, §6.6)
```

Dependency direction: `ui → data/domain/core`; `core` depends on nothing
Android; `data` depends on `domain`. UI never makes provider network
calls (there are none yet); core task logic never imports Compose.

## Persistence choice

- **Room/SQLite** for tasks (spec §7.3): structured, queryable records
  that must survive process death and later grow stage/checkpoint/action
  journal tables. Database `letsdive.db`, schema v1, table `tasks`.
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

## Phase boundaries (what is NOT here)

No AccessibilityService, overlay window, MediaProjection, foreground
service, provider adapter, network stack or analytics SDK exists in this
build, and the manifest declares no permissions. The state machines and
firewall in `core/` are policy foundations with unit tests; they do not
execute actions. Later phases plug platform services behind interfaces
that drive these machines.
