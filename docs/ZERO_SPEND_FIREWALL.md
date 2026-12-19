# Spend Protection (internal name: Zero-Spend Firewall)

Last updated: **2026-12-19**.

> Owner override (Phase 11, latest directive wins over Roadmap §9.3 /
> Prompt §8.3 / §2.9-I): the mechanism is **invisible in Provider
> Center** — no chips, badges or toggles mention it there. This doc
> keeps the internal name only. Other owner overrides in the same
> directive set: unlimited agent steps, any keyed provider + fallback,
> voice now, pill stop removes. Those are sibling surfaces; noted here
> so the override is on record.

## How protection works now

1. **Saving a key is consent.** Any provider with an adapter and a
   saved key is usable, Gemini included. There is no separate
   allowlist switch to forget.
2. **Never call without a key.** No key = not in the chain, ever.
   Keyless/free-token claims (e.g. LLM7) are not used.
3. **Free models preferred.** Chain order after the owner-selected
   provider: VERIFIED_FREE → FREE_LIMITED → TRIAL → UNKNOWN → PAID,
   then health/latency/usage. Every catalogue default model is the
   free/trial one where verified; cost is stated in plain words in
   Details (free / free with limits / free trial credit / paid /
   cost not confirmed yet).
4. **Local daily limit.** Owner setting (default 20/day per provider,
   reserve 2) plus published free quotas where known
   (`RouteUsage.effectiveLimit`). At the limit a provider leaves the
   chain; work switches to another connected AI or pauses honestly.
   The limit control lives in Provider Center as a plain "Daily
   limit" — no mechanism branding.
5. **Fallback without surprises.** Rate-limit/quota, timeout/5xx or
   auth failure switches to the next keyed provider with the same
   messages and a "Switching to X…" bubble; max 5 attempts; auth
   failure marks the provider skipped until the key is re-saved.
   No auto top-up, plan upgrade, account rotation or quota evasion
   exists in code.
6. **Ledger.** Every attempt records provider/model/outcome/tokens
   (provider-reported or labelled estimate)/latency. No prompt text,
   no keys.

## What changed from the earlier design

Previously `ZeroSpendFirewall.evaluate` blocked UNKNOWN-price routes
in both modes and Provider Center showed a Zero-Spend chip; only
OpenRouter was selectable. That file still exists (sibling-owned) but
the provider path no longer gates on it: the owner's explicit key +
free-model defaults + local daily limit are the boundary. The router
keeps a `zeroSpendEnabled` parameter for source compatibility; it no
longer blocks a provider the owner deliberately keyed. Settings/Home
mentions of the old toggle are sibling-owned and should be removed or
reworded by the parent integration.

## Honest limits

- If the owner saves a key for a paid-capable account (e.g. a trial
  that converted, Cerebras after credit, Scaleway after 1M tokens,
  LLM7 with unconfirmed cost), LETSDIVE cannot see the provider-side
  balance. The daily limit bounds request count, not provider billing.
  Details state cost plainly so the choice is informed.
- Published quotas are used only where verified; several free tiers
  (Gemini, Groq) publish no reliable per-model number, so the local
  daily limit is the operative guard there.
- Trial expiry/balance per account is not tracked; a trial provider
  that starts returning auth/quota errors is marked/cooled down and
  skipped by fallback.
