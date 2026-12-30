# LETSDIVE v1.5.1 — RPM self-throttling + unlimited reconnect

You give the assignment once. LETSDIVE owns the process — including
when your free AI hits its per-minute limit.

## What's new

- **It learns your key's limit by itself.** Connect a key (Test), and
  LETSDIVE reads the provider's own rate-limit headers to learn that
  key's requests-per-minute and per-day limits. Every later response
  keeps the numbers fresh. Provider Center shows the learned limit in
  plain words.
- **It stays inside the limit.** Before each model call, a
  per-provider limiter checks the minute window. Full window? It
  waits for a slot — "Waiting for Gemini limit, resumes in 12s" —
  instead of firing and getting rate-limited.
- **It reconnects until the limit restores — unlimited.** If a
  provider still returns 429, LETSDIVE cools it down and switches to
  the next fallback AI. If all of them are limited, it waits for the
  earliest reset and tries the whole chain again, round after round,
  with no 5-try or 10-try give-up. Your task and progress are kept
  the whole time. Stop/Pause ends the wait instantly.
- Permanent problems (wrong key, safety refusal) are never retried
  or bypassed. Waiting never spends money: zero-spend is unchanged.

## Install

Download `letsdive-1.5.1-stable.apk` (Android 8.0+). Updates install
over v1.5.0/v1.4.2 in place and keep your data and keys (same
permanent signing key).

## Verification

Unit tests, lint and signed release build evidence are in the
v1.5.1 report in the repository. Device and live-provider behaviour
are still being validated on real hardware — please report issues.

MIT licensed.
