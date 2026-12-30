package app.letsdive.core.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * v1.5.1 owner directive: learn each key's RPM from its own headers,
 * stay inside it, and on limit exhaustion wait-and-resume unlimited
 * rounds until the limit restores or the owner stops.
 */
class RateLimitTest {
    private val now = 1_700_000_000_000L

    // --- Header learning -------------------------------------------------

    @Test fun learnsRpmFromOpenAiStyleHeaders() {
        val s = RateLimitHeaders.parse(
            mapOf(
                "x-ratelimit-limit-requests" to "20",
                "x-ratelimit-remaining-requests" to "19",
                "x-ratelimit-reset-requests" to "42s",
            ),
            now,
        )
        assertEquals(20, s.limitRequests)
        assertEquals(19, s.remainingRequests)
        assertEquals(now + 42_000L, s.resetAtMillis)
        assertEquals(20, s.learnedRpm)
        assertNull(s.learnedRpd)
    }

    @Test fun learnsFromAnthropicHeadersWithIsoReset() {
        val s = RateLimitHeaders.parse(
            mapOf(
                "anthropic-ratelimit-requests-limit" to "50",
                "anthropic-ratelimit-requests-remaining" to "0",
                "anthropic-ratelimit-requests-reset" to
                    "2023-11-14T22:14:20Z",
            ),
            now,
        )
        assertEquals(50, s.limitRequests)
        assertEquals(0, s.remainingRequests)
        assertEquals(now + 60_000L, s.resetAtMillis)
        assertEquals(50, s.learnedRpm)
    }

    @Test fun durationAndEpochResetFormsParse() {
        assertEquals(now + 360_000L, RateLimitHeaders.parseResetAt("6m0s", now))
        assertEquals(now + 90_500L, RateLimitHeaders.parseResetAt("1m30.5s", now))
        assertEquals(now + 500L, RateLimitHeaders.parseResetAt("500ms", now))
        assertEquals(now + 30_000L, RateLimitHeaders.parseResetAt("30", now))
        assertEquals(
            1_700_000_060_000L,
            RateLimitHeaders.parseResetAt("1700000060", now),
        )
        assertEquals(
            1_700_000_060_000L,
            RateLimitHeaders.parseResetAt("1700000060000", now),
        )
    }

    @Test fun retryAfterSecondsAndHttpDateParse() {
        assertEquals(17_000L, RateLimitHeaders.parseRetryAfter("17", now))
        val date = java.time.ZonedDateTime.ofInstant(
            java.time.Instant.ofEpochMilli(now + 120_000L),
            java.time.ZoneOffset.UTC,
        ).format(java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
        assertEquals(120_000L, RateLimitHeaders.parseRetryAfter(date, now))
    }

    @Test fun longResetWindowInfersDailyLimitNotRpm() {
        val s = RateLimitHeaders.parse(
            mapOf(
                "x-ratelimit-limit-requests" to "50",
                "x-ratelimit-remaining-requests" to "0",
                "x-ratelimit-reset-requests" to "10h0m0s",
            ),
            now,
        )
        assertEquals(50, s.learnedRpd)
        assertNull(s.learnedRpm)
    }

    @Test fun noHeadersLearnsNothingInvented() {
        val s = RateLimitHeaders.parse(emptyMap(), now)
        assertTrue(s.isEmpty)
        assertNull(s.learnedRpm)
        assertNull(s.learnedRpd)
    }

    // --- Sliding-window limiter -------------------------------------------

    @Test fun limiterWaitsForSlotInsideRpmWindow() {
        val limiter = RateLimiter(catalogueRpm = 2)
        assertEquals(0L, limiter.waitMillis(now))
        limiter.recordCall(now)
        limiter.recordCall(now + 10_000L)
        // Window full: next slot frees when the oldest call ages out.
        assertEquals(40_000L, limiter.waitMillis(now + 20_000L))
        assertEquals(0L, limiter.waitMillis(now + 60_001L))
    }

    @Test fun learnedRpmReplacesCatalogueSeed() {
        val limiter = RateLimiter(catalogueRpm = 20)
        limiter.learn(
            RateLimitSnapshot(learnedRpm = 5, remainingRequests = 4),
            now,
        )
        assertEquals(5, limiter.effectiveRpm)
        repeat(5) { limiter.recordCall(now + it * 1_000L) }
        assertTrue(limiter.waitMillis(now + 5_000L) > 0L)
    }

    @Test fun providerRemainingZeroBlocksUntilReset() {
        val limiter = RateLimiter(catalogueRpm = null)
        limiter.learn(
            RateLimitSnapshot(
                remainingRequests = 0,
                resetAtMillis = now + 45_000L,
            ),
            now,
        )
        assertEquals(45_000L, limiter.waitMillis(now))
        assertEquals(0L, limiter.waitMillis(now + 45_001L))
    }

    @Test fun retryAfterTeachesLimiterToWait() {
        val limiter = RateLimiter()
        limiter.learn(RateLimitSnapshot(retryAfterMillis = 30_000L), now)
        assertEquals(30_000L, limiter.waitMillis(now))
    }

    // --- Wait-and-resume policy -------------------------------------------

    @Test fun permanentErrorsNeverWaitRetried() {
        for (kind in listOf(
            ProviderErrorKind.AUTH,
            ProviderErrorKind.BAD_REQUEST,
            ProviderErrorKind.MALFORMED_RESPONSE,
            ProviderErrorKind.BLOCKED_LOCALLY,
            ProviderErrorKind.SAFETY_REFUSAL,
        )) {
            assertFalse(
                "$kind must not wait-retry",
                WaitResumePolicy.isWaitable(ProviderFailure(kind, "x")),
            )
        }
        assertTrue(
            WaitResumePolicy.isWaitable(
                ProviderFailure(ProviderErrorKind.RATE_LIMITED, "x"),
            ),
        )
        assertTrue(
            WaitResumePolicy.isWaitable(
                ProviderFailure(ProviderErrorKind.TRANSIENT, "x"),
            ),
        )
    }

    @Test fun waitHonoursEarliestResetWithFloorAndCap() {
        // Reset in 12s: wait about that, never a retry storm.
        val w = WaitResumePolicy.waitMillis(1, now + 12_000L, now)
        assertTrue(w in 12_000L..14_000L)
        // Reset already passed: still the minimum wait.
        assertTrue(
            WaitResumePolicy.waitMillis(3, now - 5_000L, now) >=
                WaitResumePolicy.MIN_WAIT_MILLIS,
        )
        // Daily reset far away: single sleep capped, rechecked.
        assertEquals(
            WaitResumePolicy.MAX_RECHECK_MILLIS,
            WaitResumePolicy.waitMillis(1, now + 10 * 3_600_000L, now),
        )
    }

    @Test fun unknownResetBacksOffAndCaps() {
        assertTrue(WaitResumePolicy.backoffMillis(1) == 30_000L)
        assertTrue(
            WaitResumePolicy.backoffMillis(2) >
                WaitResumePolicy.backoffMillis(1),
        )
        assertEquals(
            WaitResumePolicy.MAX_RECHECK_MILLIS,
            WaitResumePolicy.backoffMillis(50),
        )
    }

    @Test fun unlimitedRoundsUntilRpmRestores() {
        // Simulated clock: provider cooling for 25 rounds of waits,
        // far beyond any 5/10 reconnect cap, then it answers.
        var clock = now
        val readyAt = now + 200 * 60_000L
        var round = 1
        var answered = false
        while (round <= 1_000) {
            if (clock >= readyAt) {
                answered = true
                break
            }
            clock += WaitResumePolicy.waitMillis(round, readyAt, clock)
            round++
        }
        assertTrue("must keep reconnecting until RPM restores", answered)
        assertTrue("rounds must exceed 10, was $round", round > 10)
    }

    @Test fun stopDuringWaitCancelsPromptly() = runBlocking {
        val job = async {
            // Same cancellable chunked delay ProviderService uses.
            var left = 60_000L
            while (left > 0) {
                val chunk = minOf(left, 1_000L)
                delay(chunk)
                left -= chunk
            }
            "finished"
        }
        delay(50L)
        val started = System.currentTimeMillis()
        job.cancel()
        try {
            job.await()
            fail("cancelled wait must not finish")
        } catch (e: CancellationException) {
            // expected: stop wins immediately
        }
        assertTrue(System.currentTimeMillis() - started < 2_000L)
    }

    // --- Waitable-route detection ------------------------------------------

    private fun candidate(
        health: ProviderHealth?,
        usage: RouteUsage = RouteUsage(0),
        hasKey: Boolean = true,
    ): ChainCandidate {
        val provider = ProviderRegistry.provider("openrouter")!!
        return ChainCandidate(
            provider = provider,
            model = provider.defaultModel,
            hasKey = hasKey,
            usage = usage,
            health = health,
            testPassed = true,
        )
    }

    @Test fun coolingRouteIsWaitableUntilCooldownEnds() {
        val ready = FallbackChain.waitableReadyAt(
            candidate(
                ProviderHealth(
                    "openrouter",
                    cooldownUntilMillis = now + 90_000L,
                ),
            ),
            now,
        )
        assertEquals(now + 90_000L, ready)
    }

    @Test fun learnedRpdAloneNeverRestsRoute() {
        // v1.6.0: learned/published daily numbers are information
        // only. Even past them locally, route is eligible now and
        // not "waitable" - only a real provider 429 cooldown waits.
        val c = candidate(
            ProviderHealth(
                "openrouter",
                learnedRpd = 50,
                limitResetAtMillis = now + 5 * 3_600_000L,
            ),
            usage = RouteUsage(requestsToday = 10_000),
        )
        assertNull(FallbackChain.waitableReadyAt(c, now))
        assertNull(
            FallbackChain.skipReason(
                c, setOf(Capability.TEXT),
                DataSensitivity.PERSONAL, now,
            ),
        )
    }

    @Test fun providerCooldownStillWaitableAfterHeavyUse() {
        val ready = FallbackChain.waitableReadyAt(
            candidate(
                ProviderHealth(
                    "openrouter",
                    learnedRpd = 50,
                    cooldownUntilMillis = now + 90_000L,
                ),
                usage = RouteUsage(requestsToday = 10_000),
            ),
            now,
        )
        assertEquals(now + 90_000L, ready)
    }

    @Test fun permanentStatesAreNotWaitable() {
        // No key: waiting fixes nothing.
        assertNull(
            FallbackChain.waitableReadyAt(
                candidate(null, hasKey = false), now,
            ),
        )
        // Auth-quarantined: owner must fix the key.
        assertNull(
            FallbackChain.waitableReadyAt(
                candidate(
                    ProviderHealth(
                        "openrouter",
                        cooldownUntilMillis = now + 60_000L,
                        lastErrorKind = ProviderErrorKind.AUTH.name,
                    ),
                ),
                now,
            ),
        )
        // Healthy route: eligible now, nothing to wait for.
        assertNull(FallbackChain.waitableReadyAt(candidate(null), now))
    }

    @Test fun statusAndLearnedLinesArePlainWords() {
        assertEquals(
            "Waiting for Gemini limit, resumes in 12s",
            WaitResumePolicy.statusLine("Gemini", 12_000L, 1),
        )
        assertTrue(
            WaitResumePolicy.statusLine("Gemini", 12_000L, 4)
                .contains("round 4"),
        )
        assertTrue(
            WaitResumePolicy.learnedLine(20, null)!!
                .contains("20 requests per minute"),
        )
        assertNull(WaitResumePolicy.learnedLine(null, null))
    }

    @Test fun malformedZeroNegativeAndHugeHeadersAreSafe() {
        val s = RateLimitHeaders.parse(
            mapOf(
                "x-ratelimit-limit-requests" to "-5",
                "x-ratelimit-remaining-requests" to "garbage",
                "x-ratelimit-reset-requests" to "whenever",
                "retry-after" to "999999999",
            ),
            now,
        )
        assertNull(s.limitRequests)
        assertNull(s.remainingRequests)
        assertNull(s.resetAtMillis)
        // Huge Retry-After clamped to the 7-day sanity cap.
        assertEquals(
            RateLimitHeaders.MAX_RESET_AHEAD_MILLIS, s.retryAfterMillis,
        )
        val zero = RateLimitHeaders.parse(
            mapOf("x-ratelimit-limit-requests" to "0"), now,
        )
        assertNull(zero.limitRequests)
        assertNull(zero.learnedRpm)
    }

    @Test fun backwardsClockJumpDoesNotCreateHugeWindowWait() {
        val limiter = RateLimiter(catalogueRpm = 1)
        limiter.recordCall(now)
        // Clock jumps back an hour: wait capped at one window.
        assertEquals(
            RateLimiter.WINDOW_MILLIS,
            limiter.waitMillis(now - 3_600_000L),
        )
    }

    @Test fun tryAcquireIsAtomicUnderConcurrency() {
        val limiter = RateLimiter(catalogueRpm = 5)
        val granted = java.util.concurrent.atomic.AtomicInteger(0)
        val threads = (1..20).map {
            Thread {
                if (limiter.tryAcquire(now) == 0L) {
                    granted.incrementAndGet()
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(5, granted.get())
    }

    @Test fun seededWindowSurvivesProcessDeath() {
        val limiter = RateLimiter(catalogueRpm = 2)
        limiter.seedCallTimes(
            listOf(now - 10_000L, now - 5_000L, now - 120_000L), now,
        )
        assertTrue(limiter.waitMillis(now) > 0L)
        assertEquals(2, limiter.callTimesSnapshot(now).size)
    }

    @Test fun classifierCarriesLearnedLimitsOn429() {
        val snapshot = RateLimitHeaders.parse(
            mapOf(
                "x-ratelimit-limit-requests" to "20",
                "x-ratelimit-remaining-requests" to "0",
                "x-ratelimit-reset-requests" to "30s",
                "retry-after" to "30",
            ),
            now,
        )
        val failure = ErrorClassifier.fromHttpStatus(429, "30", snapshot)
        assertEquals(ProviderErrorKind.RATE_LIMITED, failure.kind)
        assertEquals(30_000L, failure.retryAfterMillis)
        assertEquals(20, failure.rateLimit?.learnedRpm)
        assertTrue(WaitResumePolicy.isWaitable(failure))
    }
}
