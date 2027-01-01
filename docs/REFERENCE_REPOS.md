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

## v1.5.0 reference review (2026-12-30, clean-room)

Six public repositories were researched (README, features, UI,
architecture, licence) for the first stable release. **No code, assets,
text or branding was copied from any of them.** Ideas below were
reimplemented from LETSDIVE's own design; because nothing was copied,
no NOTICE attribution is required. Star counts are as observed on
2026-12-30 and are not maturity evidence.

### wangzan101/Mika — Apache-2.0, ~12,350 stars

Background virtual-display phone agent with a floating capsule,
steer-while-working, allow-once / allow-for-this-task cards, saved
tasks with fill-in blanks, teach-once trial skills, model failover and
a compatibility self-check.
- **Adopted (concepts):** a clear "needs you" state while a review
  card waits; steer-while-working semantics (barge-in corrections and
  queued commands already in LETSDIVE, kept and hardened); per-task
  summary in Activity History; compatibility/self-check thinking in
  Settings → Advanced; keep one provider per task where possible
  (recorded handoff on switch).
- **Rejected:** autonomous-by-default payments/calls, AI voice calls /
  TTS replies (LETSDIVE is silent by owner directive), direct
  phone-data access, Linux sandbox / mini-apps / remote MCP, paid-first
  routing, and the virtual-display mechanism itself (post-stable spike
  only; it needs wireless-debugging pairing and a large reliability
  surface).

### Dipeshkrydv/deepx-jarvis — NO licence (no reuse rights), 41 stars

Voice-first Jarvis-style assistant. No licence file means default
copyright: nothing may be reused, and its release is debug-signed.
- **Adopted (concepts only):** strict tie rejection when two controls
  match equally; single-use confirmation thinking (LETSDIVE's review
  stamp is per-action and cannot be replayed by the model); Hinglish
  stop words in voice endpointing.
- **Rejected:** 3D companions, Gemini Live duplex/TTS, loopback MCP,
  SMS/notification-listener permissions, and any code or assets
  (licence forbids reuse).

### colonelpanic8/freefall — MIT, 455 stars

Unofficial client for OpenAI Skydive: click-through ink annotations
over apps, tap ripples, draggable HUD pill, Shizuku on Android,
continuous screen-video streaming to the service.
- **Adopted (concepts):** annotation/highlight only when explaining,
  tap pulse at the exact target, minimal-by-default pill with distinct
  Pause / Stop semantics, warnings expand while routine status stays
  quiet, diagnostics/self-test without capturing the screen.
- **Rejected:** Skydive dependency (undocumented, account-gated,
  incompatible with free-provider zero-spend), continuous video
  streaming, Shizuku requirement, virtual-display/locked-phone
  operation, spoken replies, system-audio sharing.

### JMAN730/opendroid — intended Apache-2.0 (GitHub: NOASSERTION), 1,390 stars

Broad autonomous Android agent: plan-execute-verify-replan, 13
providers with failover, on-device model manager, four-tier memory,
routines. Its v1.0.9 signing-key change forced uninstalls and data
loss — LETSDIVE's permanent signing key exists precisely to avoid that.
- **Adopted (concepts):** visible plan/todo state, never fake success
  (verified / failed / needs-you outcomes), idempotency guard for
  uncertain sends, fail closed on unknown provider/model, secret
  redaction in plans/history, permission rationale, history retention.
- **Rejected:** 16-screen dashboard breadth, social-media suite,
  wake-word + TTS, behaviour-mining routines without explicit consent.

### joungminsung/OpenPhoneUse — MIT, 326 stars

Direct competitor: on-phone Android agent, accessibility + screenshot,
risk-declared actions with confirmation cards, taint tracking after
reading outside text, routines, memory tab.
- **Adopted (concepts):** deterministic confirmation backstops that
  only ever raise review (never lower it), check-then-act
  re-validation before touching, honest "outcome not confirmed"
  states, folded step history with per-action detail, mid-task
  steering with always-visible Stop, context compression for
  free-tier limits.
- **Rejected:** model-only risk judgement with no keyword backstop,
  Skydive mode, borrowed-account plan sign-in as the headline path, paid
  "fast mode" default, Gmail/Calendar connectors and remote MCP in
  v1.5 (new credential/attack surface before stability).

### google/artemis (ARTEMIS) — Apache-2.0, 19,927 stars

PC-hosted Android testing framework (ADB/scrcpy, web console, CLI,
Python SDK, MCP server), not a consumer assistant. Popular but quiet
upstream at review time.
- **Adopted (concepts):** plan with verify/assert checkpoints and a
  final check against the goal before claiming done,
  incident-until-recovered (failures stay visible in history),
  history compression with recall, doctor-style setup diagnostics
  (ready / degraded / blocked with ordered fixes), honest fallback
  reporting when a perception path degrades.
- **Rejected:** the entire host-PC model (ADB, USB debugging, Python
  host, IDE/MCP), multi-agent Pro profile latency/cost on free
  providers, unbounded turns, session video recording, ADB shell as
  an agent tool.

### Positioning

LETSDIVE's edge remains the package none of these offers: silent
voice-in with a cursor overlay showing intent, genuinely free
provider fallback with a zero-spend firewall, skills, and Activity
History as a first-class audit surface — running entirely on the
phone, no PC, no Shizuku, no paid plan required.
