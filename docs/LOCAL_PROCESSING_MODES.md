# Local Processing Modes

Settings → On-phone AI. Persisted in DataStore (`local_intelligence_v1`),
survives restart, independent reset available.

- **A. Cloud-powered (default).** Free AI keys do the thinking.
  Optional on-phone engines stay unused even if switched on; the UI
  says to pick Hybrid/Local-only to use them. Platform voice and
  document reading keep working.
- **B. Hybrid.** Per capability (listening, speaking, voice
  activity, wake word, reading documents, on-phone thinking): an
  enable switch, a preferred engine, and a rule — On this phone
  only / Phone first, cloud backup / Cloud first, phone backup /
  Cloud only / Ask me each time. Cloud backup never silently sends
  private (sensitive) content out; it asks instead.
- **C. Local-only.** No external AI APIs for these tasks. The agent
  stops before dispatch with a plain bubble and a saved checkpoint;
  chat and the project worker are blocked at the same gate.
  Cloud-only functions are labelled per capability in the UI. No
  false offline-AI claim: on-phone thinking has no model in this
  version, so thinking tasks stop honestly.

Master switch (off by default) gates all optional engines.
Performance controls (memory target, loading policy, idle unload,
battery-sensitive, background preference, CPU/GPU choice,
quality/performance) persist and apply once an engine runs.
Failure shows a plain error, keeps the checkpoint, and follows the
owner's policy (fallback only where the policy already allows it;
Ask prompts where set to ask).
