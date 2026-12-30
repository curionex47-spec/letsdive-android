# Phase 9 security audit — 2026-12-19 (1.0.0-rc1)

## Permission / manifest audit

Declared: SYSTEM_ALERT_WINDOW, FOREGROUND_SERVICE,
FOREGROUND_SERVICE_SPECIAL_USE, FOREGROUND_SERVICE_MEDIA_PROJECTION,
POST_NOTIFICATIONS, INTERNET, RECEIVE_BOOT_COMPLETED — each justified in
docs/ANDROID_PERMISSIONS.md, none removed (all back live features).
No microphone, camera, location, contacts, SMS, broad storage, or
battery-exemption permission. Queries limited to launcher apps.

Exported components: MainActivity (launcher, required);
LetsdiveAccessibilityService (exported only under
BIND_ACCESSIBILITY_SERVICE — system binds, no app can);
BootReceiver (protected system broadcasts BOOT_COMPLETED /
MY_PACKAGE_REPLACED only). FloatingAssistantService,
ScreenCaptureService, WatchdogReceiver: exported=false. No content
providers, no deep links, no FileProvider.

**Finding fixed:** `allowBackup` was true with the Room DB + DataStore in
cloud-backup/device-transfer rules — memory/journal could leave the
phone silently. Now `allowBackup=false` and extraction rules exclude
every domain; owner backup is the explicit checksum export.

## Secret scan (source, docs, gradle)

Patterns: `sk-…`, `ghp_…`, `AKIA…`, `AIza…`, `xox[baprs]-…`,
`-----BEGIN … PRIVATE KEY-----`, and `(password|api_key|secret|token) =
"<8+ chars>"` assignments in main sources. **Result: 0 hits.** No
keystore, `.env`, or credential files in the tree; `keystore.properties`
+ `*.jks/*.keystore` added to .gitignore. No `Log.`/`println` calls in
main sources (nothing to leak screen content or keys into logcat).
ProviderId is now validated before use as a filename (traversal-proof).

## Unsafe-file / archive quarantine

**Findings fixed:**
- Backup restore read each zip entry with unbounded `readBytes()` before
  the size check — a zip bomb could OOM before rejection. Now bounded
  reads (cap+1) everywhere: backup entries, skill-pack import (1 MB),
  restore file (archive cap), attachment extraction (2 MB), provider
  response (2 MB) and error drain (64 KB).
- Duplicate zip entries silently overwrote earlier ones — now rejected.
- New `core/security/UnsafeFileGuard`: executable/script extensions,
  double extensions both ways (`invoice.pdf.exe`, `invoice.exe.pdf`),
  executable MIME spoofing, control characters, path separators,
  absolute/traversal archive paths, oversize — enforced in backup
  restore and project attachment intake (rejected files are recorded
  uninspected, never read or executed). 7 new unit tests.

## Privacy controls

Settings → Danger zone: one confirmed wipe (Room all tables, API keys,
settings + workspace pointer with URI permission released, captures;
automation stopped first). LETSDIVE_HOME owner files deliberately not
deleted, stated in UI. Battery guidance opens Android's settings list
only — no exemption permission, no direct request.

## Performance audit (no FPS claimed — not measured on device)

- Overlay: cursor view invalidates only while animating
  (`postInvalidateOnAnimation`), GONE when idle; permission watch is a
  single delayed handler. No change needed.
- Settings: LazyColumn sections, debounced slider persistence,
  resume-only permission refresh (Phase 5 fixes, still in place).
- Startup: no disk/network on main thread by construction (DataStore
  flow, Room async); StrictMode (log-only) now enabled in debug builds
  to catch regressions during owner testing.
- Release: R8 minify + resource shrink enabled with conservative rules.

## NOT RUN / honest limits

Device regression + profiling on Realme 15T NOT RUN. Live provider call
NOT RUN (owner key). Dependency CVE scan NOT RUN (offline). No malware
scan has run — not "clean", not claimed virus-free. Accessibility/
usability test on device NOT RUN (semantics present in code).
