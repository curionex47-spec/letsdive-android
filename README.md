<p align="center">
  <img src="docs/assets/banner.svg" alt="LETSDIVE — You give the assignment once. LETSDIVE owns the process." width="100%">
</p>

<p align="center">
  <a href="https://github.com/curionex47-spec/letsdive-android/releases"><img src="https://img.shields.io/badge/release-v2.0.0-2DD4BF?style=flat-square" alt="Release v2.0.0"></a>
  <img src="https://img.shields.io/badge/platform-Android%208.0%2B-0C2B33?style=flat-square" alt="Android 8.0+">
  <img src="https://img.shields.io/badge/Kotlin-100%25-6D5DF6?style=flat-square" alt="Kotlin">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/unit%20tests-525%20passing-2E7D32?style=flat-square" alt="525 unit tests passing">
  <img src="https://img.shields.io/badge/lint-0%20errors-2E7D32?style=flat-square" alt="Lint 0 errors">
  <img src="https://img.shields.io/badge/zero--spend-always%20on-3EE6C4?style=flat-square" alt="Zero-spend always on">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-MIT-35B6C2?style=flat-square" alt="MIT licence"></a>
</p>

# LETSDIVE

**An autonomous assistant that actually operates your Android phone.**

You say what you want done — by voice or text — and LETSDIVE plans it,
opens the right apps, taps, types, searches, checks the result, and
keeps going until the assignment is finished or it hits a boundary
that genuinely needs you. By default it works seamlessly with **no
cursor** — just a small control pill and a short text bubble saying
what it is doing. Prefer to watch? Turn on Cursor mode and a cursor
travels to each target before the tap lands. If a no-cursor step
fails, the cursor appears for that one retry, then goes away.

**New in v2.0.0:** a frosted-glass redesign with smooth spring
motion, a shortcut arc on the pill (Ask screen / Talk / Type /
Progress / Hide), steadier taps that refuse stale or covered
targets, a Phone check, usage-today at a glance, an intelligent
low-latency command mode, and a task-complete call: when work
finishes, LETSDIVE rings like an incoming call — Answer to talk
about what it did and didn't do, Decline, or Snooze. Quiet mode
gets a silent banner instead (your choice in Settings).

LETSDIVE is bring-your-own-key. It routes across free AI provider tiers
with automatic failover, and a hard zero-spend rule means it can never
quietly run up a bill: only verified-free models are auto-routed by default; anything else joins only after you test it and explicitly enable it.

<p align="center">
  <img src="docs/assets/poster.svg" alt="LETSDIVE feature poster (illustration)" width="88%">
</p>

> The images in this README are illustrations of the product, not
> screenshots. We would rather label them honestly than fake a capture.

<p align="center">
  <img src="docs/assets/demo.gif" alt="Animated illustration: say it once, LETSDIVE sees, acts, then calls you when done" width="720">
</p>

<p align="center">
  <img src="docs/assets/demo.svg" alt="Demo storyboard illustration: say it, it sees, it acts, it calls you" width="100%">
</p>

<details>
<summary><b>Contents</b></summary>

- [Why LETSDIVE](#why-letsdive)
- [Features](#features)
- [How it sees — 4 routes](#how-it-sees--4-routes)
- [Modes](#modes)
- [How it works](#how-it-works)
- [Permissions checklist](#permissions-checklist)
- [Install](#install)
- [First-run setup](#first-run-setup)
- [Usage examples](#usage-examples)
- [Providers and the zero-spend rule](#providers-and-the-zero-spend-rule)
- [Privacy and safety](#privacy-and-safety)
- [Known limitations](#known-limitations)
- [Building from source](#building-from-source)
- [Testing](#testing)
- [Documentation](#documentation)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [Licence](#licence)

</details>

## Why LETSDIVE

Most phone assistants answer questions. LETSDIVE is built to finish
assignments: multi-step work across apps, with a persistent todo list,
checkpoints, and a full Activity History of everything it did. If a
provider hits its free limit mid-task, it switches to the next one and
resumes from the exact same checkpoint — your task, memory and progress
are never lost because an API said "429".

## Features

| Area | What you get |
| --- | --- |
| **Task-complete call** | When a task ends, LETSDIVE rings like an incoming call (full-screen where Android allows it, banner otherwise). Answer and talk about what it did and didn't do — grounded in the real task record, never invented. Decline or Snooze 5 minutes. Quiet mode: silent banner by default, changeable in Settings. |
| **Command mode** | Commands route on the phone first: stop/pause/progress and clear open/search/play shapes act instantly with no AI wait; only open-ended work waits for a model. Routing time is measured and shown; the pill and Home show command-mode state. |
| **Glass + motion** | Frosted-glass surfaces over a calm colour mesh, spring motion everywhere, reduced-motion respected, static fallback on low-RAM/older Android. Light theme equally polished. |
| **4 seeing routes, auto-switching** | Normally the accessibility tree. When it actually needs to look, live vision on the background virtual screen switches on by itself; when the look is done it switches back to the tree — no interruption, no manual screen sharing. Optional helper route too. See [How it sees](#how-it-sees--4-routes). |
| **Auto fallback + retry** | Provider, model role, voice, seeing route and tap method all fail over and retry automatically, continuing from the same step. |
| **Shortcut arc** | Tap the mode word on the pill: Ask screen, Talk, Type, Progress, Hide fan out as frosted chips. |
| **Steadier taps** | Screens are stamped by generation; stale, covered or ambiguous targets are refused or re-read instead of guess-tapped, and Stop invalidates queued taps. |
| **Phone check + usage** | Self-check rows from live probes (overlay, mic, battery, accessibility) and a real Used-today ledger in Providers. |
| **Deepgram voice** | Streaming listening with live words in the bubble and natural spoken replies when connected; credit ends or network fails and voice falls back to this phone automatically, same task. |
| **Model team** | Enter any API key and LETSDIVE fetches its models, auto-chooses the best reasoning + vision pair (tested before switching), and syncs them on one shared task state. One stops, the next continues from the same step. |
| **Fast by design** | Deterministic on-device matching first (including Hinglish), screen-tree reuse, millisecond latency budgets recorded per step — the model is the last resort, not the first. |
| **Voice that listens first** | Tap the mic once and it stays open — one listening session, no repeated mic-opening beeps. It hears the *whole* command before acting — never jumps in on a half-finished sentence. Say "stop" and it stops immediately. |
| **Quiet or Voice** | Quiet (default): silent text bubble. Voice: natural spoken replies, sentence-streamed, interrupt any time by speaking or saying "stop". |
| **Real grounding** | Targets are found in the accessibility tree first; if a screen is too thin to read (video feeds, splash screens), a consented screen frame goes to a vision model that returns exact coordinates. It taps the target centre (cursor travels there in Cursor mode), then re-observes to verify. Tap ladder: the button's own click, centre tap, offset tap, optional helper tap, then vision. |
| **Human-like app opening** | It finds the app icon and taps it — like you would. Direct launch is only a fallback, and it says so. |
| **82 built-in skills** | Real guidance skills (search, messaging, files, research, forms, media and more), auto-selected with recorded reasons and combined into dependency-aware multi-skill plans. |
| **Skill import** | Import skills from a ZIP archive or a GitHub link. Everything is inspected (traversal, archive bombs, executables, licence) and quarantined until you explicitly trust it. |
| **Provider ecosystem** | A researched catalogue of 51 providers with honest free/trial/unknown status, a quality-first free fallback chain, health-aware routing, no app-imposed request cap. |
| **Custom providers** | Paste a base URL and API key: LETSDIVE auto-detects OpenAI- vs Anthropic-compatible, fetches the model list, and shows only models it can actually use — best one pre-picked. |
| **Test first, then save** | For chat providers, your key is tested *before* it is saved. Green "Connected" first, Save second. |
| **Persistent work** | Todo lists, detailed checkpoints, auto-resume after reboot or process death, and session-grouped task history with auto-generated headlines. |
| **Activity History** | A truthful, append-only timeline of what the agent is doing and has done, with pause/stop controls. |
| **Memory that carries over** | Shared memory across all providers, plus lessons learned from every task, distilled into draft skills that only become usable after you approve them. |
| **Optional on-device AI** | Local intelligence is opt-in only: off by default, no automatic downloads, no wake word, no background microphone. |
| **Attachments** | Attach text, Markdown, ZIPs, images or APKs (inspected, never installed) and ask about them. |

## How it sees — 4 routes

LETSDIVE normally works from the **accessibility tree** — fast,
structured, no screenshots. The moment a step genuinely needs eyes,
it switches by itself, looks, acts, and switches back. You never
share your screen manually mid-task.

| Route | When it is used | Notes |
| --- | --- | --- |
| **1. Accessibility tree** | Default, almost every step | Reads buttons, text and bounds; icon-only buttons resolve to their tappable parent |
| **2. Live vision** | Tree is thin or ambiguous (feeds, images, icon-only screens) | Streaming frames, not one-off screenshots; returns exact coordinates, then the tap is verified |
| **3. Virtual background screen** | When it needs a real look without disturbing you | A second virtual screen of your own phone; LETSDIVE sees it fully and taps/swipes/scrolls there while you keep using the main screen (needs the optional helper) |
| **4. Optional helper (Shizuku)** | Faster, display-targeted input when you opt in | Fixed tap/swipe/hold/key/screenshot primitives only — no commands, never on password/code screens; off by default, graceful fallback |

Switching is automatic and repeatable: tree → look → tree → look,
without interrupting the task. If a route is unavailable on your
phone, LETSDIVE says so plainly and continues on the next route.
Password fields are redacted at capture and never acted on, on
every route.

## Modes

| Mode | What you see |
| --- | --- |
| **No-Cursor (default)** | Seamless taps, swipes, scrolls and holds; a small pill, a short bubble, a ripple where it tapped. Freehand drawing only when it is explaining something. |
| **Cursor** | A cursor travels to each target before the tap lands, bubble below it — watch exactly what it will touch. |
| **Auto-borrow** | If a No-Cursor step fails, the cursor appears for that one retry, then switches back by itself. |
| **Quiet / Voice** | Quiet (default): silent text bubble, zero voice spend. Voice: spoken replies, interrupt any time. |
| **Command mode** | Stop/pause/progress and clear open/search/play commands act on the phone instantly; only open-ended work waits for a model. |

## How it works

<p align="center">
  <img src="docs/assets/architecture.svg" alt="LETSDIVE architecture diagram" width="92%">
</p>

```mermaid
flowchart LR
    A[Voice / text command] --> B[Intent + skill planner]
    B --> C[Todo DAG + checkpoints]
    C --> D[Provider chain<br/>your free keys]
    D --> E[Seeing: tree → live vision →<br/>virtual screen → helper<br/>auto-switch]
    E --> F[Cursor action + verify]
    F -->|not done| E
    F -->|done| G[Activity History + memory]
    D -.->|429 / failure| D
```

Each step is journalled before and after it runs. Verification is part
of the loop, not an afterthought: if a tap does not change the screen,
LETSDIVE re-grounds from the new screen instead of repeating itself.

## Install

1. Download the latest APK from
   [Releases](https://github.com/curionex47-spec/letsdive-android/releases).
2. Open it on your phone and allow installs from that source when Android
   asks. LETSDIVE is distributed as a direct APK, not through an app
   store.
3. Updates install over the top and keep your data — every release is
   signed with the same permanent key (certificate SHA-256
   `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`).

**Requirements:** Android 8.0 (API 26) or newer. A free API key from at
least one supported provider (for example Google AI Studio or
OpenRouter) to power the agent.

## First-run setup

1. **Permissions.** On first launch LETSDIVE walks through each
   permission in plain words — display over other apps (the pill and
   cursor), accessibility (reading and tapping the screen), and screen
   sharing (asked per session when you start autopilot) — with an Enable
   button that opens the right Android settings screen. Microphone is
   asked only when you first tap the mic.
2. **Add a provider key.** Open Providers, pick one, tap "Get a key" to
   open its console in your browser, paste the key, tap **Test**, wait
   for green, then **Save**. Keys are stored in the Android Keystore and
   never leave the phone except to that provider.
3. **Start autopilot.** One tap: allow screen sharing, and LETSDIVE
   minimises to its pill on your home screen.

## Permissions checklist

One guided checklist in the app, live-detected, each with a deep
link to the right Android screen and one plain line on why.
Only what a feature needs is asked; refusing degrades gracefully,
never blocks the whole app.

| Permission | Why | If you refuse |
| --- | --- | --- |
| Display over other apps | The pill, bubble and cursor over other apps | No floating control; in-app use still works |
| Accessibility | Read the screen tree, tap/swipe/scroll/type | Automation refuses honestly; everything else works |
| Microphone | Tap-once voice commands | Type instead; asked only when you first tap the mic |
| Notifications | Ongoing controls + task-complete call banner | Pill Pause/Stop still work |
| Screen capture (per session) | Live-vision route when the tree cannot ground a target | Tree-only operation; consent is asked every session, never restarted silently |
| Full-screen notifications (Android 14+) | Task-complete call ringing full-screen | Banner instead; Answer still opens the conversation |
| Default assistant (optional) | Assistant-role entry points | Everything else unchanged |
| Battery exemption (optional) | Reliable auto-resume on aggressive skins | Resume may wait until you open the app |
| Shizuku helper (optional, off by default) | Virtual background screen + display-targeted input | Main-screen routes continue as before |

Full detail: [docs/ANDROID_PERMISSIONS.md](docs/ANDROID_PERMISSIONS.md).

## Usage examples

- "Open YouTube and search Techno Gamer"
- "Open WhatsApp" — then keep talking; listening stays open
- "Play the short video on screen"
- "Click on music"
- Attach a ZIP or document and ask what is inside
- Give a longer assignment and watch the todo list and Activity History
  while it works; pause or stop any time from the pill

## Providers and the zero-spend rule

LETSDIVE ships a researched catalogue of 51 AI providers (chat, speech,
embeddings, OCR, local engines), each marked verified-free, free-limited,
trial or unknown — with sources, and quotas never invented. The
automatic fallback chain is quality-first and free-only:

Gemini → Groq → Requesty → OpenRouter → Cloudflare Workers AI → Z.AI →
SambaNova → Cerebras → NVIDIA NIM → Alibaba Cloud → Cohere → OpenTyphoon
→ Scaleway → AnyAPI → LLM7 → Merkium → Api.Airforce → UnoRouter

Unavailable, incompatible, paid or unverified routes are
skipped automatically. LETSDIVE imposes no request cap of its own:
a task uses as many requests as it needs. A refusal or cancellation is never bypassed by
switching providers. Trial providers only join if you explicitly enable
them. There is no zero-spend toggle to forget: the rule is always on.

Custom providers (any OpenAI- or Anthropic-compatible endpoint) join the
chain at a position you choose, after a successful test.

**Rate limits are learned, respected, and waited out.** When you
connect a key, LETSDIVE reads the provider's own rate-limit headers
and learns that key's requests-per-minute/day limit, then throttles
itself to stay inside it — waiting for a slot instead of eating a
429. If every connected AI is limited at once, it waits for the
earliest reset and retries the whole chain, unlimited rounds, until
the limit restores or you press Stop. Your task and progress are
kept across every wait.

## Privacy and safety

- **Your keys, your phone.** API keys live in the Android Keystore,
  are never logged, and are excluded from backups, exports and learning.
- **No cloud backup.** App data is excluded from Android cloud backup and
  device transfer; backup is an explicit, checksum-verified export.
- **Screen content.** Captured only inside a session you consented to.
  A frame is sent to a vision provider only when the accessibility tree
  cannot ground the target, and password screens are refused. Password
  fields are redacted at capture and never acted on.
- **Hard boundaries.** LETSDIVE never bypasses Android permissions, MFA,
  biometrics, CAPTCHA or app security, and never sends passwords, OTPs
  or payment details to a model. Sending, posting, paying or deleting
  always shows a review card first.
- **Untrusted imports.** Skills and plugins from ZIP/GitHub are
  quarantined until you trust them; executable plugin code is never run.
- **HTTPS only.** Cleartext traffic is disabled app-wide.

Details: [SECURITY.md](SECURITY.md) ·
[docs/SECURITY_MODEL.md](docs/SECURITY_MODEL.md) ·
[docs/ANDROID_PERMISSIONS.md](docs/ANDROID_PERMISSIONS.md)

## How it compares

| | Typical assistant | LETSDIVE |
| --- | --- | --- |
| Answers questions | Yes | Yes |
| Operates apps for you | Rarely | Yes — verified taps, cursor optional |
| Works on free tiers | Usually paid | Yes — zero-spend routing, no app request cap |
| Provider limit mid-task | Task dies | Switches model, continues same step |
| Voice | Chat only | Quiet/Voice, streaming, interruptible |
| Shows its work | No | Activity History with per-step timings |

## FAQ

**Does it cost money?** LETSDIVE itself is free and MIT-licensed.
It uses your own provider keys; auto-routing only uses verified-free
models. Optional voice credit (for example Deepgram) is yours, shown
plainly, and Quiet mode spends nothing.

**Which phone?** Android 8.0+. Built and tuned on a mid-range phone,
not a flagship.

**Is my screen sent anywhere?** Only inside a session you consented
to, and a frame goes to a vision model only when the accessibility
tree cannot ground the target. Password fields are redacted and
never acted on.

**What if a provider hits its limit?** LETSDIVE switches to the next
model and continues from the same checkpoint; if every route is
cooling down it waits and retries — unlimited rounds until work
resumes or you press Stop.

## Known limitations

Honesty is a feature here, so, plainly:

- LETSDIVE is young. Complex, multi-app workflows can still fail, and
  some apps expose very little to accessibility services; vision
  grounding helps but is not magic.
- Free provider tiers have real limits (requests per day, context,
  data-use terms). When every provider itself is rate-limiting,
  LETSDIVE waits and resumes instead of giving up.
- Provider free-tier terms change over time; the catalogue is dated and
  re-verified periodically, but a provider may change its limits before
  we update it.
- On-device model downloads are disabled until a model is verified
  end-to-end; local engines are optional and off by default.
- Executable plugins are deliberately not supported — there is no safe
  sandbox for arbitrary code yet, so plugins are declarative only.
- **NOT RUN yet on the owner's phone for v2.0.0:** glass UI feel
  and 60fps, virtual background screen, mic-beep fix, task-complete
  call ringing on the lock screen, live Deepgram conversation, and
  the YouTube Search retest. 525 passing unit tests and lint 0 are
  evidence, not a device pass — the owner's device test is the gate.
- It is an APK install, not a store listing; some Android skins are
  aggressive about background services and may need a battery-optimisation
  exemption for auto-resume.

## Building from source

Requirements: JDK 17, Android SDK platform 36, build-tools 35.0.0.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Toolchain is pinned in `gradle/libs.versions.toml` (AGP 8.13.2,
Gradle 8.13, Kotlin 2.2.21, Compose BOM 2025.12.01, compile/target
SDK 36, minSdk 26). Release builds are minified with R8 and require the
project's stable signing key, which is not in this repository — see
[docs/SIGNING.md](docs/SIGNING.md). Contributor debug builds work
without it.

## Testing

The unit suite covers the agent loop and grounding (including simulated
YouTube/WhatsApp-style screens), voice endpointing, provider routing,
custom-provider detection and model filtering, skill planning, sessions,
security guards and UI logic. Lint is kept at zero errors. Device-only
behaviour is reported as NOT RUN until it has run on a real phone —
passing tests are never presented as a device pass.

## Documentation

<details>
<summary><b>Full documentation index</b></summary>

- [Architecture](docs/ARCHITECTURE.md) — modules, toolchain, data flow
- [Implementation status](docs/IMPLEMENTATION_STATUS.md) — done / partial / not run, with evidence
- [Provider catalogue](docs/PROVIDER_MASTER_CATALOGUE.md) and [fallback sequence](docs/LLM_FALLBACK_SEQUENCE.md)
- [Skills system](docs/SKILLS_SYSTEM_ARCHITECTURE.md) and [built-in catalogue](docs/BUILT_IN_SKILL_CATALOGUE.md)
- [Activity History](docs/ACTIVITY_HISTORY_AND_EVENT_SCHEMA.md) and [workflow recovery](docs/AUTONOMOUS_WORKFLOW_RECOVERY.md)
- [Security model](docs/SECURITY_MODEL.md) · [Permissions](docs/ANDROID_PERMISSIONS.md) · [Signing](docs/SIGNING.md)
- [Changelog](CHANGELOG.md) · [Release notes](RELEASE_NOTES_v2.0.0.md)

</details>

## Roadmap

- Broader built-in skill catalogue and better long-workflow planning
- Verified on-device models with checksum-gated downloads
- More capability chains (OCR, embeddings) with the same zero-spend rule
- Store-grade distribution when the app has earned it

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). The short version: no fake
functionality, no paid auto-routing, keys never leave the device, and
honest NOT RUN reporting. Bug reports with a short screen recording are
gold.

## Licence

[MIT](LICENSE) © 2026 Himesh Raj.

## Acknowledgements

LETSDIVE was designed and directed by Himesh Raj, built iteratively
phase by phase, and corrected from real device screenshots and
recordings. Reference projects were studied for concepts only, under
their licences (see NOTICE); the implementation is original.
