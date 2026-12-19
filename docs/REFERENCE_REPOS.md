# Reference repositories — Step D decision

Recorded 2026-12-19 (Prompt §10.4, §20 Step D). Concepts were studied;
**no code was copied from any reference repository.** LETSDIVE's overlay,
cursor and automation code is clean-room reimplementation written against
the LETSDIVE spec and official Android documentation.

## LarryWg/freedive — concepts only, clean-room

- Repository: `https://github.com/LarryWg/freedive` — public, Kotlin,
  "open-source Skydive alternative for Android".
- Licence: **MIT**, © 2026 Larry Wang (verified from the repository
  `LICENSE` file on 2026-12-19). Reuse would be legally possible with
  attribution, but the decision is still clean-room (below).
- HEAD observed at first inspection: `1f0700389220e7473c3ed8615e1a20e5795a5c65`
  (2026-12-19); the repository is actively developed and HEAD has since
  moved, so any future comparison must re-record the exact commit.
- Relevant concept areas noted from the tree (module names only):
  `src/control/kotlin/dev/freedive` — e.g. AgentVision, AgentGesture,
  EditorInput, SystemNavigation. These confirm the general shape
  (vision/gesture/input/navigation separation) that the LETSDIVE spec
  already mandates in its own terms (§4-§5, §15.1).
- **Decision: clean-room reimplementation.** Reasons: LETSDIVE's
  architecture, risk policy, zero-spend firewall and evidence model
  differ materially; importing code would import unknown dependency,
  permission and behaviour surface that would each need audit; and the
  spec (§12) requires provenance/licence review per reused file, which
  is only worth paying for a component we cannot write well ourselves.
  The Phase 2 overlay/cursor was therefore written from scratch.
- If a future phase reuses any Freedive file, this document must first
  record: exact commit SHA, file paths, MIT attribution text to preserve,
  dependency impact, and security review outcome (§10.4, §12.2).

## jordanthejet/cellclaw — does not resolve, no reliance

- `https://github.com/jordanthejet/cellclaw` returned **404 Not Found**
  via the GitHub API on 2026-12-19 (repository search and direct lookup).
- No source, licence or architecture could be verified. Nothing in
  LETSDIVE depends on it, and CellBreak's proprietary app source is not
  assumed public or identical to anything (§10.4).
- If it reappears, treat it as a new candidate: verify owner, default
  branch, licence and file-level notices before any concept is adopted.

## github/github-mcp-server — not needed yet

- Reference for GitHub tool access only. The connected GitHub integration
  already covers Phase 0-2 needs; no code or dependency taken.
