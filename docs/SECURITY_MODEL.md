# LETSDIVE Security Model

## Current posture (Phase 4)

- **Permissions:** display-over-apps, foreground service, notifications
  (Phase 2) and the owner-enabled Accessibility service (Phase 3), each
  justified in `docs/ANDROID_PERMISSIONS.md`. Still **no INTERNET
  permission**: this build makes no network calls, and screen content
  read via Accessibility never leaves the device.
- **Exported components:** launcher activity, plus the Accessibility
  service exported only under `BIND_ACCESSIBILITY_SERVICE` (system binds
  it; no other app can). Overlay service is not exported.
- **Accessibility safeguards:** minimal service config (no touch
  exploration, key filtering or screenshots); event payloads never read;
  password contents dropped at capture and password fields never acted
  on; snapshots bounded and redacted; risk gating, ambiguity refusal,
  idempotency and postcondition verification enforced in the engine;
  every attempt journalled redacted in Room.
- **No secrets** stored anywhere; no provider keys exist yet. LETSDIVE
  never asks for passwords, OTPs or payment details.
- **No analytics/tracking SDKs.** Dependencies are AndroidX + JUnit only,
  pinned in the version catalog.
- **Local data:** tasks + redacted action journal in Room (`letsdive.db`,
  schema v2), settings in DataStore,
  both app-private. Backup rules include only the task database and
  settings; there are no secrets to exclude yet, and that exclusion must
  be added before any secret storage lands.
- **Attachments:** chosen by the owner through the system document picker
  (SAF) with persistable read permission for exactly those URIs. Contents
  are not inspected, executed or uploaded in this phase.

## Threat model (spec §12.1, condensed)

Malicious dependencies/plugins, typosquats, credential theft, archive
traversal/bombs, MIME spoofing, prompt injection in downloaded content,
excessive permissions, secret leakage in logs, malicious skill packs.
External content is untrusted data, never instructions.

## Rules that already bind

- Zero-Spend Firewall policy is code (`core/zerospend`), unit-tested:
  paid / unknown-price / expired-or-unconfirmed-trial / unknown-or-
  exhausted-quota routes block. No paid fallback exists to enable.
- Risk policy is code (`core/risk`): unknown actions classify HIGH;
  high-risk always requires point-of-action confirmation.
- Idempotency guard (`core/idempotency`): intent recorded before side
  effects; uncertain outcomes inspect before retry.
- Clean-room Phase 0/1: no code copied from reference repositories
  (Freedive is MIT-licensed but was not copied; CellClaw did not resolve).
  Logo and code are original.
- Dependency hygiene: pinned versions, official registries only
  (Google Maven, Maven Central), no dynamic versions.

## Not yet implemented (do not claim otherwise)

Archive quarantine/scanning, file signature validation, dependency
vulnerability scanning, SBOM, secret storage (Keystore), provider data
routes — these arrive with their phases. Screen capture (Phase 4) is
per-session consented, visible (ongoing notification + Android
indicators), in-memory by default, password-guarded on save, and
cannot leave the device (no INTERNET permission)
(spec §12, Phases 4–9). No malware scan has run on this
codebase; it is **not scanned**, not "clean". The app is not claimed
virus-free or guaranteed secure.
