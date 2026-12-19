# Provider Master Catalogue

51 entries, last checked 2026-12-19. Full typed table with sources:
[PROVIDER_REGISTRY.md](PROVIDER_REGISTRY.md). Code:
`core/provider/ProviderCatalogue.kt`; status enum `RegistryStatus`
(INTEGRATED / LOCAL_WORKING / REGISTRY_ONLY / NOT_BUNDLED /
RESEARCH_ONLY / TRIAL_GATED) derived in `CapabilityChains.kt`.
Catalogue != integrated — each entry's integration status is the
truth. Profile fields per entry: id, name, category, capabilities,
docs/pricing/console URLs, free status, verified model(s), verified
endpoint, privacy class + summary, card requirement, region note,
last-checked date, integration status, key id, plain-words note.
