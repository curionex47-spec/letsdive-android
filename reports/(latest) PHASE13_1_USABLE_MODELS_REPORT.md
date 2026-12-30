# LETSDIVE Phase 13.1 — Usable-model fetch (v1.4.1-phase13, vc15)

Owner directive: entering endpoint/base URL + API key for a custom
provider must fetch available models and show/use ONLY models usable
in the LETSDIVE workflow; never show/use unusable models.

Implemented: form flow is now 1 Detect & fetch models -> pick from
usable-only list -> 2 Test selected model -> 3 Save provider.
Detection unchanged (OpenAI/Anthropic auto-detect). Fetch: GET
{base}/models, key only to entered host, shape-specific auth headers
(Bearer / x-api-key+anthropic-version), no redirects, 4 MiB bound,
20s read timeout, Anthropic pagination merged (max 3 pages).
Classification metadata-first (modalities incl. OpenRouter
architecture, supported_parameters, context, deprecation) then
conservative name heuristics: usable = chat/text generation, vision
flagged, tools/JSON preferred; excluded = embeddings, rerank,
TTS/STT/audio-only, image/video generation, moderation/guard,
realtime, legacy completion, deprecated/retired. Unknown chat-like
included marked "unverified". Auto-pick best (vision+tools+JSON+
context, tiny variants deprioritised) preselected; owner can change;
search when >8 usable; count line "N models found, M usable here".
Manual model entry only when fetch fails, plain reason shown.
URL/key/kind edits invalidate list, selection and green test.
Detect & Test suggestion now auto-pick usable, never raw first entry.
Built-in providers deliberately do not fetch /models: catalogue
models are curated usable/free-verified; raw lists could surface
paid/non-chat models against zero-spend. Documented in code/README.

Evidence: compile PASS; 333/333 unit tests PASS via JUnitCore
(323 + 10 new ModelDiscoveryTest: OpenAI/Anthropic/gateway fixture
lists, auto-pick ranking, fetch-fail fallback, invalidation);
lintDebug+assembleDebug BUILD SUCCESSFUL, lint 0 errors;
APK 13,836,439 B SHA-256 7c0ba909...e7ce; aapt2 app.letsdive vc15
1.4.1-phase13 min26/target36, permissions unchanged.
NOT RUN: Realme device, live /models fetch against a real provider
(needs owner key in-app), GitHub Actions.
