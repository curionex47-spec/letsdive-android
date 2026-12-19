# Local Engine Test Report

Date: 2026-12-19. Build: 1.2.0-phase11 (in progress).

## Pure-logic tests (JVM, in repo)

- `core/local/LocalIntelligenceTest` — fresh = cloud-powered +
  disabled; hybrid selective routing; local-only blocks cloud;
  ask-each-time; private content never silently sent out; wake/mic
  off by default; prefs codec round-trip; update never silently
  enables; honest engine states (Ready needs a passed test);
  incompatible/unsupported; removal clears preferences; failure
  explanation.
- `core/local/ModelManagerTest` — confirm-before-download state
  machine; confirmation sheet contents; unverified downloads
  disabled; SHA-256 mismatch rejects quarantine; type/provenance/
  licence/compatibility verification; removal/update states; load
  failure is Failed, never Ready; install-record codec.
- `core/learning/LearningCoreTest` — lessons after success and
  failure; app patterns without typed text; secret redaction; draft
  skill stays DRAFT until approval; feed filtering.

Result: **PASS** — parent integration run 2026-12-19: full suite
258/258 via JUnitCore including these three test classes; compile
and lint (0 errors) PASS. Device tests below remain NOT RUN.

## Device tests

**NOT RUN.** No optional engine is bundled; platform-feature tests
(Android listening/speaking/document reading) run from Settings →
On-phone AI on the Realme 15T and record their result per engine.
Owner checklist: README item 15.
