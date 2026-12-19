# LETSDIVE — Master Product & Engineering Roadmap

**Document:** Consolidated Master Roadmap  
**Version:** 6.0  
**Updated:** 19 December 2026  
**Status:** Product specification and phased implementation plan — not a claim that the application is already built  
**Primary target:** Android phone  
**Development workflow:** Meta Muse on iPad, GitHub for source control and collaboration, Android device for real-device testing  
**Operating-cost goal:** Build and operate using free tools and free quotas only; paid usage must be technically blocked by default

---

## 1. Product definition

**LETSDIVE is an autonomous Android assistant and task-execution workspace.** The user gives it an outcome, an assignment, or a bundle of files once. LETSDIVE plans the work, researches, uses suitable apps and services, performs the steps it is legitimately able to perform, monitors long-running work, checks the outputs, fixes defects through further iterations, preserves the work, and reports what is actually complete.

The product combines two complementary ideas:

- **Freedive-style interaction:** a small floating entry point, visible cursor/action feedback, screen awareness, gestures, annotations and fluid phone control.
- **CellBreak/CellClaw-style automation:** deeper cross-app workflows, action execution, task continuation and structured automation.

The goal is not to copy either product blindly. LETSDIVE should combine their useful capabilities behind one coherent, reliable, user-controlled system and add a persistent memory and autonomous project-worker layer.

**Core promise:** “You give the assignment once. LETSDIVE owns the process.”

This promise is bounded by actual Android permissions, app restrictions, provider quotas, network availability and the security of the user's accounts. LETSDIVE must never claim it can bypass CAPTCHAs, biometrics, MFA, operating-system consent, app protections or other security controls.

## 2. Non-negotiable product principles

1. **Autonomy with honest boundaries.** Complete ordinary, reversible tasks without repeatedly interrupting the user. Pause for system consent, authentication, high-risk operations, irreversible changes or anything the app cannot lawfully or technically perform.
2. **Low latency first.** Cursor movement, local feedback, known gestures and deterministic actions must not wait for a cloud model response.
3. **One persistent LETSDIVE identity.** Memory, skills, task state, app guides, user preferences and evidence belong to LETSDIVE, not to whichever AI provider is currently selected.
4. **Provider independence.** The app must be able to change or fail over between eligible providers without losing its task state or history.
5. **Free-only enforcement.** No paid calls, auto-top-ups, paid fallbacks, surprise subscriptions or silent conversion to paid usage. Unknown pricing means the route is disabled.
6. **Evidence-based completion.** A prompt being submitted, an API returning HTTP 200, a button existing, or a build finishing is not proof that the requested outcome works.
7. **Recoverability.** Persist checkpoints and action evidence so tasks can resume after app closure, network loss or process death without accidental duplicate submissions.
8. **Privacy by design.** Do not send passwords, OTPs, payment details, private notifications or sensitive files to external AI providers unless the user has explicitly authorised an appropriate, documented data route.
9. **User ownership.** The user can inspect, export, back up, pause, cancel and delete LETSDIVE data and task history.
10. **Real-device verification.** A successful code build is not enough. Test on the actual target phone and document performance and permission behaviour.

## 3. User and operating constraints

- The primary app target is the user's Android phone, currently a **Realme 15T**.
- The user has an **iPad** for Meta Muse-based planning and development workflow.
- There is **no PC and no VPS** available as part of the normal development setup.
- The project should avoid requiring a paid IDE, paid cloud runner, paid API, VPS or subscription to remain usable.
- The GitHub repository is the source-of-truth for code, issues, releases and build history.
- GitHub Actions may be used for APK builds and automated tests where the applicable free allowance permits it. Workflow minutes, artifact retention and public/private repository conditions must be checked before relying on them. Do not enable paid runners or paid services.
- iPad is the development/control device in the current plan; an iPad/iOS version is a separate future scope. iOS does not expose Android-equivalent unrestricted cross-app accessibility automation, so feature parity must not be promised.

## 4. Main user experience

### 4.1 Minimal floating assistant

- Keep the floating assistant icon **small, minimal and unobtrusive**, matching the previously supplied reference video.
- Do not use a large bubble, oversized voice orb, persistent dashboard, or permanent full-screen overlay.
- Tapping the icon expands the assistant controls; collapsing it returns to the minimal icon.
- The icon may show a restrained status indicator for listening, working, paused or needing attention, without becoming visually distracting.
- Allow user-configurable placement and opacity where Android permits it.

### 4.2 Separate action cursor and annotations

- Render the action cursor/pointer separately from the floating assistant icon.
- Show the cursor, tap pulse, swipe trail, focus ring, highlight, circle or annotation only when an action is happening or when the user asks to inspect an action.
- Support visible taps, long presses, swipes, scrolling, text entry focus and touch-path feedback.
- Support drawing/circling/underlining UI regions to explain an issue or show where LETSDIVE intends to act.
- Do not keep the cursor or annotation layer permanently visible when idle.
- Provide adjustable cursor appearance, size, animation and visibility.

### 4.3 Screen understanding

- Read visible UI text and understand layout and screen state.
- Prefer Android Accessibility node/window information for semantic UI structure where available.
- Use screen images/vision as a fallback for custom-rendered UI, inaccessible content, diagrams or layout understanding.
- Combine accessibility events, visible text and selective image analysis rather than uploading a full screenshot for every single action.
- Keep a clear distinction between observed facts, inferred targets and uncertain guesses.

### 4.4 Voice is optional — silent automation is the default

Provide three interaction modes:

- **Silent mode (default):** automation uses no unnecessary speech. The user can type or submit an assignment and LETSDIVE works quietly.
- **Conversational mode:** user can speak naturally and receive spoken responses.
- **Live Narrator mode:** LETSDIVE gives brief progress updates while a task is running.

Voice input and voice output must be independently configurable. Completion announcements are optional. Voice must never become a dependency for ordinary automation and must not slow the action engine.

### 4.5 Task interface

The main screen should provide:
- A simple task/assignment input.
- Attachment support for TXT, Markdown, PDF, image, ZIP and common project files, subject to storage and file-size limits.
- A task status view showing current phase, current app/provider, last verified checkpoint, blockers and next intended action.
- Pause, resume and cancel controls.
- An evidence/activity timeline that records what LETSDIVE actually observed and did.
- A final deliverables section with file paths, previews, verification results and known limitations.

## 5. Android automation engine

### 5.1 Required capabilities

- Launch and switch between installed apps using supported Android intents and UI mechanisms.
- Read screen content and Accessibility UI nodes when permission and app exposure allow it.
- Tap, long-press, swipe, scroll, enter text, select controls and navigate ordinary app workflows.
- Use browser workflows for websites and web applications.
- Copy, move, rename and organise files through appropriate Android storage interfaces.
- Detect app transitions, loading indicators, dialogs, errors, keyboard changes and completion states.
- Maintain a visible action trail when requested and a machine-readable internal action journal.

### 5.2 Permission and operating-system model

The onboarding flow should explain and request only the permissions required by enabled capabilities, including where applicable:

- Accessibility Service access for UI inspection and supported actions.
- Display-over-other-apps permission for the floating icon and cursor overlay.
- Screen-capture consent through Android MediaProjection when visual screen capture is required.
- Microphone permission only when voice input is enabled.
- Notification permission for visible task status and recovery notifications.
- File/document access through Android Storage Access Framework and user-selected folders.
- Battery/background execution exemptions only when genuinely needed and available on the device.

Provide a clear **Full Autopilot** configuration that remembers the user's choices and avoids repeatedly asking for the same app-level approval where Android allows it. It must not claim to grant all system permissions in one action or bypass Android consent. Screen-capture sessions, some protected apps, OEM power controls and Android-version-specific restrictions may require renewed user action.

### 5.3 Safe autonomy policy

Classify actions:

- **Low risk:** navigation, opening ordinary screens, search, scrolling, reading public content, preparing drafts, copying non-sensitive text and reversible UI changes. These should run with minimal interruption when permissions are granted.
- **Medium risk:** sending ordinary messages, publishing content, editing shared files, submitting forms or making changes visible to others. Use an explicit user policy and confirmation settings; default to confirmation until trust controls are mature.
- **High risk / sensitive:** payments, purchases, money transfers, deleting important data, changing account security, sharing credentials, accepting legal agreements, account closure, irreversible publication, or actions involving medical/legal/financial decisions. Require a user confirmation at the point of action; some actions should remain manual-only.

Never automate entering or disclosing passwords, OTPs, recovery codes or payment credentials to an external AI model. LETSDIVE may guide the user to complete secure authentication directly in the trusted app, then resume once the user returns.

### 5.4 Reliability and recovery

- Use an explicit action state machine: observe → plan → validate target → act → wait for state change → verify → checkpoint.
- Prefer semantic selectors and stable UI identifiers over raw screen coordinates.
- Use coordinates only with a recent screen observation and a confidence check.
- Re-observe after navigation, loading, orientation changes, keyboard transitions, popups or layout shifts.
- Give each logical action an ID and record its intended effect, preconditions, evidence and result.
- Detect uncertain action completion before retrying. Do not double-tap submit, send, purchase, upload or commit buttons just because an acknowledgement was delayed.
- Use bounded retries with backoff for transient failures; stop retrying invalid credentials, permission denials, unsupported routes and permanent errors.
- Persist task checkpoints before and after important actions.

## 6. Low-latency architecture

Latency is a first-class requirement, not a later polish item.

### 6.1 Local fast path

Keep deterministic and visual feedback local:
- Floating icon animation and expansion/collapse.
- Cursor drawing, tap pulses and gesture trails.
- Known gesture execution once a valid target and permission are available.
- Local UI state changes, task progress rendering, event logging and checkpoint writes.
- Common app-guide lookup and cached deterministic actions.

These should not wait for a model/API round trip.

### 6.2 AI reasoning path

Use an AI provider for tasks that actually need interpretation, planning, code reasoning, research synthesis or ambiguous visual understanding. Avoid sending one screenshot and making one provider call for every individual tap.

Preferred design patterns:
- Event-driven Accessibility observation.
- Reuse stable screen state until a meaningful UI event occurs.
- Adaptive visual sampling rather than constant maximum-rate screenshots.
- Streaming responses and early partial plans where safe.
- Warm provider connections and bounded context reuse.
- Cache app navigation patterns and validated workflows.
- Batch related read-only observations when possible.
- Local rules for predictable app workflows; model escalation for unknown or ambiguous states.

### 6.3 Initial engineering targets (targets, not guarantees)

- Local pointer and overlay feedback: aim for under 100 ms on a responsive device.
- Cursor animation: target up to 60 FPS when the device can sustain it.
- Visual sampling: use adaptive sampling; a rough 5–15 FPS range may be useful for live visual tasks, but reduce it when idle or when accessibility events provide enough information.
- Track time-to-first-token, time-to-first-action, total task duration, screen-analysis cost, API latency and P50/P95 latency.
- Measure on the Realme 15T. Do not describe targets as achieved until logs demonstrate them.

## 7. Autonomous Project Worker — the central differentiator

This system turns LETSDIVE from a phone controller into an autonomous task/project worker.

### 7.1 Assignment intake

The user may give a complete objective in one message or attach a TXT/MD/PDF/ZIP/project bundle. LETSDIVE must:
- Identify the requested outcome, constraints, required deliverables and acceptance criteria.
- Inspect supplied files and create an inventory before modifying anything.
- Identify unknowns and resolve them through research where possible.
- Separate essential blockers from details it can decide safely itself.
- Create a persistent task record and plan before execution.

### 7.2 Research stage

Research may include:
- Official documentation and product manuals.
- GitHub repositories, source files, issues and pull requests.
- Relevant technical websites, standards and release notes.
- Community reports and Reddit discussions when user experience or community consensus matters.
- AI provider/model directories and model comparison resources.
- Alternative apps, websites, tools, APIs, libraries and assets.

Research rules:
- Prefer official primary sources for capabilities, quotas, APIs and licenses.
- Record source URL, access date, claim supported, confidence and important caveats.
- Compare event date with publication date for news.
- Check repository licenses, file-level licenses, attribution requirements and dependency licenses before reusing code/assets.
- Do not treat an unverified snippet or search result as confirmed behaviour.
- Save research notes and the final evidence-based recommendation into the task workspace.

### 7.3 Prompt and work-package preparation

Before handing work to an external AI tool or coding agent:
- Produce a complete task prompt with context, goals, constraints, acceptance criteria and expected file outputs.
- Attach only the necessary input files and references.
- Version prompts and keep earlier versions.
- Maintain a change log explaining why a prompt was revised.
- Save the prompt and supporting files inside the task folder.

### 7.4 External AI/app execution

LETSDIVE should be able to work with permitted AI apps/websites through dedicated adapters. The adapter should be responsible for:
- Identifying the current app/site and logged-in state.
- Selecting the correct model or tool when the interface exposes it reliably.
- Uploading the correct prompt and required files.
- Submitting only once unless evidence proves the first submission did not occur.
- Recording the submission identifier, visible acknowledgement and timestamp.
- Monitoring the active task and recognising completion, failure, timeout or stalled progress.
- Retrieving the resulting response and files.

Do not assume every provider exposes the same controls. Some sites may block automation, hide model selection, require renewed login or use anti-bot checks. Respect site terms and do not bypass CAPTCHAs or access controls.

### 7.5 Parallel work while waiting

While an external AI task runs, LETSDIVE should use time productively where safe:
- Continue independent research.
- Inspect other provided files.
- Prepare test cases or acceptance checklists.
- Verify licenses and dependencies.
- Prepare a separate non-conflicting work package.
- Wait using event/polling schedules appropriate to the provider, without flooding it with repeated requests.

Parallel tasks must not overwrite each other's outputs or cause duplicate external submissions.

### 7.6 Stalled-task detection and continuation

- Detect no-progress intervals using provider-specific signals rather than an arbitrary universal timeout.
- Distinguish slow generation, a loading screen, a failed request, expired login, a disconnected network and a genuinely stalled UI.
- Preserve current task state and last known provider response.
- Resume the existing task/session when possible.
- If continuation is impossible, create a context handoff containing the saved assignment, actions already taken, outputs received, unresolved questions and next steps.
- Avoid submitting a second copy of a request until the first submission state is known.

### 7.7 Independent quality review

Treat the output as untrusted until checked. LETSDIVE should:
- Open and inspect generated files rather than relying only on the AI's completion message.
- Read code and configuration files; validate required paths and expected contents.
- Preview images, documents and other visual deliverables where supported.
- Run available builds, tests, linting, static checks or safe simulations.
- Compare each deliverable to the original acceptance criteria.
- Record defects with reproducible evidence.

### 7.8 Automatic correction loop

When the output fails review:
1. Identify each defect and its evidence.
2. Prioritise the defects by severity and dependency.
3. Prepare a focused correction prompt that includes the exact file/behaviour and acceptance test.
4. Submit to the same or a more suitable provider.
5. Monitor and retrieve the revision.
6. Re-inspect the changed output and rerun relevant tests.
7. Repeat until acceptance criteria pass, a hard blocker is reached, or the configured iteration/resource budget is exhausted.

Do not loop forever. Use iteration budgets, quota budgets, provider failure limits and explicit stop conditions. If a blocker requires user access or approval, report the smallest user action needed.

### 7.9 Completion report

A task is complete only when LETSDIVE can report:
- Requested objective and acceptance criteria.
- Deliverables produced and their exact saved locations.
- Tests and inspections actually performed.
- Pass/fail results and evidence.
- Sources or licenses relevant to reused material.
- Remaining defects, limitations or actions the user must take.
- Provider/API usage and whether any free quota limit was reached.

Never claim a task is fully complete when important verification remains outstanding.

## 8. Persistent memory and LETSDIVE_HOME

### 8.1 Ownership and portability

Memory belongs to LETSDIVE, not Gemini, Groq, OpenRouter, or any other AI provider. Changing the selected provider must not erase:
- User preferences and stable profile facts.
- Active task state, checkpoints and action evidence.
- Completed task history and verified outputs.
- Skills, reusable procedures and app navigation guides.
- Research notes, source references and project context.
- Prompt versions and quality-review outcomes.

Do not attempt to transfer a provider's hidden chain-of-thought. Transfer explicit task state, saved facts, summaries, source evidence and next actions only.

### 8.2 Proposed user-visible workspace

Create a dedicated `LETSDIVE_HOME` workspace with a structure similar to:

```text
LETSDIVE_HOME/
  00_CORE/
    IDENTITY.md
    SYSTEM_RULES.md
    USER_PREFERENCES.md
    SAFETY_POLICY.md
  01_MEMORY/
    PROFILE/
    PROJECTS/
    SEMANTIC/
    EPISODIC/
    PROCEDURAL/
  02_SESSIONS/
    conversations/
    provider_handoffs/
  03_TASKS/
    active/
    completed/
    failed/
    checkpoints/
  04_SKILLS/
    built_in/
    user_created/
    imported/
  05_APPS/
    app_guides/
    adapter_profiles/
  06_WORKFLOWS/
  07_KNOWLEDGE/
    research/
    references/
  08_ATTACHMENTS/
  09_LOGS/
    actions/
    errors/
    performance/
  10_BACKUPS/
  11_CONFIG/
    providers/
    permissions/
    quotas/
  12_CACHE/
```

The exact physical location should be selected through Android Storage Access Framework where possible, so the user can choose and inspect the workspace. Keep private indexes, databases, tokens and internal checkpoints in app-private storage, linked to the user-visible workspace. Explain that uninstalling the app can remove private app data unless the user has exported/backed it up.

### 8.3 Memory architecture

- Use a local structured store such as SQLite for tasks, settings, app guides, source references and action journals.
- Use full-text search and optionally local embeddings for retrieval.
- Retrieve only relevant memory for a task; do not send the entire workspace to every provider.
- Adapt summaries and context size to the selected model's context window.
- Keep facts with provenance, timestamps, confidence and user-editable status.
- Resolve conflicting memories by recency and source confidence, and ask only when an essential conflict cannot be resolved safely.
- Allow memory review, export, correction and deletion.
- Cloud embedding services are optional; core memory must still work locally.

### 8.4 Secrets and imported skills

- Store API keys and credentials in Android Keystore-backed or otherwise protected storage.
- Never write secrets into plain Markdown files, prompt history, logs or model context.
- Redact secrets from crash reports and diagnostic exports.
- Treat imported scripts, skills, APKs and shell commands as untrusted until inspected.
- Require an explicit review/approval path before executing imported code or granting broad access.

## 9. AI provider ecosystem and free-quota control

### 9.1 Provider manager

Build a capability-based provider registry rather than hard-coding one provider as the whole AI engine. Each provider adapter should declare:
- Provider name, base URL and supported authentication method.
- Available models and exact model IDs.
- Capabilities: text, reasoning, vision, tool calling, structured output, streaming, embeddings, reranking, speech input/output or transcription.
- Supported regions and account eligibility.
- Published free quotas, rate limits, reset windows, trial expiry and billing conditions.
- Data retention/training terms and any privacy restrictions.
- Reliability, latency and current health.
- Last verified date and source references.

### 9.2 Providers and services to investigate

These names are a research shortlist from the planning discussions, **not a promise that each is currently free, available in India, open for new signups or suitable for production**. Re-check official pricing, terms, quotas, endpoint support, region restrictions and card requirements immediately before integration.

**General LLM/API candidates:**
- Google Gemini API.
- Groq.
- SambaNova.
- OpenRouter free-model routes.
- Cloudflare Workers AI.
- Z.AI / GLM.
- Cohere.
- OpenTyphoon.
- Requesty.
- AnyAPI.
- Merkium.
- LLM7.
- Api.Airforce.
- UnoRouter.
- Other genuinely free providers discovered during later research.

**Speech and voice candidates:**
- Gemini Live API.
- Groq Whisper/transcription.
- Azure Speech free tier.
- Cartesia.
- ElevenLabs free tier.
- Deepgram trial/credits.
- AssemblyAI trial/credits.
- Gladia trial/credits.
- Sarvam trial/credits.
- AWS Transcribe and Polly free-tier eligibility.
- Local Android speech APIs and on-device engines.

**Memory, embedding and reranking candidates:**
- Jina AI.
- Cohere Embed/Rerank.
- Cloudflare Workers AI.
- Local embeddings and SQLite full-text retrieval.

**OCR and document extraction candidates:**
- Google Cloud Vision free-tier eligibility.
- OCR.space.
- Android ML Kit and on-device OCR.
- Local document parsers and OCR engines where practical.

**Local/offline engines to evaluate:**
- sherpa-onnx.
- Vosk.
- whisper.cpp.
- Piper.
- Silero VAD.
- openWakeWord.
- Android SpeechRecognizer.
- Google ML Kit.
- ONNX Runtime.

**Time-limited or one-time trial leads:**
- Deepgram, AssemblyAI, Gladia, Sarvam, Cerebras, Alibaba Cloud Model Studio, NVIDIA NIM and Scaleway. Credits, eligibility, duration and permitted use must be verified; one-time trials must not be mistaken for permanent free service.

### 9.3 Quota registry and billing firewall

The earlier research notes contained example quota figures for some providers, but free-tier limits change frequently and may vary by model, region, account age and endpoint. Treat old numbers as leads only. Before enabling any provider, verify current limits from an official source and record:
- RPM/RPD/TPM/TPD or equivalent limits.
- Daily, weekly and monthly reset times and timezone.
- Trial-credit balance and expiry where applicable.
- Per-model and per-endpoint exceptions.
- Whether billing details or a card are required.
- What happens after quota exhaustion.

Required controls:
- **Zero-spend mode enabled by default.**
- Paid models/routes disabled, even as fallback.
- No auto top-up, paid overage or automatic plan upgrade.
- Unknown pricing or unclear billing behaviour means disabled.
- Enforce per-provider and global budgets locally before each request.
- Track requests, tokens, audio minutes, image units and estimated quota usage.
- Stop safely when a free allowance is exhausted and explain when it resets if known.
- Do not circumvent rate limits, create extra accounts to evade caps or abuse promotional trials.
- Provide a visible provider status page with free quota remaining when the provider exposes reliable data.

### 9.4 Routing policy

- Select a provider based on capability, privacy, free quota, latency and task complexity.
- Use small/fast models for simple classification and app-state interpretation.
- Reserve stronger reasoning/vision models for architecture, complex research and difficult debugging.
- Use a separate speech provider only when voice is enabled and the route is free under the user's rules.
- Keep provider-neutral task schemas and memory so a route can be changed without losing the task.
- Do not send sensitive content to a provider just because it is available for free.

## 10. Research, source repositories and reusable code

### 10.1 GitHub repository access from Muse

The development workflow uses Meta Muse connected to GitHub. A repository being selected in Muse and a GitHub App being authorised to access a repository are related but distinct concepts. Document both explicitly.

**To change which repositories the Muse GitHub App is allowed to access:**
1. Sign in to the correct GitHub account.
2. Open GitHub **Settings** → **Applications** → **Installed GitHub Apps**.
3. Open the Muse app and choose **Configure**.
4. Under repository access, choose **Only select repositories** where practical.
5. Add the intended LETSDIVE repository and save.
6. Return to Muse and explicitly specify `OWNER/REPOSITORY` as the target for the task.
7. Ask Muse to verify access using a read-only check: confirm repository identity, default branch, root files and README. Do not make changes during the access test.

Grant least-privilege access. Do not grant access to all repositories unless there is a clear need and the user explicitly chooses that setup. Removing a repository from the app's access list must not be confused with deleting the repository itself.

### 10.2 Inspect repositories without full cloning

LETSDIVE's development workflow should support targeted inspection of public source repositories without requiring a complete local clone for every investigation.

Preferred source-inspection actions:
- List a repository's directory tree.
- Open actual source files, configuration files, manifests and build files.
- Search for functions, classes, services, permissions and implementation patterns.
- Follow relevant imports/dependencies to understand how a feature works.
- Compare versions, issues and pull requests.
- Identify the smallest relevant file/module set for reuse.

The GitHub connector may provide repository-tree, file-content and code-search operations; verify the exact tools and access available in the current Muse session. Reading a repository is not identical to being able to copy files directly into another repository. Test the actual transfer/commit capability on a separate branch before relying on it. If direct cross-repository copying is unsupported, use a reviewed patch or GitHub API operation rather than pretending the files were transferred.

### 10.3 Candidate projects discussed

- **Freedive:** `https://github.com/LarryWg/freedive` — inspect the actual current repository, license, branches and source before reuse. It was discussed as a reference for floating interaction, cursor and screen feedback.
- **CellClaw:** `https://github.com/jordanthejet/cellclaw` — inspect the actual current repository, license, branches and source before reuse. It was discussed as a reference for deeper Android automation.
- **GitHub MCP Server:** `https://github.com/github/github-mcp-server` — reference for GitHub tool access and repository operations.
- **CellBreak:** a product/app name discussed in comparison. Do not assume its proprietary app source is public or that CellClaw is identical to the CellBreak app. Verify what is genuinely open source.

These are candidates for inspection, not an instruction to copy entire repositories. The goal is to reuse small, well-understood, legally compatible components and adapt them to LETSDIVE's architecture.

### 10.4 License and supply-chain safeguards

Before copying code or assets:
- Read the repository license and any file-level notices.
- Verify whether dependencies have compatible licenses.
- Preserve copyright and attribution notices where required.
- Record original repository URL, commit SHA, file paths, license and modifications.
- Do not copy proprietary, unlicensed or access-restricted code.
- Do not assume an online repository is open source merely because it is public.
- Prefer clean-room reimplementation when licensing is unclear or incompatible.
- Scan imported code and dependencies for suspicious scripts, credential exfiltration and unnecessary permissions.

## 11. App adapters, workflows and learned skills

### 11.1 Adapter architecture

Create a provider-neutral adapter interface for supported AI apps, browsers and productivity apps. Each adapter should specify:
- How to detect the app/site and current screen.
- What content can be accessed through Accessibility or browser DOM.
- Supported actions and known restrictions.
- How to submit a task and recognise acknowledgement.
- How to detect completion, errors and stalls.
- How to retrieve output files or exportable content.
- Recovery and duplicate-submission strategy.

Use browser DOM/accessibility where available; use vision for custom interfaces. Do not build the whole app around fragile pixel coordinates.

### 11.2 Workflow learning

- Save verified navigation sequences as reusable skills.
- Store app-specific screen patterns, selectors, safe action sequences and known blockers.
- Version skills and record which app/version they were tested against.
- Revalidate a skill when the target app changes significantly.
- Do not automatically turn an unverified action sequence into a trusted reusable workflow.

### 11.3 Multi-agent orchestration

A future orchestration layer may separate roles such as Planner, Researcher, Executor, Reviewer and Recovery Manager. They should share one task state and one evidence journal. Parallel agents must not independently submit duplicate forms, overwrite the same file or exceed the same provider quota. Keep this capability modular and optional so the base app remains efficient and free.

## 12. Security, privacy and trust

- Use least-privilege Android and GitHub permissions.
- Encrypt or protect API keys and private task data.
- Redact tokens, passwords, OTPs, personal identifiers and private notifications from logs.
- Keep sensitive information out of external prompts by default.
- Show what data will be sent to a provider before enabling a new data route.
- Allow local-only mode for tasks that must not leave the device, within local model capabilities.
- Provide an action history with timestamps, app names, action summaries and evidence references.
- Provide a global pause/stop mechanism accessible while a task is active.
- Make it possible to revoke the Accessibility Service, overlay, microphone, GitHub and provider access without losing exported user files.
- Do not bypass app security, authentication, anti-bot systems or platform restrictions.

## 13. Performance and resource management

- Profile CPU, GPU, RAM, storage, battery and network use on the Realme 15T.
- Avoid continuous high-rate screenshot capture while idle.
- Use event-driven updates, caching and background work scheduling.
- Avoid keeping large images or full conversations in RAM when they can be stored and selectively retrieved.
- Apply bounded queues and cancellation when the user pauses or cancels a task.
- Avoid excessive wake locks and aggressive background polling.
- Explain when Android/OEM battery management can interrupt unattended work.
- Provide a low-resource mode that reduces visual sampling, model size, animation and background activity.

## 14. Suggested technical architecture

Treat this as an implementation proposal to validate in the first engineering spike, not an irrevocable stack decision.

**Android client:** Kotlin-based Android application with a modern UI layer (for example Jetpack Compose), a foreground task service where justified, Accessibility Service, overlay service and document-provider integration.

**Core modules:**
- `ui_shell` — minimal floating icon, expanded assistant, task panel and settings.
- `overlay_cursor` — pointer, tap feedback and annotation layer.
- `accessibility_bridge` — screen tree, events and supported UI actions.
- `screen_observer` — MediaProjection lifecycle and selective visual capture.
- `action_engine` — validated actions, state machine, risk policy and retries.
- `task_orchestrator` — task graph, checkpoints, parallel work and recovery.
- `project_worker` — research, prompts, external AI execution and QA loop.
- `provider_registry` — adapters, model capabilities, health and routing.
- `quota_guard` — local budget checks and zero-spend enforcement.
- `memory_store` — SQLite, full-text indexing and selective retrieval.
- `skills_engine` — built-in, user-created and imported skills.
- `app_adapters` — app/site-specific interaction logic.
- `file_workspace` — LETSDIVE_HOME and attachments.
- `audit_log` — action evidence, errors, privacy redaction and performance metrics.

**No required VPS.** Cloud services may be optional adapters only. The core app, local memory and basic automation must not depend on a permanently running server.

## 15. Development roadmap — phased delivery

Do not attempt every feature in one giant build. Implement in milestones with measurable acceptance tests.

### Phase 0 — Repository, Muse and build pipeline

- Create/confirm a private GitHub repository for LETSDIVE.
- Connect the correct GitHub account to Muse.
- Configure Muse's GitHub App for only the selected LETSDIVE repository where practical.
- Verify repository access with a read-only test before coding.
- Create `PROJECT_RULES.md`, product roadmap, architecture notes, issue labels and acceptance-test templates.
- Set up Git branches and recovery tags; never force-push or overwrite the only working baseline.
- Configure GitHub Actions for Android build/test only after checking free limits and permissions.
- Build a minimal empty APK and install it on the Realme 15T.

**Exit criteria:** Muse can read the intended repository; the repository identity is verified; a reproducible baseline build exists; the source is backed up.

### Phase 1 — App shell and floating interaction

- Minimal floating icon.
- Expand/collapse assistant panel.
- Separate cursor and tap feedback overlay.
- Basic task input and status display.
- Permission onboarding and clear state display.
- Local settings and app-private configuration.

**Exit criteria:** overlay remains small when collapsed; opens reliably; cursor feedback is independent; no AI API is needed for local animation.

### Phase 2 — Accessibility and basic phone automation

- Accessibility tree inspection.
- Screen event observation.
- Tap, long press, swipe, scroll and text entry on supported controls.
- Browser/app navigation for a small test set.
- Risk classification and action confirmation policy.
- Action journal and verification after every state-changing action.

**Exit criteria:** complete several reversible cross-app test workflows without blind coordinate tapping; uncertain actions stop safely; action evidence is preserved.

### Phase 3 — Screen understanding and low-latency control

- Add selective screen capture with explicit MediaProjection consent.
- Vision fallback for custom UI.
- Event-driven observations and adaptive sampling.
- Cursor/gesture performance instrumentation.
- Caching of validated screen and app patterns.

**Exit criteria:** no screenshot/API round trip for every simple action; measurable local feedback and latency logs; no hidden capture while permission is absent.

### Phase 4 — Provider registry and zero-spend routing

- Define provider adapter contract.
- Integrate one verified free text provider first.
- Add health checks, streaming, model capability metadata and error handling.
- Add quota registry and local billing firewall.
- Add a second provider and test provider switching without losing task state.
- Add vision, transcription and TTS only after each route's free terms are verified.

**Exit criteria:** unknown/paid routes are blocked; quota exhaustion stops safely; provider switching preserves the same task and memory.

### Phase 5 — LETSDIVE_HOME and durable memory

- Workspace picker through Storage Access Framework.
- SQLite memory and task store.
- File indexing and selective retrieval.
- Session/task checkpoints and provider handoff summaries.
- Export and backup/restore.
- Secret storage and log redaction.

**Exit criteria:** close/reopen the app and recover a task; switch provider and continue; export memory and restore it into a clean test installation.

### Phase 6 — Autonomous Project Worker MVP

Start with supported browser and AI-provider workflows, not every app on the phone.

- Assignment intake and file inspection.
- Research planner and source ledger.
- Prompt/work-package creation and versioning.
- One external AI app/site adapter.
- Submission tracking, long-running monitoring and duplicate prevention.
- Output retrieval and independent quality review.
- Correction prompt loop with bounded iterations.
- Final evidence-based completion report.

**Exit criteria:** one multi-stage assignment can be accepted, researched, submitted, monitored, retrieved, checked, corrected at least once when defective, and saved with a verifiable report.

### Phase 7 — Skills, more app adapters and workflow learning

- Add app guides for high-value workflows.
- Reusable verified skill format.
- Import/export skills with safety review.
- More browser/AI/productivity adapters.
- Recovery after app updates and expired sessions.
- Optional multi-agent roles.

**Exit criteria:** reusable skills reduce repeated UI exploration without silently executing stale or unverified steps.

### Phase 8 — Hardening, release and optional iOS exploration

- Security review and permission audit.
- Battery/network/background restriction testing.
- Accessibility and usability tests.
- Device performance profiles and low-resource mode.
- Crash recovery and data integrity tests.
- Release signing, APK packaging, upgrade path and backup guidance.
- Evaluate iPad/iOS companion feasibility separately; never promise Android-level iOS automation parity without platform support.

**Exit criteria:** release candidate passes the defined acceptance suite, known limitations are documented, and recovery/backup works.

## 16. Acceptance test matrix

| Area | Minimum acceptance evidence |
|---|---|
| Floating icon | Small, unobtrusive, can expand/collapse, does not become a persistent dashboard |
| Cursor | Separate from icon; appears for actions; tap and gesture feedback tracks correctly |
| Accessibility | Reads supported UI nodes; handles missing/hidden nodes without pretending success |
| Automation | Executes supported tap/swipe/scroll/text workflows and verifies resulting state |
| Permissions | Explains each permission; no claim of bypassing system consent; revocation is handled gracefully |
| Autopilot | Ordinary low-risk tasks can proceed without repeated unnecessary prompts; sensitive actions still pause |
| Latency | Local fast path measured separately from AI latency; performance logs saved |
| Voice | Silent by default; input/output independently configurable; voice failure does not block task execution |
| Provider system | Provider can be changed without losing task state or memory |
| Free-only policy | Paid and unknown-price routes blocked; no auto top-up or paid fallback |
| Memory | Context retrieval is selective; data can be exported and restored |
| Recovery | App/process/network interruption resumes from checkpoint without duplicate submission |
| Project Worker | Research, prompt, submission, monitoring, QA and correction loop all produce evidence |
| Output QA | Files opened/checked; builds/tests run where possible; failures reported honestly |
| GitHub/Muse | Correct repository is authorised and verified; read-only inspection works before code changes |
| Repository reuse | License, source commit, dependencies and attribution recorded before reuse |
| Security | Secrets not stored in plain text or sent to models by default; action log redacts sensitive values |
| Device support | Realme 15T tests recorded for performance, battery and background behaviour |

## 17. Reporting and file-management rules

Every substantial task should create a report inside its task or project report folder. Reports must distinguish completed, partially completed, blocked and unverified work.

For recurring report workflows that use a `reports/` folder:
1. Preserve the original descriptive filename and extension.
2. Never overwrite an archived report.
3. When a new report is complete, archive the old `(latest) ` report by renaming it without that prefix.
4. Move/rename the new report so its filename begins with `(latest) `.
5. Verify the new latest report exists, is non-empty and complete, and is the only report with the `(latest) ` prefix.
6. State both the exact latest path and the archived prior-latest path.
7. If the file operation fails, keep the previous report intact and report the error; do not claim success.

This convention applies to project reports, not arbitrary files or source-code folders.

## 18. Explicit non-goals and prohibited shortcuts

- No PC or VPS dependency as a required part of the normal workflow.
- No paid API use, paid fallback or silent billing.
- No claim of unrestricted control over every Android app or every device.
- No bypassing MFA, biometrics, CAPTCHAs, operating-system consent or app security.
- No credential harvesting or sending secrets to external models.
- No copying complete repositories or proprietary app code without license review.
- No cloning requirement for every repository investigation; prefer targeted source inspection, but use a reviewed patch or clone only when genuinely required and available.
- No one-shot completion claims without independent QA.
- No infinite self-correction loop or uncontrolled API polling.
- No permanent large floating dashboard or always-visible action cursor.
- No default spoken narration.

## 19. Immediate next actions for the Muse development session

1. Confirm the exact GitHub repository owner/name intended for LETSDIVE.
2. Confirm Muse's GitHub App can access that repository using the GitHub **Installed GitHub Apps → Configure → Repository access** flow.
3. In Muse, explicitly select/reference `OWNER/REPOSITORY` and perform a read-only test: repository identity, default branch, root tree and README.
4. Ask Muse to inspect the current repository and report its actual status before changing anything.
5. Inspect the Freedive and CellClaw repositories selectively: read their licenses, top-level architecture, relevant cursor/overlay/accessibility/action modules and dependencies. Do not copy code until license and compatibility are confirmed.
6. Create a clean baseline branch/tag and the project documentation files.
7. Implement Phase 0 and Phase 1 only; prove the app can build and the minimal overlay works on the Realme 15T before expanding scope.

## 20. Final product definition

LETSDIVE should feel like a single intelligent assistant that can see the phone when permitted, understand what the user wants, operate supported apps, research and use external AI tools, preserve its own long-term memory, recover interrupted work, and verify the final result.

The floating icon and cursor are the visible control surface. The automation engine performs the phone actions. The Project Worker owns complex assignments. The provider registry supplies replaceable intelligence. LETSDIVE_HOME preserves memory, evidence and deliverables. The quota guard protects the zero-spend requirement. The safety layer keeps the user in control where Android, app security or the consequences of an action demand it.

**The standard for success is not how many buttons LETSDIVE has. It is whether it can reliably finish a real assignment, show evidence that it did, recover when interrupted, and remain useful without paid infrastructure.**
