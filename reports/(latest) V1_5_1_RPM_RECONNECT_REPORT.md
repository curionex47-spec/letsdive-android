# LETSDIVE v1.5.1 — RPM Self-Throttling + Unlimited Reconnect Report

Date: 2026-12-30 IST. Staging only; no GitHub writes by this agent.
Owner directive: model fallback kept; on RPM limit reconnect/retry
unlimited rounds until restored (never give up after 5/10); on
connecting an API key, automatically fetch/learn that key's RPM
limit, set it itself, and work inside the RPM limit.

## What was implemented

- **Header learning** (`core/provider/RateLimit.kt`): on Test/connect
  and every chat response, adapters (OpenAI-compatible + Anthropic-
  compatible, incl. custom providers) capture rate-limit headers —
  `x-ratelimit-limit/remaining/reset-requests` variants,
  `anthropic-ratelimit-requests-*`, RFC `ratelimit-*`, `Retry-After`
  (delta-seconds, duration strings like `6m0s`, epoch s/ms, ISO-8601
  instant/offset, HTTP date). RPM vs RPD inferred from reset window;
  nothing invented when headers are absent. Malformed/zero/negative
  values rejected; huge reset/Retry-After clamped to 7 days.
- **Persistence**: learned RPM/RPD/reset/remaining on
  `provider_health` (Room v10→v11, additive nullable columns, schema
  `11.json` exported, no destructive migration). Learned limits
  survive key re-save; data wipe clears them + windows.
- **Self-throttling**: per-provider sliding-window limiter (60 s),
  seeded from catalogue `publishedFreeRpm`, tightened/replaced by
  learned RPM, honouring provider remaining=0 until reset. Atomic
  `tryAcquire` (concurrent commands cannot both take the last slot).
  Before each model call the chain prefers a route with a free slot;
  if all windows are full it waits for the soonest slot with bubble/
  Activity status ("Waiting for Gemini limit, resumes in 12s"),
  rechecking at a 15-minute cap. Call window persisted in
  SharedPreferences and re-seeded after process death, so a restart
  mid-wait cannot burst over RPM.
- **Unlimited wait-and-resume**: 429 honours Retry-After/cooldown
  (provider reset wins when later) and switches to the next fallback
  provider. If all routes are cooling/circuit-resting/daily-
  exhausted, wait until earliest reset (daily: learned reset or UTC
  day end; unknown reset: exponential backoff to 15-min recheck) and
  retry the whole chain — unlimited rounds, floor 5 s + jitter, no
  retry storm. Settings/keys re-read each round, so adding a key or
  switching provider mid-wait is picked up. Task/checkpoint untouched
  by waiting. Stop cancels the wait immediately; Pause freezes it
  (agent + project worker wired) and resume continues it.
- **Permanent errors never retried/bypassed**: auth, bad request,
  malformed response, local block, safety refusal. Zero-spend
  unchanged; waiting never pays.
- **Vision route**: single round, never waits (main loop call does
  the waiting), still self-throttled by slot preference.
- **Provider Center**: learned limit shown in plain words on provider
  cards (incl. custom) and in the fallback-order list.
- Version 1.5.1, versionCode 19. CHANGELOG, RELEASE_NOTES_v1.5.1.md,
  README provider section + 376-test badge, IMPLEMENTATION_STATUS
  updated.

## Audit / fix cycles (honest count)

1. **Cycle 1** — found: limiter re-seeded from stale persisted
   remaining on every pick (undoing live decrements); non-atomic
   acquire under concurrent commands; process-death window loss;
   pause not honoured during wait; vision could wait; huge
   Retry-After/reset unclamped; negative/zero limits accepted;
   backwards clock jump → huge window wait. All fixed + tests.
2. **Cycle 2** — found: custom-provider cards lacked learned-limit
   line; edge tests missing (malformed headers, concurrency,
   seeded window). Fixed + tests.
3. **Cycle 3** — found: dedup skip burned an RPM slot; pause gate
   missing before firing; stale candidate snapshot hid fresh 429
   cooldown; provider switch/key-add mid-wait not picked up;
   project-worker pause not wired; one compile error from the
   settings-refresh edit (caught by build, fixed). All fixed.
4. **Cycle 4** — found: data wipe left rate windows/learned state
   behind (in-memory + prefs). Fixed (`clearRateState` + wipe list);
   one compile error from package shadowing (caught, fixed).
5. **Cycle 5 (confirming)** — full compile + test + lint + APK
   verification; one test-logic failure (simulated rounds vs 15-min
   recheck cap) fixed in the test, not the product. No new product
   issues found.

## Evidence

- Compile debug + unit-test + release Kotlin: **PASS**
- Unit tests (JUnitCore on Gradle-compiled classes, sandbox method):
  **376/376 PASS**, 38 test classes (25 new RateLimitTest tests:
  header variants/learning, limiter window math, wait-until-slot,
  remaining=0 block, unlimited rounds >10 simulated, stop-during-
  wait cancellation, permanent errors not retried, daily reset wait,
  malformed/huge headers, clock jump, atomic acquire, seeded window)
- Lint: **0 errors** (31 warnings, 6 hints — pre-existing classes)
- assembleDebug: 14,169,627 B,
  SHA-256 `2f4d832285549b7f28f47d91756f551968adf06ad5b80358b7e8c48ed061ccfa`
- assembleRelease (R8, permanent keystore): 1,966,584 B,
  SHA-256 `99924f2937040375a87161c7efb9a31da8679037a943f07b7214177985174eb7`
- Cert (apksigner): `CN=LETSDIVE, O=LETSDIVE, C=IN`, SHA-256
  `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`
- aapt2: `app.letsdive` versionCode 19, versionName 1.5.1,
  minSdk 26, targetSdk 36
- Secret scan (key-shaped patterns over changed source/docs): clean
- Device behaviour: **NOT RUN**. Live provider/header behaviour:
  **NOT RUN** (no owner keys used; keys stay in-app only).
  GitHub Actions: **NOT RUN**.

## Changed files (21 + this report; old latest report renamed)

- CHANGELOG.md
- README.md
- RELEASE_NOTES_v1.5.1.md (new)
- app/build.gradle.kts
- app/schemas/app.letsdive.data.LetsdiveDatabase/11.json (new)
- app/src/main/java/app/letsdive/agent/AgentRunner.kt
- app/src/main/java/app/letsdive/core/provider/FallbackChain.kt
- app/src/main/java/app/letsdive/core/provider/ProviderCore.kt
- app/src/main/java/app/letsdive/core/provider/ProviderRegistry.kt
- app/src/main/java/app/letsdive/core/provider/RateLimit.kt (new)
- app/src/main/java/app/letsdive/data/DataWiper.kt
- app/src/main/java/app/letsdive/data/ProviderData.kt
- app/src/main/java/app/letsdive/data/TaskDatabase.kt
- app/src/main/java/app/letsdive/project/ProjectWorkerRunner.kt
- app/src/main/java/app/letsdive/provider/CustomProviders.kt
- app/src/main/java/app/letsdive/provider/OpenAiCompatibleAdapter.kt
- app/src/main/java/app/letsdive/provider/ProviderService.kt
- app/src/main/java/app/letsdive/ui/providers/ProviderCenterScreen.kt
- app/src/test/java/app/letsdive/core/provider/RateLimitTest.kt (new)
- docs/IMPLEMENTATION_STATUS.md
- reports/(latest) V1_5_1_RPM_RECONNECT_REPORT.md (new)
- reports/V1_5_0_FIRST_STABLE_RELEASE_REPORT.md (renamed from latest)
