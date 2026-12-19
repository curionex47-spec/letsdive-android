# LETSDIVE — Repository Reconnaissance (Step A, read-only)

Date: 2026-12-19 (Asia/Kolkata) · Prompt: LETSDIVE Ultra Master Execution Prompt v1.0
(1,917 lines, SHA-256 `9e1f79506fa593bd53264cbe39467bd427b3d748c465751c3a1f2505b160f26d`, read in full)
Roadmap v6 file: **not present** in the repository and not separately uploaded — the prompt
is being used as the expanded execution specification, per its own fallback rule. A roadmap
copy must not be fabricated; `docs/LETSDIVE_MASTER_ROADMAP_V6.md` will state this honestly
until the owner supplies the original.

## ⚠️ Repository identity discrepancy (owner decision required before any write)

- Owner instruction named the target repository **`LETSDRIVE`**.
- Live GitHub check (authenticated as `curionex47-spec`, id 365341371): **no repository
  named LETSDRIVE is accessible** (`search_repositories "LETSDRIVE user:curionex47-spec"`
  → 0 results).
- Accessible repositories (2): `curionex47-spec/letsdive-android` (private, created
  2026-12-19T08:02:09Z) and `curionex47-spec/Fable-Pagoda` (public).
- `ELARUNE-Worldweave` is still not re-selected for the GitHub App (unchanged from earlier today).
- Working assumption, **not yet acted on**: `letsdive-android` is the intended target
  (created today, private, product-matching name). No file has been written to any
  repository. Per the prompt ("verify exact owner/name; do not guess"), owner confirmation
  is required before Step B/C writes, baseline branch, or any push.

## Verified state of curionex47-spec/letsdive-android

| Item | Evidence |
|---|---|
| Visibility / default branch | private / `main` |
| HEAD commit | `ae93afd5a7fb3024d378401405671e09d566b9fa` "Initial commit", 2026-12-19T08:02:11Z, author curionex47-spec |
| Root tree | exactly one file: `README.md` (18 bytes, blob `e35877b6656446707e729de7a120663d59002ace`, content `# letsdive-android`) |
| Source / build / manifest / CI | none — empty project, nothing to preserve beyond the initial commit |
| Issues / PRs | 0 / 0 |
| Roadmap v6 in repo | absent (code search: 0 results) |

Baseline: the initial commit `ae93afd…` is the recoverable baseline. A
`baseline/phase-0` branch/tag will be created from it only after owner confirmation.

## Muse capability map (tested, not assumed)

- GitHub read: **PASS** — `get_me`, `search_repositories`, `get_file_contents`,
  `list_commits`, `list_issues`, `list_pull_requests`, `search_code` all executed live.
- GitHub write: tools advertised (`create_branch`, `create_or_update_file`, `push_files`,
  `create_pull_request`, issue write); each write requires fresh owner approval.
  Snapshot push supports ≤2,000 UTF-8 files / 16 MiB, no deletions/binary/symlinks/tags —
  so binary assets (PNG icons, APKs) cannot be pushed that way; vector (SVG/XML) sources can.
  Write path itself: **NOT RUN** yet (blocked on repo confirmation).
- Actions: no MCP tool to trigger/inspect workflow runs was advertised; workflow files can
  be committed, runs would need owner/GitHub-UI verification. **NOT RUN.**
- Local VM: Python 3.12, git 2.43, 4 CPU, ~149 GB free disk; **no Java, Gradle, Kotlin,
  Android SDK or adb installed**. Network to dl.google.com and services.gradle.org verified
  reachable, so a local JDK 17 + Android SDK install under `~/workspace` is viable for
  real builds/tests without a PC/VPS. Install + first build: in preparation, not yet PASS.

## Toolchain / cost verification (official sources, 2026-12-19)

- Current stable AGP is the **9.5 line** (9.5.3 current release; 9.6/9.7 are preview/canary
  and will not be used). AGP 9.5 requires **Gradle 9.6.0 minimum, JDK 17**, supports API 37.
  Source: developer.android.com AGP release notes / API reference.
- Exact Kotlin/Compose versions must be pinned as a mutually compatible set and proven by
  an actual build; a slightly older proven-stable set is preferred over an unproven latest.
- GitHub Actions on GitHub Free (personal): **$12/month included compute** for private-repo
  standard runners + 500 MB storage (docs.github.com billing reference; older pages state
  2,000 min/month). Either way it is a finite free quota, **not unlimited** — workflows must
  be lean (manual + push-to-main only, caching, short retention) and the owner should keep
  the account spending limit at $0 so quota exhaustion stops builds instead of billing.
  Owner's actual plan/spending-limit setting: **not verified** (not visible via connector).

## Reference repositories (Step D, initial)

- `LarryWg/freedive`: exists, public, Kotlin, default `main`, HEAD
  `1f0700389220e7473c3ed8615e1a20e5795a5c65` (2026-12-19), **MIT licence** © 2026 Larry Wang.
  Reuse legally possible with attribution; no code copied. Deeper module inspection pending.
- `jordanthejet/cellclaw`: **404 Not Found** via GitHub API on 2026-12-19 — does not resolve
  as a public repository. No reliance on it; clean-room reimplementation is the default.
- `github/github-mcp-server`: not yet inspected (not needed for Phase 0/1).

## Gate summary

| Gate | Result |
|---|---|
| Prompt read in full | PASS |
| Exact repo identity | FAIL as named (LETSDRIVE not found) / candidate verified: curionex47-spec/letsdive-android |
| Existing code preserved | PASS (nothing overwritten; repo untouched) |
| Baseline branch/tag | BLOCKED — awaiting owner repo confirmation |
| Build pipeline / APK | NOT RUN — no project exists yet; local toolchain install in preparation |
| Real-device (Realme 15T) test | NOT RUN — Android version/API/RAM still to confirm from device |

## Next concrete steps

1. Owner confirms `curionex47-spec/letsdive-android` as target (or selects the correct repo
   in the GitHub App if LETSDRIVE exists under another name/account).
2. Create baseline branch from `ae93afd…`, commit this report + Phase 0 docs on a feature branch.
3. Deliver Phase 0/1: original logo + brand guide, design tokens, Compose app shell
   (onboarding, home composer, task list with real local persistence, settings, light/dark,
   reduced motion), zero-spend/risk/state-machine core logic with unit tests, lean Actions
   workflow — then build, test, and report with evidence before Phase 2 (overlay/cursor).

---

## Update — 2026-12-19 (owner confirmation)

The owner confirmed `curionex47-spec/letsdive-android` **is** the target
repository. Branches `baseline/phase-0` and `muse/phase-0-1-shell` were
created from `ae93afd…`; `main` is untouched. Phase 0/1 work was prepared
in local staging and reviewed before any snapshot push to
`muse/phase-0-1-shell`. The Gradle wrapper jar is a binary and cannot go
through a text snapshot push; CI regenerates it (see
`.github/workflows/android.yml`) and `docs/ARCHITECTURE.md` documents how
the owner/CI obtains it.
