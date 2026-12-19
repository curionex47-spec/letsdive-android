# Provider Health and Quota

Implemented 2026-12-19.

## Recorded per attempt (quota ledger + health)

Provider, model, outcome (SUCCESS / error kind), input/output tokens
(provider-reported or labelled estimate), latency, epoch day. Health:
last check, last success, last latency, consecutive failures,
cooldown-until (429), last error kind. Prompt/response text and keys
are never recorded.

## Metrics

`HealthMetrics.from(records)`: attempts, successes, success rate,
429 count, transient/timeout count, p50/p95 latency, JSON-validity
rate where recorded. TTFT is not measurable with the current
non-streaming transport, so latency is reported instead — not faked.
Provider Center shows last worked / last problem per sequence step
and requests counted today for the selected AI.

## Temporary skip rules (default order preserved)

- Cooling down after 429 (Retry-After honoured, capped 1h).
- Circuit breaker open: ≥3 consecutive failures, 5-minute rest,
  half-open probe after.
- Quarantined: permanent auth/model/schema failure until key
  re-save (UI clears health) or a successful manual Test.
- Daily limit reached: min(published free RPD if verified, owner
  local cap default 20) minus reserve. Unverified quotas (Gemini,
  Groq) claim no number; the local cap is the guard.
- Unhealthy routes are skipped, never reordered permanently; the
  master sequence (or owner's manual order) is preserved.

## Quota truth notes

Verified published figures used: OpenRouter 50/day, Requesty
200/day, SambaNova 20/day/model, Api.Airforce 1,000/day (research),
UnoRouter 1/min free model (research), OCR.space 500/day. Gemini
exact free quota unverifiable officially; Groq reads conflict;
Deepgram credit expiry wording conflicts. Trial balances/expiry are
not visible to the app — owner verifies and explicitly enables.
