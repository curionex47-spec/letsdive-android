# Provider Test Report

Date: **2026-12-19** (Phase 11 Part E).

## What was run

- **Unit tests written** (owned test dir):
  - `ProviderCatalogueTest`: 51 unique entries; all brief/roadmap names
    present; every entry typed, dated 2026-12-19, with https docs/
    pricing and plain-words note; chat-adapter set is exactly the 16
    verified-compatible providers; Cloudflare/Alibaba registry-only;
    local-working entries need no key; fallback order (owner first,
    free before trial), skip no-key/auth-failed/cooling/exhausted,
    exhaustion = empty chain, bounded attempts (5), switch decision
    by failure kind, switch bubble text, same messages re-sent.
  - `ProviderCoreTest` (updated to owner semantics): OpenRouter free
    quota; unverified quotas not invented; router selects keyed
    provider; **router allows keyed Gemini**; **no key never
    selected** (incl. keyed registry-only); daily-limit pause;
    fallback past exhausted preferred; cooldown/capability/privacy;
    auth-failed skipped; quota math; error classification/retry/
    cooldown; JSON build/parse; redactor; SecretCrypto round-trip;
    FakeChatAdapter.
- **Research verification**: official docs/pricing checked via web
  search/fetch on 2026-12-19 for the general-AI set and speech/
  embeddings/OCR endpoints (see PROVIDER_REGISTRY.md cautions for
  conflicts). No API keys were used and **no live provider calls were
  made**.

## What was NOT run (honest)

- **Gradle build/tests: NOT RUN by this agent** (sibling editing in
  parallel; parent integrates and builds). Pure logic was
  compile-checked mentally only.
- **Live provider calls: NOT RUN.** Adapter correctness against real
  endpoints (auth, model IDs, response shapes) is unverified until
  the owner saves keys and taps Test on device.
- **Device test (Realme 15T): NOT RUN** for Provider Center UI,
  switch bubble, or voice surfaces.
- ML Kit / local engines: NOT RUN (not bundled).

## Acceptance cross-check

| Requirement | Status |
|---|---|
| 51-entry typed catalogue, verified-only endpoints/models | Done in code; unit-tested |
| OpenAI-compatible adapters only where official docs verify | 16 chat + 8 REST; Cloudflare/Alibaba honestly registry-only |
| Zero-spend UI removed; key = consent; any keyed provider incl. Gemini | Done in ProviderCenter + service; sibling screens may still mention the old toggle (parent to clean) |
| Fallback chain, same messages, switchEvents, auth mark/skip, bounded | Done; pure logic unit-tested; live switch NOT RUN |
| Provider Center: search, chips, keyed first, collapsed categories, Glass | Done in code; device visual check NOT RUN |
| Docs (6) truthful with sources/dates | Done |
| Roadmap §9 / Prompt §8 coverage | See PROVIDER_INTEGRATION_STATUS.md gaps: streaming, tool/vision request shapes, language routing, trial balance tracking not done |

## Ultimate-system additions

`CapabilityChainsTest`: exact 18-step LLM order, order-is-not-
permission skips, STT order + cloud-mic-off blocks cloud, silent
TTS default, private-doc local OCR, memory lexical fallback last,
realtime never duplex/registry-only, health skip + circuit-breaker
recovery, registry-status counts sum to 51, 12 routing steps.
Still NOT RUN: gradle, live calls, device UI (parent builds).
