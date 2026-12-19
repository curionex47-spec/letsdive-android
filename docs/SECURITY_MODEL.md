# LETSDIVE Security Model

## Current posture (Phase 0/1)

- **No permissions** declared in the manifest. No INTERNET permission:
  this build makes no network calls.
- **No exported components** except the launcher activity.
- **No secrets** stored anywhere; no provider keys exist yet. LETSDIVE
  never asks for passwords, OTPs or payment details.
- **No analytics/tracking SDKs.** Dependencies are AndroidX + JUnit only,
  pinned in the version catalog.
- **Local data:** tasks in Room (`letsdive.db`), settings in DataStore,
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
routes, Accessibility/overlay/screen-capture safeguards — these arrive
with their phases (spec §12, Phases 2–9). No malware scan has run on this
codebase; it is **not scanned**, not "clean". The app is not claimed
virus-free or guaranteed secure.
