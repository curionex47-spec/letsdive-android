# Local Model Catalogue

In code: `LocalModelCatalogue` in `core/local/ModelManager.kt` —
one package slot per non-platform engine.

**Every package is download-disabled in this build.** For each
engine, the official per-model download source, exact size, SHA-256
checksum, file type and per-model/voice licence have not been
verified yet, and LETSDIVE only downloads when all of those are
verified (`ModelDownloadGate`). The Download button opens the
confirm sheet (size, storage, languages, runtime, licence, hardware
needs, offline behaviour, limits, source) and plainly states what is
missing instead of downloading anything.

When a package is verified in future, the flow is fixed: owner
confirms the sheet → download to quarantine staging (pause/resume/
cancel/retry) → verify type, SHA-256, provenance (official HTTPS
host), compatibility, licence and structure → install → load test →
functional test → Ready. Failed verification rejects the package,
clears staging, and it is never loaded. Updates repeat the same
confirm + quarantine path. Removal frees storage and clears any
preference pointing at the engine.
