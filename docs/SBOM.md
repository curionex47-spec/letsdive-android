# LETSDIVE Software Bill of Materials (Phase 9)

Generated 2026-12-19 from `gradle/libs.versions.toml`, `app/build.gradle.kts`
and the local toolchain. Direct dependencies only; transitive AndroidX
artifacts resolve from the same Google Maven / Maven Central pins (no
dynamic versions anywhere). No analytics, ads, tracking or crash SDKs.

## Runtime dependencies (shipped in APK)

| Component | Version | Licence | Source |
|---|---|---|---|
| androidx.core:core-ktx | 1.17.0 | Apache-2.0 | Google Maven |
| androidx.activity:activity-compose | 1.12.2 | Apache-2.0 | Google Maven |
| androidx.lifecycle:lifecycle-runtime-compose | 2.9.4 | Apache-2.0 | Google Maven |
| androidx.compose:compose-bom (platform) | 2025.12.01 | Apache-2.0 | Google Maven |
| androidx.compose.ui:ui / ui-graphics / ui-tooling-preview | BOM-managed | Apache-2.0 | Google Maven |
| androidx.compose.material3:material3 | BOM-managed | Apache-2.0 | Google Maven |
| androidx.compose.material:material-icons-core | BOM-managed | Apache-2.0 | Google Maven |
| androidx.room:room-runtime / room-ktx | 2.8.4 | Apache-2.0 | Google Maven |
| androidx.datastore:datastore-preferences | 1.1.7 | Apache-2.0 | Google Maven |
| Kotlin stdlib (via Kotlin plugin) | 2.2.21 | Apache-2.0 | Maven Central |
| kotlinx-coroutines (transitive via lifecycle/datastore) | BOM/AndroidX-managed | Apache-2.0 | Maven Central |

## Build / test only (not shipped)

| Component | Version | Licence |
|---|---|---|
| Android Gradle Plugin | 8.13.2 | Apache-2.0 |
| Gradle | 8.13 | Apache-2.0 |
| Kotlin Android + Compose plugins | 2.2.21 | Apache-2.0 |
| KSP (+ Room compiler) | 2.2.21-2.0.5 / Room 2.8.4 | Apache-2.0 |
| JUnit | 4.13.2 | EPL-1.0 |
| Temurin JDK (local toolchain) | 17.0.21.1+2 | GPL-2.0+CE |
| Android SDK platform / build-tools | 36 / 35.0.0 | Android SDK licence |

compileSdk/targetSdk 36, minSdk 26. Dependency vulnerability scanning
against a CVE database was **NOT RUN** (offline toolchain, no scanner
account); versions are pinned current-stable as of 2026-12-19 and the
surface is AndroidX-only. Re-scan before any store submission.
