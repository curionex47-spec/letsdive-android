# LETSDIVE_HOME and persistent memory (Phase 6)

Spec §7. Memory belongs to LETSDIVE, not to any provider: it survives
provider switching, process death, and (via backup/restore) reinstall or
device migration. Hidden provider reasoning is never stored or transferred.

## Workspace (SAF)

- Owner picks a folder via `OpenDocumentTree`; the URI permission is
  persisted (`takePersistableUriPermission`, read+write) and the URI is
  stored in DataStore settings. No broad storage permission.
- `WorkspaceManager.createStructure` creates the §7.2 layout
  (`00_CORE` … `12_CACHE`, `reports`) inside the picked folder via
  DocumentsContract directly (no new dependency), plus seed files
  (`IDENTITY.md`, `SYSTEM_RULES.md`, `USER_PREFERENCES.md`,
  `SAFETY_POLICY.md`, `README.md`) **only when absent — never overwritten**.
- Status is checked live: persisted permission present + root document
  reachable. Revoked/moved access is reported with a re-pick path, never
  hidden. App-private data (Room indexes/checkpoints, Keystore-encrypted
  keys) is *not* in the public folder, and the UI says so. Uninstalling
  may remove app-private data; backups in `10_BACKUPS` are the migration
  path.

## Room schema v5 (additive MIGRATION_4_5)

New tables, existing data untouched:

| Table | Contents |
|---|---|
| `memory_entries` | kind (profile/project/semantic/episodic/procedural/preference), title, body, project, provenance, confidence, owner-confirmed flag, timestamps |
| `task_checkpoints` | runId, task, status, step, bounded redacted history, provider/model, SHA-256 checksum, updatedAt |
| `source_ledger` | URL, title, publisher, claim, confidence, accessedAt |
| `provider_handoffs` | task, from/to provider, explicit summary, createdAt |
| `projects` | name, description, status, timestamps |

Tasks, action journal, quota ledger and provider health already existed
(v1–v4); checkpoints + journal together give task/checkpoint/action
persistence.

## Retrieval and context assembly

- **Documented LIKE fallback instead of an FTS table:** an FTS4 virtual
  table migration could not be device-verified in this environment, and a
  wrong FTS migration would break upgrades on the owner's phone. Search
  therefore narrows with SQL `LIKE` / recent-500 and ranks with the pure,
  unit-tested `MemorySearch` token scorer (title > project > body, prefix
  match, owner-confirmed boost, recency tiebreak). No cloud embeddings;
  core memory never depends on a provider.
- `ContextAssembler` injects only task-relevant entries into the agent
  prompt: max 8 entries, max 2,400 chars, redacted, provenance-labelled
  ("owner-confirmed" vs "inferred"). The agent loop appends this block to
  every step prompt; it never dumps the whole store.

## Checkpoints and resume

- The agent runner writes a checkpoint **before the first step and after
  every step** (journal callback), plus a final checkpoint, an episodic
  memory entry and a provider handoff on completion.
- `ResumePolicy`: RUNNING/PAUSED/STEP_LIMIT/STALLED/LOOP_DETECTED/FAILED
  checkpoints are resumable; DONE/STOPPED are not. Resume hands the loop a
  bounded redacted history with an explicit "re-observe, do not repeat
  completed external actions" marker. The Memory screen surfaces an
  interrupted task with Resume/Discard. Process death therefore loses at
  most the in-flight step, never the task state.

## Secrets and redaction

- `MemoryRedactor` (provider-key shapes + password/OTP/PIN assignments +
  card-shaped digit runs + token/secret assignments) scrubs every entry
  before storage, every context block before prompting, every checkpoint
  history line, and every backup file before zipping.
- API keys are never in Room, memory, exports or logs; they stay in the
  Keystore-backed store and are excluded from backups by construction.

## Export / backup / restore

- Backup = zip (`java.util.zip`, no new dependency) of user-readable
  files (`01_MEMORY/memory.md` + `memory.json`, `03_TASKS/tasks.md`,
  latest checkpoint, source ledger, README) plus `manifest.json` with
  format version, creation time and a SHA-256 per file.
- Export targets: owner-picked file (`CreateDocument`) or
  `LETSDIVE_HOME/10_BACKUPS/`.
- Restore: `BackupArchive.inspect` verifies **every** checksum, rejects
  path traversal (`..`, absolute, backslash), unlisted/missing files,
  unsupported format versions and oversize entries/archives, and returns
  a preview. Nothing is applied until the owner confirms the preview;
  a failed verification cannot be restored. Import keeps existing memory
  (entries are added, provenance marked "(restored)").
- Pure-logic round-trip, tamper and traversal cases are unit-tested.
  Restore into a clean install on device: **NOT RUN** (owner procedure,
  README step 9).

## Memory review UI

Bottom-nav **Memory** destination: workspace status/pick/verify,
interrupted-task resume, backup/restore, handoff generation, and stored
memory search with add / correct / delete (confirmation), each entry
showing kind, provenance, confirmed/inferred and date (§2.9J).
