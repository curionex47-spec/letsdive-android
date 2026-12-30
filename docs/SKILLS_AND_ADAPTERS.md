# Skills, app adapters and learning (Phase 8, 0.9.0-phase8)

Spec §11 + §16 Phase 8. Skills are **data, never code**: a matched guide is
injected into the agent prompt (bounded 2,400 chars) and every step is still
observed, executed through the AutomationEngine and verified. Screen truth
wins over the guide.

## Skill schema (versioned)
`SkillDefinition`: id (slug), name, version, purpose, triggers/intent,
targetApp, preconditions, steps (≤40), selectorStrategy, risk
(LOW/MEDIUM/HIGH), verification, failureRecovery, permissions, provenance,
trust, lastValidatedAt, success/failure counts. `SkillValidator` rejects bad
schema and smuggled content (shell/curl/URLs/password/OTP/API-key strings) —
malicious skill packs cannot instruct exfiltration (§12).

Trust states: `BUILT_IN`, `APPROVED` (usable) · `QUARANTINED` (imported,
unreviewed), `DRAFT` (learned proposal), `STALE` (adapter drift),
`DISABLED`, `REJECTED` (never matched/injected).

## Built-in guides (data, not hardcoded flows)
`builtin.open-app-and-search`, `builtin.compose-and-review-send` (HIGH risk,
stops at review card), `builtin.settings-toggle`, `builtin.file-attach`.
Seeded into Room v7 `skills` on first open; owner edits bump version.

## Import/export + quarantine
Pack format `LETSDIVE-SKILL-PACK v1` + SHA-256 checksum line; tamper/corrupt
rejected. Import (SAF picker) always lands **QUARANTINED**; Skills tab
Approve/Reject/Edit/Disable/Delete. Export via SAF create-document or to
`LETSDIVE_HOME/04_SKILLS/skills-export.txt`. Markdown rendering available
(`SkillPack.markdown`).

## Learning
A DONE agent run distils its step captions (redacted, deduped, ≥3 steps)
into a `DRAFT` skill proposal. Never auto-activated — owner approves in
Skills. One success does not create trust (§11.2).

## App adapters + drift
Room v7 `app_adapters`: package, label, capabilities, known selectors,
lastVerified, selector hits/misses, stale flag. The agent journal records a
hit/miss per step for the foreground package. Drift rule: ≥8 samples and
≥50% miss rate ⇒ adapter STALE and dependent usable skills marked STALE
(cannot silently control). Skills tab shows adapters; Revalidate resets
counters after owner check, then stale skills are re-approved manually.

## Roles + locks (§11.3)
Planner/Researcher/Executor/Reviewer/Recovery prompt modes
(`RolePrompts`) with a single-executor `RoleLock`: only one role acts or
submits at a time; non-holder release is a no-op. Shared task DB, journal
and quota already exist from earlier phases.

## Honest limits
- Device behaviour NOT RUN (Realme): matching quality, drift recording and
  Room v6→v7 migration need owner device evidence (README step 11).
- Adapter known-selectors are recorded structurally; per-app selector
  curation grows from real runs, not invented data.
