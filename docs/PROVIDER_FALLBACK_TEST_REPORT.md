# Provider Fallback Test Report

Date: 2026-12-19. Pure-logic tests in
`app/src/test/java/app/letsdive/core/provider/MasterRoutingTest.kt`
(plus updated `ProviderCatalogueTest` / `ProviderCoreTest`).

## Covered

- Exact master sequence order; Gemini→Groq (quarantine),
  Groq quota→Requesty, Requesty cooldown→OpenRouter,
  OpenRouter exhausted→Cloudflare (with account ID) and
  Cloudflare skip reason "needs account ID setup" (without).
- None available → empty chain + plain explanation.
- Invalid key quarantine (AUTH/BAD_REQUEST permanent; 429 not).
- Timeout/network, 429, 500, 503 → switch. Circuit breaker
  open/half-open.
- Upstream dedup across gateways by model family.
- Paid blocked, unknown blocked, trial disabled by default
  (enabled + test-passed may join), research-only needs test pass,
  Gemini/Groq unverified-quota gate needs test pass.
- Cancellation never bypassed (propagates in ProviderService;
  not a switchable failure), refusal never bypassed
  (`SAFETY_REFUSAL` no-switch + refusal detector).
- Handoff: checkpoint preserved, completed actions listed with
  no-duplicate marker, idempotency marker present, secrets redacted,
  original messages unchanged after the handoff note.
- Health metrics p50/p95/429/JSON validity; model ranking.

## NOT RUN (honest)

- Gradle build/tests: NOT RUN by this agent (sibling editing;
  parent integrates/builds). Compile-checked mentally only.
- Live provider calls / device UI: NOT RUN. Cloudflare adapter,
  sequence switching, trial toggles and reorder need owner keys +
  device verification.
