# AI Fallback Sequence

Owner master sequence, implemented 2026-12-19 in
`core/provider/MasterRouting.kt` + `FallbackChain.kt`.

## Default general-LLM auto-routing order (exact)

1. Google Gemini — free tier real, exact quota **not officially
   verifiable** (per-project in AI Studio). Marked unverified in
   Details; manual Test allowed; auto-routes only after a recorded
   Test pass.
2. Groq — same honest gate (free-plan limit reads conflict).
3. Requesty — verified free models (200/day), auto-routes with a key.
4. OpenRouter — verified free router (50/day), auto-routes with a key.
5. Cloudflare Workers AI — verified free-with-limits (10,000
   Neurons/day); adapter implemented, owner enters account ID + key
   in Provider Center; without account ID the chain skips it with
   reason "needs account ID setup".
6. SambaNova — free-with-limits (20/day/model), auto-routes with a key.
7. Cohere — trial key: auto-routes only if the owner explicitly
   enables the trial (default off) **and** a Test pass is recorded.
8. OpenTyphoon — free-with-limits, auto-routes with a key.

Capability routing (voice/OCR/embeddings/rerank) is separate; see
PROVIDER_INTEGRATION_STATUS.md.

## Research-only (no auto-routing until 9-point verification)

Z.AI/GLM, LLM7, AnyAPI, Merkium, Api.Airforce, UnoRouter. Manual
Test/use allowed; a recorded Test pass lets one lead as the owner's
manual primary, with the master sequence as fallback. The 9-point
verification (official endpoint, exact model, free price, quota,
reset, card, region/India, privacy, Android-client safety) is not
complete for these — that is why they are research-only despite some
free claims.

## Trial-only (explicit enable, default off)

Cerebras, Alibaba Model Studio, NVIDIA NIM, Scaleway, Cohere, plus
speech credits Deepgram/AssemblyAI/Gladia/Sarvam. Disabled unless
balance/expiry/billing are verified by the owner **and** the
per-provider "Use this trial automatically" toggle in Provider
Center is on (persisted in the provider layer's
`ProviderRoutingStore`; AppSettings/DataStore is sibling-owned with
no generic setter). A Test pass is also required.

## Rules

- Spend protection ON permanently, invisible: no UI chips/toggles
  for it. Only verified-free exact models (or test-passed) auto-route;
  owner key always required; paid/unknown never auto-route; no credit
  purchase, top-up, or account rotation in code.
- This reconciles the earlier "any keyed usable" directive: manual
  Test/use-after-test-pass for unverified/research/trial; the auto
  chain is verified-free/test-passed only.
- Owner can reorder the sequence (↑/↓ in Provider Center, persisted)
  and reset to default; default order is preserved otherwise.
- Bounded: max 5 attempts per call; circuit breaker opens after 3
  consecutive failures, half-open probe after 5 minutes.
