# LETSDIVE Security Model

## Current posture (0.6.0-agent)

- **Permissions:** display-over-apps, foreground service, notifications,
  the owner-enabled Accessibility service, and INTERNET (Phase 5) used
  only for owner-keyed HTTPS to pinned official provider hosts, each
  justified in `docs/ANDROID_PERMISSIONS.md`. Cleartext disabled;
  redirects with auth refused; host allowlist enforced in the adapter
  (certificate pinning deliberately not used — rotation would brick the
  free route; host pinning + no-redirect is the boundary).
- **Exported components:** launcher activity, plus the Accessibility
  service exported only under `BIND_ACCESSIBILITY_SERVICE` (system binds
  it; no other app can). Overlay service is not exported.
- **Accessibility safeguards:** minimal service config (no touch
  exploration, key filtering or screenshots); event payloads never read;
  password contents dropped at capture and password fields never acted
  on; snapshots bounded and redacted; risk gating, ambiguity refusal,
  idempotency and postcondition verification enforced in the engine;
  every attempt journalled redacted in Room.
- **Secrets:** provider API keys are AES-256-GCM encrypted with a
  non-exportable Android Keystore key; ciphertext lives in
  `noBackupFilesDir` (excluded from backup/transfer by construction),
  never in DataStore/Room/logs/journal. Masked entry only, delete
  in-app, revoke in the provider console. LETSDIVE never asks for
  passwords, OTPs or payment details, and keys are never requested in
  chat.
- **No analytics/tracking SDKs.** Dependencies are AndroidX + JUnit only,
  pinned in the version catalog.
- **Local data:** tasks, redacted action journal, quota ledger (counts
  only) and provider health in Room (`letsdive.db`, schema v4), settings
  in DataStore, both app-private. Backup rules include only the task
  database and settings; secret ciphertext is in `noBackupFilesDir` and
  excluded.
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

Memory/backup (Phase 6): secrets scrubbed before storage, prompting and
export; API keys excluded from backups by construction; restore verifies
SHA-256 per file and rejects traversal/unlisted/oversize entries before
any preview is confirmable; SAF workspace uses persisted URI permission
only, no broad storage access.

Project Worker (Phase 7): attachment extraction is size/type-guarded
and redacted before storage/prompts; uninspected files are recorded, not
discarded; submissions carry persisted idempotency keys (uncertain =
inspect, never repeat); QA never auto-passes manual criteria; completion
requires an evidence report. Auto-resume only revives RUNNING-interrupted
tasks — owner pause/stop persists immediately and is never overridden;
stale tasks (>24 h default) are marked, not resumed; force-stop blocks
auto-start until manual launch (Android rule).

Archive quarantine/scanning, file signature validation, dependency
vulnerability scanning, SBOM — these arrive with later phases. Screen
capture is per-session consented, visible (ongoing notification +
Android indicators), in-memory by default, password-guarded on save,
and frames leave only as the Phase 13 vision-grounding frame (owner sharing + keyed vision provider + empty tree; never password screens). Agent actions are bounded (step limit,
loop/stall detection) and external send/post/submit/payment/delete
requires the exact-content review card. No malware scan has run on this
codebase; it is **not scanned**, not "clean". The app is not claimed
virus-free or guaranteed secure.

## Phase 8 skill-pack security (0.9.0-phase8)
Imported skills are untrusted data: SHA-256 pack checksum, schema +
anti-smuggling validation (no shell/URLs/credential instructions),
mandatory QUARANTINED state until owner approval, stale/draft/disabled
never injected into prompts. Learned drafts are redacted (MemoryRedactor)
and never auto-activated. Skills cannot execute code; the verified agent
loop and review card remain the only action path.

## Phase 9 hardening (1.0.0-rc1)
Full audit: docs/SECURITY_AUDIT_PHASE9.md. Cloud backup/device transfer
disabled; secret scan 0 hits; UnsafeFileGuard + bounded reads on every
import path (zip-bomb/duplicate/executable/double-extension rejection);
one-confirm data wipe in Settings; release minified, signing owner-only.
Dependency CVE scan and device regression NOT RUN — not claimed clean.
