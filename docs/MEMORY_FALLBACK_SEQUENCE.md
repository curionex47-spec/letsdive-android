# Memory Fallback Sequence

Local ONNX embeddings (not bundled) → Jina Embeddings (REST adapter,
trial tokens) → Cohere Embed (REST adapter, trial key) → Cohere
Rerank → Jina Rerank → Cloudflare embeddings (registry-only; no
verified embedding model catalogued) → SQLite lexical fallback.
Honest note: shipped memory search is SQLite LIKE ranking; FTS5 is
not shipped.
