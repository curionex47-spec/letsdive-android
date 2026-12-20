# LETSDIVE Phase 13.2 — Clickable provider URLs (v1.4.2-phase13, vc16)

Owner: provider URLs not clickable; make every provider URL
clickable, opening in Chrome.

Audit: only URL displays app-wide were in Provider Center —
"Get a key: <console>" dead text on usable cards, Docs/Pricing
inside the Details text blob, custom providers showed no link.
Skills GitHub field is an input, not a display. No other UI URL
text exists.

Implemented: pure ExternalLinkRules (https-only validation —
rejects http, javascript/file/intent schemes, embedded
credentials, {placeholder}/<region> template hosts, malformed
hosts; intent spec VIEW+BROWSABLE+NEW_TASK, Chrome package
preferred) + design-system ExternalLinkText/openExternalUrl
(Chrome first via explicit package, default-browser fallback,
plain toast if no browser, never crashes; underlined link colour,
external arrow, 48dp touch target, screen-reader label).
Wired: Get-a-key link on ALL provider cards (usable, registry-
only, local), Docs/Pricing/Get-a-key links in Details, custom
provider "Your endpoint" link, typed base URL in add-provider
form once valid.

Evidence: compile PASS; 339/339 unit tests PASS via JUnitCore
(333 + 6 ExternalLinkTest); lint 0 errors; assemble PASS;
aapt2 app.letsdive vc16 1.4.2-phase13 min26/target36,
permissions unchanged. No GitHub writes.
NOT RUN: Realme device tap-to-Chrome behaviour, GitHub Actions.
