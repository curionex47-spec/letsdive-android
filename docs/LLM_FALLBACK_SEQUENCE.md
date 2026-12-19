# LLM Fallback Sequence

Exact 18-step order: Gemini, Groq, Requesty, OpenRouter, Cloudflare,
Z.AI/GLM, SambaNova, Cerebras (trial-gated), NVIDIA NIM, Alibaba
Model Studio, Cohere, OpenTyphoon, Scaleway, AnyAPI, LLM7, Merkium,
Api.Airforce, UnoRouter.

Order is not permission: auto-skip unavailable/incompatible/paid/
unverified/out-of-quota; research-only (Z.AI, AnyAPI, LLM7, Merkium,
Api.Airforce, UnoRouter) auto-skip until verified/test-passed; trial
only owner-enabled (default off) + test-passed; Gemini/Groq exact
free quota unverifiable officially, test-pass gate. Manual Test
always possible with the owner's key. Details:
[AI_FALLBACK_SEQUENCE.md](AI_FALLBACK_SEQUENCE.md),
[PROVIDER_ROUTING_POLICY.md](PROVIDER_ROUTING_POLICY.md).
