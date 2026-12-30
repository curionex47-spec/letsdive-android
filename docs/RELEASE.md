# LETSDIVE release, install, update, backup, uninstall (Phase 9)

Version: **1.0.0-rc1** (versionCode 10). This is a release *candidate*:
full device regression on the Realme 15T and a live provider call are
still owner steps (README checklist). Do not call it 1.0.0 final until
those pass.

## Signing — owner keystore, never faked

No signing key exists in this repository and none was invented.
`assembleRelease` therefore produces an **unsigned** release APK
(minified + resource-shrunk) until the owner supplies a keystore:

1. On any computer with a JDK (or Termux with openjdk):
   `keytool -genkeypair -v -keystore letsdive-release.jks -alias letsdive -keyalg RSA -keysize 4096 -validity 10000`
   Choose strong passwords; back the `.jks` up offline — losing it means
   future updates cannot install over this one.
2. Create `keystore.properties` in the project root (gitignored, never
   commit it):
   ```
   storeFile=/absolute/path/letsdive-release.jks
   storePassword=...
   keyAlias=letsdive
   keyPassword=...
   ```
3. `./gradlew assembleRelease` now signs automatically. Verify:
   `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`

## Install

- Debug APK (`app-debug.apk`): installs over previous debug builds,
  keeps data, runs Room migrations. This is the owner-test path.
- Unsigned release APK: Android refuses to install it — expected.
- Signed release APK: installs over a previous *signed-with-same-key*
  build only. It will NOT install over the debug build (different
  signature); uninstall debug first (data lost — export backup first),
  then install signed and restore.

## Update

Install the newer APK over the old (same signature). Room migrations are
additive v1→v7 and compile-verified; on-device migration is in the README
checklist. Settings/DataStore and Keystore keys survive updates.
Auto-resume fires after update (MY_PACKAGE_REPLACED) for interrupted
RUNNING tasks only.

## Backup / restore

Android cloud backup and device transfer are **disabled**
(`allowBackup=false`, extraction rules exclude everything) so memory,
tasks and journal never leave the phone silently. Owner backup is
explicit: Memory tab → Export backup (zip + SHA-256 manifest, secrets
excluded) → keep the file (e.g. in LETSDIVE_HOME/10_BACKUPS). Restore
verifies every checksum and rejects traversal/duplicate/executable/
oversize entries before showing a preview; nothing applies until the
owner confirms. API keys are never in backups — re-enter after restore.

## Uninstall

Uninstalling removes app-private data: Room DB, settings, encrypted API
keys, saved captures. The owner-picked LETSDIVE_HOME folder (SAF) is
**not** deleted — it is the owner's folder. Export a backup first if the
memory matters. Revoke the provider key in the provider console too.

## Delete without uninstalling

Settings → Danger zone → Delete all data: stops automation, wipes Room,
keys, settings + workspace pointer (permission released), captures.
LETSDIVE_HOME files stay. First-launch setup shows again next launch.

## iOS / iPad companion assessment (spec Phase 9.11)

Separate scope, no Android parity promised or possible: iOS has no
AccessibilityService equivalent for cross-app control, no display-over-
apps overlay, and no MediaProjection-style capture for other apps. A
future iPad companion could only be a remote dashboard (task status,
memory review, approvals) talking to the phone — it cannot be the agent.
Not built; not scheduled without an owner decision.
