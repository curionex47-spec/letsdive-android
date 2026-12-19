# Provider Routing Architecture

12-step pipeline (pure logic in `MasterRouting.kt` /
`FallbackChain.kt` / `CapabilityChains.kt`):
1 capability fit → 2 verified-free/test-passed gate → 3 owner key →
4 quota/daily limit → 5 health/circuit breaker → 6 privacy →
7 language/task model ranking → 8 latency/reliability →
9 upstream dedup → 10 bounded attempt → 11 classify failure →
12 fallback / quarantine / no-bypass (refusal, cancellation).

Quality ranking per task type (reasoning/UI/coding/tools/JSON/
research/long-context/EN/HI/Hinglish/latency/reliability) is
data-driven in `ModelRanking`; no verified Hindi/Hinglish per-model
matrix exists, so those score on general text ability only.
Health: success, p50/p95 latency (TTFT not measurable
non-streaming), timeouts, 429s, quota, JSON validity; bounded
recheck via circuit-breaker half-open probe. See
[PROVIDER_ROUTING_POLICY.md](PROVIDER_ROUTING_POLICY.md) and
[PROVIDER_HEALTH_AND_QUOTA.md](PROVIDER_HEALTH_AND_QUOTA.md).
