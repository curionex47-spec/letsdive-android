# LETSDIVE v1.5.0 — First stable release

LETSDIVE is an autonomous assistant that operates your Android phone:
say what you want done, and it plans, opens apps, moves a visible
cursor to the real target, taps, types, searches, verifies the result
and keeps going — silently, with a small control pill and a text bubble
under the cursor.

## Highlights

- **Voice that listens first** — tap the mic once, it stays open, hears
  the whole command, then works. Say "stop" to stop instantly.
- **Silent by design** — one mode, text replies only, no wasted tokens.
- **Real grounding** — accessibility tree first, vision-model coordinate
  grounding when a screen is too thin to read; cursor taps the exact
  target centre and verifies.
- **82 built-in skills**, auto-selected and combined into
  dependency-aware plans; safe ZIP/GitHub skill import with quarantine.
- **Free-provider ecosystem** — 51-provider researched catalogue,
  quality-first free fallback chain, hard zero-spend rule, custom
  OpenAI/Anthropic-compatible providers with auto-detection and
  usable-model fetch. Test first, then save.
- **Persistent work** — todo lists, checkpoints, auto-resume, session
  history and a truthful Activity History.
- **Privacy** — keys in the Android Keystore, no cloud backup, HTTPS
  only, password fields redacted and never acted on, review card before
  sends/payments/deletes.

## Install

Download `letsdive-1.5.0.apk` below and open it on your phone
(Android 8.0+). Allow installs from that source when Android asks.
Updates install over the top and keep your data; every release is
signed with the same permanent key (certificate SHA-256
`c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`).

You will need a free API key from a supported provider (for example
Google AI Studio or OpenRouter): Providers → Get a key → paste → Test →
Save. Then tap **Start autopilot**.

## Verification

- Unit tests: **351/351 PASS** (37 classes, JUnitCore on the
  Gradle-compiled classes; CI runs `testDebugUnitTest`).
- Lint: **0 errors** (30 warnings, 6 hints — benign, listed in the
  audit report). Release build: R8-minified, stable-signed.
- `letsdive-1.5.0.apk`: 1,966,584 bytes, SHA-256
  `de2e439746d61533dede4f7efcdc75655bb53a57c75c3bbc2f081dc774ffa89c`.
- Debug APK: 14,329,819 bytes, SHA-256
  `e81c4bf1295379906b8c89031e74d1e14207347588d0f8138f08ed7c3c003eca`.
- Both APKs verified with apksigner: certificate SHA-256
  `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`;
  aapt2: `app.letsdive`, versionCode 18, versionName 1.5.0,
  minSdk 26, targetSdk 36.
- Device behaviour and live provider calls are reported honestly in the
  audit report; passing tests are not presented as a device pass.

## Known limitations

Free tiers have real daily limits; complex multi-app workflows can
still fail; some apps expose little to accessibility services;
on-device model downloads stay disabled until verified; executable
plugins are not supported (declarative only). Full list in the README.
