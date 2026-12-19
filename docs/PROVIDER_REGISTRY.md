# Provider Registry — verified free routes (Phase 5)

Research date: **2026-12-19**. Official provider documentation only.
Anything not verifiable from an official source is marked UNKNOWN and
the route stays disabled under Zero-Spend — quotas are never invented.

| Provider | Model ID | Pricing state | Published free quota | Card for free route | Data policy | Source |
|---|---|---|---|---|---|---|
| OpenRouter | `openrouter/free` (Free Models Router) | **VERIFIED_FREE** | 20 RPM / 50 RPD for `:free` variants; failed attempts count toward the daily cap | Not required for `:free` variants | UNKNOWN — requests forward to underlying providers, policy varies; non-sensitive content only | https://openrouter.ai/collections/free-models ; https://openrouter.ai/docs/guides/routing/routers/free-router (updated 2026-12-15) |
| Google Gemini API | `gemini-3.5-flash-lite` | UNKNOWN (free tier exists; exact free RPM/RPD not published as a public table) | Not reliably published — check AI Studio rate-limit page for your project | Not verified | Free tier: content used to improve products; human reviewers may read/annotate unpaid content; do not submit sensitive data | https://aistudio.google.com/docs/pricing ; terms archive 2025-04-03 |
| Groq | `openai/gpt-oss-20b` | UNKNOWN (free tier exists; fetched official rate-limit table was Developer-plan limits) | Not confirmed for free tier from official page | Payment method only needed to upgrade to Developer | UNKNOWN (retention/training unverified) | https://console.groq.com/docs/billing-faqs ; https://console.groq.com/docs/rate-limits |

## Decisions

- **Primary/real adapter: OpenRouter `openrouter/free`** — the only route
  verified free with a published quota and no card. The router randomly
  selects an available free model filtering by required features; the
  response `model` field names the actual model. Availability and latency
  vary; there is no control over which free model answers.
- The 1,000 RPD tier after buying $10 of credits is **never** used —
  Zero-Spend forbids the purchase that unlocks it.
- Gemini and Groq stay in the registry as UNKNOWN = blocked until their
  free quotas are verified from the owner's own console limits pages.
  Groq has an adapter implemented (same OpenAI-compatible code path) but
  the firewall blocks it before any network call.
- Local daily cap defaults to 20 requests (below the published 50 RPD)
  with a reserve of 2, both owner-configurable. The quota ledger is a
  **local estimate**; the provider's own counter may differ.
- Privacy routing: PUBLIC content may go anywhere verified-free;
  PERSONAL is allowed with disclosure; SENSITIVE only to NO_TRAINING
  routes (none currently verified, so sensitive tasks pause honestly).

## Getting a free key (owner)

1. Open https://openrouter.ai/keys in your browser and sign in / sign up.
2. Create an API key. No card is needed for `:free` models.
3. In LETSDIVE: Settings → Provider Center → paste the key → Save key →
   Run connection test. **Never paste the key into chat.**
4. The key is encrypted with an Android Keystore key, excluded from
   backup, never logged, and sent only to `openrouter.ai` over HTTPS.
   Delete it in Provider Center and/or revoke it in the console any time.
