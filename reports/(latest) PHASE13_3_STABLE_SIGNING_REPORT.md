# LETSDIVE Phase 13.3 — Stable signing (v1.4.2-phase13, versionCode 17)

Owner: updating over the installed app failed with a conflict error.
Root cause (parent apksigner-verified): ephemeral debug certificate
changed per version (1.1 2072b3f4, 1.2 c32c260b, 1.3 3d89a506,
1.4.0/1.4.2 5cbdf9f4). Android refuses updates with a different cert.

Fix: ONE persistent RSA-4096 keystore at
~/workspace/letsdive-signing/letsdive-release.keystore (outside repo,
mode 600; passwords only in signing.properties mode 600, never printed
or committed). app/build.gradle.kts signs BOTH debug and release with
it when properties present (path via -PletsdiveSigningProperties, env
LETSDIVE_SIGNING_PROPERTIES, default ../letsdive-signing/ sibling).
Release guard: assembleRelease FAILS without signing properties
(verified); debug warns + ephemeral fallback documented.

Certificate (public): DN CN=LETSDIVE, O=LETSDIVE, C=IN; SHA-256
c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8.
Docs: docs/SIGNING.md (one-time uninstall of old conflicting build —
Android rule, export backup first, re-enter keys; every future build
updates in place, no data loss; keystore backup importance; CI secrets
note), README + CHANGELOG updated.

Evidence: 339/339 unit tests PASS (JUnitCore), lint 0 errors,
assembleDebug PASS, APK 13,852,823 B SHA-256
e52046604685dae96d296859b9c637ec1727b49339625421c91c8151f1ea09a0,
aapt2 vc17 1.4.2-phase13, two consecutive rebuilds identical cert and
APK hash, release-guard failure verified with missing properties.
Fix-recheck note: first build silently used debug key because Gradle
JVM user.home=/root; default path changed to project-sibling and
re-verified cert changed to stable key.
NOT RUN: Realme install/update behaviour, signed assembleRelease full
build, GitHub Actions.
