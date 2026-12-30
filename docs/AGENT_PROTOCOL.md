# Agent Protocol — end-to-end loop (0.6.0-agent)

Owner directive: full agent loop like the reference video, in LETSDIVE's
own identity. Intake from Home ("Run agent") and the floating control
pill. Phase 11: voice in from pill/Home mic, spoken replies optional
(off by default), Quiet mode default. No step limit; deterministic
fast path first for open/search/play; recovery ladder instead of
giving up; bubble below cursor; drawing only when explaining.

## Loop

1. **Observe** — Accessibility semantic snapshot (password contents
   redacted at capture; password fields never acted on). Unsupported
   screens stop honestly. Vision frames are not uploaded: the
   verified-free route is text-only.
2. **Think** — Provider model (OpenRouter `openrouter/free` via the
   Phase 5 adapter; Zero-Spend firewall + quota ledger pre-flight on
   every call) receives task + indexed element listing + history and
   must reply with exactly one JSON action object.
3. **Validate** — Robust extraction (code fences/prose tolerated, first
   balanced object), schema validation, one repair attempt, then safe
   stop. Unknown/invalid action = stop with caption, never guess-tap.
4. **Visualise** — Caption bubble + white pointer cursor travels with
   easing to the target, highlight/ripple, press dip.
5. **Execute** — Existing AutomationEngine (journal intent-first,
   idempotency, risk policy, selector re-resolution, postcondition
   verification). Actions: tap, long_press, swipe, scroll, set_text,
   submit (keyboard search/enter key), back, home, open_app, wait,
   done, fail. Elements are indexed with label, type and centre;
   unlabelled taps are refused while labelled controls exist.
6. **Re-observe/verify** — Every action is checked on a fresh screen
   (including typed text landing). No step limit: loop/stall
   detection switches strategy/skill (bubble explains), then back,
   then scroll; only a fully exhausted ladder stops honestly.
   Pause keeps the pill; Stop removes it and stops screen-watching.

## Action JSON

```json
{"action":"tap|long_press|swipe|scroll|set_text|back|home|open_app|wait|done|fail",
 "element":12,"text":"…","direction":"up|down|left|right",
 "package":"com.example","app":"Settings","seconds":2,
 "caption":"Opening Search…","reason":"…",
 "external":"send|post|submit|payment|delete|publish|null"}
```

Elements are referenced by snapshot index only — the model never
invents coordinates. Full system prompt: `AgentProtocol.SYSTEM_PROMPT`.

## Confirmation gate

Only external effects stop for review: send / post / submit / payment /
delete / publish — declared by the model **or** inferred from the target
label ("Send", "Pay", "Delete", …) so omission cannot skip it. The
review card shows the exact content with **Approve / Edit / Stop**.
Everything else flows autonomously. If no overlay is available to show
the card, the action is not approved blind — the run stops.

## No-key state

Without a saved key the agent UI is fully present with an honest
"Add your free key in Provider Center" state; the labelled demo
sequence (cursor travel, captions, highlight, annotation, freehand,
pill) still runs. With a key entered in-app, live cross-app tasks run.

## Journal

Every executed action is journalled redacted via the AutomationEngine
(intent before effect, outcome, verification). Prompt/response text and
API keys are never stored; the quota ledger stores counts only.
