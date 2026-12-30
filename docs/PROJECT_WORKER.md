# Autonomous Project Worker + Auto-Resume (Phase 7, 0.8.0-phase7)

Spec §6 pipeline, implemented end to end in staging. No fake completion:
provider absence, uninspected files, manual QA and stale tasks are all
explicit states.

## Pipeline

`RECEIVED → INTAKE → FILE_INVENTORY → REQUIREMENTS_MODEL → RESEARCH → PLAN
→ WORK_PACKAGE → PROVIDER_SELECTION → SUBMISSION → MONITORING →
RESULT_RETRIEVAL → INDEPENDENT_QA → CORRECTION (≤2) → FINAL_PACKAGING →
REPORT → COMPLETED`, plus PAUSED / BLOCKED / WAITING_* / CANCELLED /
FAILED. Every transition is checkpointed to Room (`project_work`,
`project_events` audit) before the next stage runs, so process death
resumes from the recorded stage.

- **Intake:** title + goal + context + SAF attachments. txt/md extracted
  (2 MB/file guard, 60k chars, redacted); other types inventoried as
  UNINSPECTED with the reason, never discarded; duplicates flagged.
- **Research planner:** provider-driven questions, or the labelled
  `OFFLINE_TEMPLATE` fallback when no provider/key. One bounded research
  synthesis call; cited URLs go to the Phase 6 source ledger. URLs are
  never invented by LETSDIVE; provider text is stored as-is (redacted).
- **Acceptance criteria:** generated at intake, owner-editable in
  Projects; every edit is a new version with a required change note.
- **Work package:** versioned markdown (`work-package-vN.md`, SHA-256),
  stored in `LETSDIVE_HOME/projects/<slug>/` via SAF, or app-private
  `files/projects/<slug>/` labelled as fallback. Never overwritten.
- **Submission:** deterministic idempotency key (project + package hash)
  persisted in `project_submissions` before the provider call.
  SUCCEEDED ⇒ never resubmitted; UNCERTAIN/IN_FLIGHT ⇒ inspect-first
  block, nothing repeated; FAILED_NO_EFFECT ⇒ retry allowed.
  Execution is the verified-free provider route (Zero-Spend firewall +
  quota ledger on every call); "Run agent in apps" hands the goal to the
  existing cross-app agent loop. No external-site adapter is claimed.
- **Monitoring:** pause checked between stages, per-project lock (no
  duplicate parallel runs), stall = no progress 10 min+ (shown in UI).
- **QA:** independent deterministic evaluation of criteria
  (min-length / keyword / cites-source automated; judgement criteria are
  NEEDS_MANUAL and pause for owner approval — never auto-passed).
  Failed QA triggers a bounded correction loop (max 2) with a new work
  package version; still failing ⇒ BLOCKED, not completed.
- **Report:** evidence markdown (stage log, attachments, research,
  sources, criteria/QA, corrections, blockers) saved to
  `projects/<slug>/report.md` and viewable in-app. COMPLETED is reachable
  only via REPORT.

Provider-absent behaviour: intake → research template → work package all
complete locally, then SUBMISSION blocks with the exact reason (e.g. no
key). Adding a free key and tapping Resume continues the same project.

## Auto-resume (owner directive)

Checkpoint states are distinct: `RUNNING` (interrupted), `PAUSED_BY_OWNER`,
`STOPPED_BY_OWNER`, `DONE`, `FAILED`, `STALE`. Owner pause/stop persists
immediately and **never** auto-resumes. Only RUNNING-interrupted tasks
resume by themselves, on every Android-legal trigger:

1. App process restart / MainActivity create.
2. AccessibilityService `onServiceConnected`.
3. Overlay foreground-service (re)start.
4. `BOOT_COMPLETED` + `MY_PACKAGE_REPLACED` receivers
   (`RECEIVE_BOOT_COMPLETED` permission). Android 12+ may block
   background FGS start; then a high-priority "Tap to resume task"
   notification is posted — never silently dropped.
5. Inexact AlarmManager watchdog (30 min; no exact-alarm permission, no
   WorkManager dependency needed).

On trigger, overlay + accessibility + provider key + zero-spend quota are
verified. All present ⇒ caption "Resuming task…", pill visible, loop
resumes and re-observes before acting; uncertain external submissions
are inspect-only, never repeated. Anything missing ⇒ caption +
notification naming exactly what's missing; the task stays resumable and
the next trigger retries. Tasks interrupted longer than the configurable
window (default 24 h, `autoResumeWindowHours`) are marked STALE and
notified, not resumed. Active Project Worker assignments (not
paused/blocked/waiting) also auto-continue on the same triggers.

**Force-stop honesty:** Android blocks every auto-start path after
force-stop until the owner launches the app manually. On that next manual
launch, auto-resume fires immediately. No app can bypass this; LETSDIVE
does not claim to.

Device verification of boot/watchdog/FGS-restart paths on the Realme 15T
is NOT RUN (README step 10).
