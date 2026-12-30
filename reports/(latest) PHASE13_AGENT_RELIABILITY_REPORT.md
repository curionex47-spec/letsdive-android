# LETSDIVE Phase 13 — Agent reliability deep fix (v1.4.0-phase13, vc14)

Owner v1.3 device evidence: agent acted on partial voice command, opened
YouTube by intent (cursor not on icon), "screen can't be read" dead-end on
YouTube Shorts despite screen share, could not click on-screen items;
vertical-text UI squeeze, faded broken Delete, bottom-nav overlap,
line-by-line recent-task spam.

Root causes: snapshot used only active-window root (null root = empty
0x0 screen, instant UNSUPPORTED fail, no retry/vision); OPEN_APP had no
cursor target; element-less scroll/swipe always failed; screen-share
frames never consumed, provider calls text-only; one-shot voice
dispatched partials; provider Test required saved key and tested old key;
squeezed Rows crushed labels vertical; content under floating nav.

Fixes: wait-for-stable screen + merged interactive-window roots; thin
semantics + screen share -> captured frame -> vision provider (Gemini
first) structured coordinate grounding, cursor to exact centre, tap,
verify; human-like app open (find icon, cursor, tap; intent fallback
only); element-less scroll/swipe fixed. TTS + modes removed, one silent
mode, text bubble only. Continuous listening (tap once), whole command
heard first (final + 1.2s silence), queue, immediate stop. Session boxes
with auto headline (Room v10), expand for command lines, solid Delete +
confirm. Custom provider (base URL, model, key, chain position) with
OpenAI/Anthropic adapters and auto-detection (URL hints + /v1/models
probe, key only to entered host); ALL providers Test-first -> green ->
Save. UI squeeze root-fixed in design system + FlowRow audit, insets/nav
padding, contrast.

Evidence: 323/323 tests PASS (282 + 41), lint 0 errors, assemble PASS,
APK 13,803,675 B SHA-256 f9c45a8a...e577, aapt2 vc14 1.4.0-phase13,
permissions unchanged, remnant grep clean.
NOT RUN: Realme device, live provider/vision/detection calls, Room
v9->v10 on device, GitHub Actions. OCR not bundled/faked.
