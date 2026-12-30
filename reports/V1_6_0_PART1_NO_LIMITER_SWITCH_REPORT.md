# LETSDIVE v1.6.0 Part 1 — No App Request Limiter + Mid-Task Switch Continuation

Date: 2026-12-30. Staging only, no GitHub writes, no owner keys used.
This is part 1 of the single upcoming v1.6.0 release (versionName
1.6.0, versionCode 20); further phases land on top in same staging
before the one release.

## Owner directives implemented

1. "Remove this request limiter. It should use as much request as it
   needs. For any task." (device screenshot of the Provider Center
   daily-limit card: "0 of 50 free requests used today", slider,
   "After 50 requests a day, that AI rests until tomorrow.")
2. When one provider goes down / its limit ends, automatically switch
   to another model that continues the task from where it left off.

## Removed (app-imposed limiter, completely)

- Provider Center daily-limit card, progress bar, "Hide daily limit"
  toggle and slider UI deleted.
- Settings `providerDailyCap` / `providerReserveRequests`, their
  DataStore keys and setters deleted; legacy keys in older installs
  are ignored on read (update in place, no destructive migration,
  Room schema untouched at v11).
- `RouteUsage` is information-only (`requestsToday`); local cap,
  reserve, `effectiveLimit()` and `exhausted()` deleted.
- Fallback chain no longer skips/rests a route for published free
  RPD or learned RPD vs local counting; `waitableReadyAt` no longer
  waits for a daily reset based on local counting.
- Zero-Spend firewall quota guard (`QUOTA_EXHAUSTED`/`QUOTA_UNKNOWN`,
  `quotaUsed`/`quotaLimit`) deleted; pricing/trial/paid/unknown
  routing rules unchanged.
- Auto-resume quota gate (`quotaAvailable`) deleted.
- Published-RPD routing score bonus removed (no deprioritising by
  quota); routing-pipeline step relabelled.
- Usage line is information only: "N requests used today".
  Learned per-day limits still display as plain provider-limit
  information in Provider Center; they never gate routing.

## Kept (provider-imposed limits only)

- Per-key RPM auto-learn from rate-limit headers + sliding-window
  self-throttle inside provider RPM.
- 429 cooldown/Retry-After, fallback switching, unlimited
  wait-and-resume when providers themselves rate-limit.
- Zero-spend routing, permanent-error/refusal/safety rules.

## Mid-task switch continuation (verified + improved)

- Existing mechanism verified end-to-end in `ProviderService`:
  mid-task failure/limit switches to the next fallback model in the
  same call; the next model receives the identical message list
  (task state/checkpoint/journal/observation/criteria as recorded in
  the prompt, vision frame included) preceded by a redacted handoff
  note with idempotency marker and do-not-repeat instruction. Same
  step continues; task/todo/checkpoint untouched; owner not asked.
- Bubble/Activity switch line improved to plain words with reason:
  "Gemini limit reached, continuing with Groq" (429) /
  "Gemini unavailable, continuing with Groq" (other switchable
  failures), wired with previous provider + failure kind.

## Tests

Limiter tests removed/replaced with no-cap proofs:
- Router selects preferred route at 10,000 requests today.
- Chain does not skip heavy-use routes; learned RPD alone never
  rests a route and is not waitable; provider cooldown still
  waitable/switchable after heavy use.
- Firewall allows 1,000 repeated evaluations (no count block).
- New mid-task test: Gemini cooling mid-task -> Groq selected,
  identical messages + vision frame preserved, handoff note carries
  checkpoint and do-not-repeat, switch line exact.
- 429 fallback/wait tests from v1.5.1 retained.

Audit: grep sweep for limiter remnants clean (only historical
CHANGELOG entry for v1.5.1 remains); one compile error in learned-
limit wording and one test-order expectation found and fixed;
final cycle clean. Necessary rechecks only.

## Evidence

- Compile: PASS (`compileDebugUnitTestKotlin`, debug + release).
- Tests: **374/374 PASS** (38 classes, JUnitCore on Gradle-compiled
  classes; sandbox blocks Gradle test executor localhost TCP).
- Lint: **0 errors** (32 warnings, 5 hints).
- Debug APK: 13,885,627 B, SHA-256
  `ae0254ddbbbbd407181b4b05f0628fd06f0224286ae4090c17c2b204a972cbcd`.
- Release APK (R8): 1,966,584 B, SHA-256
  `752d522d66c1bc4443cf0b977616d09b1f4ff2bd709959cb5250b52211753ee4`.
- apksigner: cert SHA-256
  `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`
  (CN=LETSDIVE). aapt2: `app.letsdive` vc20 `1.6.0`, min26/target36.
- Secret scan: clean (only fake redaction-test fixtures).
- Device/live/Actions: **NOT RUN**.

## Changed files (25 + this report)

CHANGELOG.md, README.md, RELEASE_NOTES_v1.6.0.md,
app/build.gradle.kts, AutoResumeManager.kt, AutoResume.kt,
CapabilityChains.kt, FallbackChain.kt, MasterRouting.kt,
ProviderCore.kt, ProviderRegistry.kt, RateLimit.kt,
Phase10Logic.kt, ZeroSpendFirewall.kt, Repositories.kt,
ProviderService.kt, ProviderCenterScreen.kt,
ZeroSpendFirewallTest.kt, AutoResumeTest.kt,
CapabilityChainsTest.kt, MasterRoutingTest.kt,
ProviderCatalogueTest.kt, ProviderCoreTest.kt, RateLimitTest.kt,
Phase10LogicTest.kt, docs/IMPLEMENTATION_STATUS.md.
Old latest report renamed without prefix.
