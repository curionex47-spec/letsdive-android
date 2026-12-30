# LETSDIVE v1.5.0 — First Stable Release Report

Date: 2026-12-30. Baseline: v1.4.2-phase13 vc17 @ `c580880`, 339 tests.
Result: **v1.5.0 vc18**, prepared in local staging only. No GitHub
writes were made by this agent; the parent pushes, merges and releases.
No owner Gmail, API keys or sign-ins were used.

## Verdicts

| Gate | Verdict | Evidence |
|---|---|---|
| Compile (debug + unit tests + release) | PASS | Gradle BUILD SUCCESSFUL; 3 pre-existing deprecation warnings |
| Unit tests | PASS | **351/351**, 37 classes, JUnitCore on Gradle-compiled classes (sandbox blocks the Gradle test executor; CI runs `testDebugUnitTest`) |
| Lint | PASS | 0 errors, 30 warnings, 6 hints (benign: ModifierParameter, DrawAllocation, UseKtx, ClickableViewAccessibility, ObsoleteSdkInt, SetTextI18n, ViewConstructor) |
| assembleDebug | PASS | 14,329,819 B, SHA-256 `e81c4bf1295379906b8c89031e74d1e14207347588d0f8138f08ed7c3c003eca` |
| assembleRelease (R8 + shrink) | PASS | 1,966,584 B, SHA-256 `de2e439746d61533dede4f7efcdc75655bb53a57c75c3bbc2f081dc774ffa89c` |
| Signing | PASS | apksigner both APKs: DN `CN=LETSDIVE, O=LETSDIVE, C=IN`, cert SHA-256 `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8` |
| Package identity | PASS | aapt2: `app.letsdive` vc18 `1.5.0`, minSdk 26, targetSdk 36 |
| Secret scan | PASS | No keys/passwords/private keys in tree (only empty placeholders and a docs regex description) |
| Device behaviour (Realme) | NOT RUN | Owner device test still required; tests are not a device pass |
| Live provider / vision calls | NOT RUN | No owner keys used, by instruction |
| GitHub Actions | NOT RUN | `.github/workflows/android.yml` still blocked by GitHub App permissions; owner must add via web UI |

## Audit cycles

Three independent read-only audits (security, core/agent, UI/UX) plus
six reference-repo research reports (Mika, DeepX Jarvis, freefall,
opendroid, OpenPhoneUse, google/artemis — verdicts in
`docs/REFERENCE_REPOS.md`, clean-room, nothing copied, no NOTICE
required).

### Cycle 1 — UI / privacy copy / dead controls
False "no internet / frames stay on this phone" privacy copy corrected
everywhere (accessibility description, onboarding, settings, capture
notification, manifest, network config); dead Pause/caption/cursor
switches wired for real; stale voice-reply/speaking/version/self-test
copy removed; dead local Stop removed; Skills Delete and
custom-provider Remove confirm; editing an approved/built-in skill
returns it to DRAFT; 48dp design-system targets; gradient contrast
~5.0:1; onboarding/loading insets; capped list animation; Back chip
announces its destination; `tab!!` removed.

### Cycle 2 — Security blockers
- Review gate: the review card stamps a per-action `ownerApproved`
  token the model cannot forge (never parsed from model JSON);
  vision, FastPath and coordinate taps all pass the same gate and are
  classified by the real node under the point; an external action
  arriving unapproved is refused at execution. Self-approval removed.
- Confirmation policy: punctuation-normalised word-boundary matching;
  consent labels (Confirm/Approve/Allow/Accept/Agree/Authorize/
  Verify/Remove/Discard/Erase/Install/Enable…) review; keyboard
  submit reviews except in a positively-identified search box;
  set_text into message/compose fields reviews.
- Prompt injection: system prompt carries an untrusted-data rule;
  screen, history, skill, attachment and memory content are fenced
  as `<untrusted>` data; restored memory is forced unconfirmed with
  capped confidence.
- Vision gate: fresh non-null snapshot required before capture,
  re-checked after the frame wait (password field or package change
  aborts), frame max age 3s, no stale-cache frame ever sent; vision
  replies require `found:true`, a label, and confidence ≥ 0.35.
- FastPath: only positively-identified search fields are typed into
  (a WhatsApp compose box can never receive a query + enter);
  sponsored/promoted results excluded; word-boundary result matching;
  the search-box echo no longer counts as results.
- Bounded reads everywhere: skill-pack picker (20 MB), zip entries
  (remaining-budget cap, zip-bomb safe), GitHub fetch (cap enforced
  while reading, URL not echoed in errors, traversal/userinfo/query
  rejected, branch encoded).
- Import gate wired: AcquisitionGate REJECT saves nothing; imported
  skills always QUARANTINED; imported ids cannot overwrite built-ins.
- Custom providers: userinfo and private-network hosts refused,
  non-default ports supported end-to-end (host/port pinned in
  adapters), test/fetch results bound to the exact fields tested
  (stale results discarded), key copy corrected.
- Data wipe completed: custom providers, routing prefs, project
  files, cache, and every persisted URI grant.
- Notifications: `VISIBILITY_SECRET` on capture, pill and
  auto-resume notifications. Password contentDescription nulled at
  capture and in sanitisation.

### Cycle 3 — Core reliability
No-op tap no longer verifies as success (ScreenChanged needs a real
change or an unreadable→readable transition); voice partials block
dispatch while the owner is still speaking, Hinglish stop phrases,
bounded command queue ("stop the video" remains a task, not a stop);
provider-switch collector is run-scoped (leak fixed); agent runs off
the UI thread; run-generation token guards stop/start finalisation;
pause/resume cannot resurrect a stopped checkpoint; uncertain
submission auto-resume now notifies instead of acting (never
duplicates); gesture dispatch has a 3s timeout; no-progress and
consecutive-wait budgets protect free quota; invalid-action repair
budget resets on success; session rotation order fixed; attachment
codec rejects negative/huge lengths; Room schema export enabled and
`app/schemas/.../10.json` committed; no destructive migration
fallback anywhere.

### Repository professionalisation
README fully rewritten (275 lines): banner/poster/architecture/
animated demo SVGs in `docs/assets/` (labelled illustrations, never
fake screenshots), badges incl. 351 tests, interactive contents and
doc index, features table, mermaid diagram, install from Releases,
first-run, usage, providers/zero-spend, privacy, honest known
limitations, build/test/contributing/licence. Plus MIT `LICENSE`
(© 2026 Himesh Raj), `CONTRIBUTING.md`, `SECURITY.md`,
`CODE_OF_CONDUCT.md`, issue/PR templates, `RELEASE_NOTES_v1.5.0.md`,
CHANGELOG entry, truthful `docs/IMPLEMENTATION_STATUS.md` header,
`docs/REFERENCE_REPOS.md` six-repo verdicts. Staging tree: 256 files
(excluding toolchain/build/local.properties).

## Honest limitations / remaining

- Device + live provider/vision behaviour NOT RUN (see table).
- Whether the stable-release direction waives the merge-to-`main`
  device-test gate, and whether the repo must become public for
  Anthropic review / GitHub Releases visibility, is the owner's call.
- Owner must add `.github/workflows/android.yml` via the GitHub web
  UI (App lacks workflows permission), then verify Actions; a $0
  spending limit is advised.
- Known partials remain as documented: skill discovery policy-only,
  declarative-only plugins, 82-skill catalogue, on-device model
  downloads disabled until verified, provider catalogue status should
  be re-verified from official sources before changing the chain
  (2026-12-29 reel check corrections recorded in memory).
- UI P2 polish (pill geometry constants, bubble truncation/lifecycle,
  IME handling, status-colour contrast) partially addressed via
  cycle-1 fixes; remaining items are cosmetic and listed for a
  post-device-test pass rather than claimed fixed.
