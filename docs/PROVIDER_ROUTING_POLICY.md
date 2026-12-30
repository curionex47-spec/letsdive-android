# Provider Routing Policy

Implemented 2026-12-19. Code: `MasterRouting.kt`, `FallbackChain.kt`,
`ProviderService.kt`, `ProviderRoutingStore.kt`.

## Eligibility (auto chain)

Chat adapter + saved owner key + capability fit + privacy allows
sensitivity + verification gate (verified-free exact, or recorded
Test pass; trial also needs explicit enable) + not quarantined +
circuit breaker not open + not cooling down + daily limit not reached
+ Cloudflare account ID present for position 5. Every skip carries a
plain-words reason; `ChainResult.explanation()` renders primary /
next fallback / order / skipped reasons, shown in Provider Center's
Auto-routing card and stored as `ProviderService.lastRoutingExplanation`.

## Failure handling

| Failure | Action |
|---|---|
| 429 / quota / daily limit | Cool down, switch to next with handoff |
| 5xx, timeout, network | Bounded in-adapter retry (transient only), then switch |
| Auth (401/403), model/endpoint/schema (400/404/422, malformed) | Quarantine route (skipped until key re-save or Test pass), switch |
| Refusal / safety | Returned as-is. **Never bypassed by switching.** |
| Cancellation | Propagates. **Never bypassed.** |
| Repeated failures (≥3) | Circuit breaker opens 5 min, then half-open probe in sequence position |

## Upstream dedup (gateways)

Requesty/OpenRouter (and research gateways) record the upstream model
family attempted/returned (`actualModelId` when present) per task;
the same family is not re-tried via another gateway in that task.
Honest limit: a gateway's upstream is only known after a response,
so dedup keys on model family, not a guaranteed upstream identity.

## Context continuity handoff

On switch, a bounded (2,000-char), secret-redacted handoff system
note is prepended: from/to provider, idempotency marker (hash of the
original messages), "do not repeat completed external actions", and
the checkpoint derived from the messages (task/observations/criteria/
journal/next steps as recorded). Original messages follow unchanged.

## Model ranking within provider

`ModelRanking.score(model, taskType, health)`: capability fit for
GENERAL/JSON/TOOLS/VISION/LONG_CONTEXT + context size + free status
(paid heavily penalised) + published quota + reliability/latency from
health. Providers currently catalogue one default model each, so
ranking is data-driven groundwork; the chain uses the owner's chosen
model for the selected provider and the catalogue default elsewhere.

## Manual control

Provider Center shows primary/active/next fallback, exact model,
mode (free / trial / unverified / research), health (last worked,
last problem), quota counted today, and ↑/↓ reorder with reset.
Trial toggles default off. All persisted via `ProviderRoutingStore`
(SharedPreferences owned by provider layer; no secrets stored there).
