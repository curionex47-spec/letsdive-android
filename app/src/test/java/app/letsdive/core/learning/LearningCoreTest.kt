package app.letsdive.core.learning

import app.letsdive.core.memory.MemoryRedactor
import app.letsdive.core.skills.SkillTrust
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Learning from work: lessons after success and failure, redaction
 * (never secrets), draft skills awaiting approval, feed filtering.
 */
class LearningCoreTest {

    private fun successTrace() = TaskTrace(
        task = "Open YouTube and search lofi beats",
        success = true,
        summary = "Search results for lofi beats are showing.",
        steps = listOf(
            TraceStep(
                "Opened YouTube",
                "OPEN_APP|||com.google.android.youtube|",
                "opened YouTube",
            ),
            TraceStep(
                "Tapped Search",
                "TAP|4||com.google.android.youtube|Search",
                "tapped Search",
            ),
            TraceStep(
                "Typed the search",
                "SET_TEXT|2||com.google.android.youtube|lofi beats",
                "typed text",
            ),
            TraceStep(
                "Submitted the search",
                "TAP|9||com.google.android.youtube|Search",
                "pressed keyboard search key",
            ),
        ),
    )

    @Test
    fun `success distils worked steps patterns and a draft skill`() {
        val lesson = LessonDistiller.distil(successTrace(), 1_000)!!
        assertEquals(LEARNED_PROVENANCE, lesson.memoryEntry.provenance)
        assertFalse(lesson.memoryEntry.userConfirmed)
        assertTrue(lesson.memoryEntry.body.contains("What worked"))
        assertTrue(
            lesson.appPatterns.any { it.contains("youtube") },
        )
        // Typed text from signatures is never kept as a pattern.
        assertFalse(
            lesson.appPatterns.any { it.contains("lofi") },
        )
        val draft = lesson.draftSkill
        assertNotNull(draft)
        assertEquals(SkillTrust.DRAFT, draft!!.trust)
        assertFalse(draft.usable) // approval first, then auto-applied
    }

    @Test
    fun `failure distils mistakes and what still worked`() {
        val trace = TaskTrace(
            task = "Book a cab to the airport",
            success = false,
            summary = "Stopped: the pickup field was not on screen.",
            steps = listOf(
                TraceStep(
                    "Opened the cab app",
                    "OPEN_APP|||com.example.cab|",
                    "opened cab app",
                ),
                TraceStep(
                    "Tapped pickup",
                    "TAP|3||com.example.cab|Pickup",
                    "element 3 not on screen",
                ),
                TraceStep(
                    "Tapped a blank area",
                    "TAP|7||com.example.cab|",
                    "refused unlabelled tap",
                ),
            ),
        )
        val lesson = LessonDistiller.distil(trace, 2_000)!!
        assertTrue(lesson.memoryEntry.title.startsWith("Lesson:"))
        assertTrue(lesson.memoryEntry.body.contains("What went wrong"))
        assertEquals(2, lesson.mistakes.size)
        assertEquals(1, lesson.worked.size)
        // Too little worked: no draft skill from a failed trace.
        assertNull(lesson.draftSkill)
    }

    @Test
    fun `secrets are redacted and never stored in lessons`() {
        val trace = TaskTrace(
            task = "Use api_key=sk-1234567890abcdef to log in",
            success = true,
            summary = "Done with password=hunter2secret and " +
                "otp: 482910 and card 4111 1111 1111 1111",
            steps = listOf(
                TraceStep(
                    "Typed sk-1234567890abcdef into the key field",
                    "SET_TEXT|1||com.example.app|sk-1234567890abcdef",
                    "typed text",
                ),
                TraceStep("Tapped Continue", "TAP|2||com.example.app|Go", "tapped"),
                TraceStep("Waited for home", "WAIT|||com.example.app|", "waited"),
                TraceStep("Checked account", "TAP|3||com.example.app|Me", "tapped"),
            ),
        )
        val lesson = LessonDistiller.distil(trace, 3_000)!!
        val everything = lesson.memoryEntry.title + lesson.memoryEntry.body +
            (lesson.draftSkill?.let {
                it.name + it.purpose + it.steps.joinToString() +
                    it.triggers.joinToString()
            } ?: "")
        assertFalse(everything.contains("sk-1234567890abcdef"))
        assertFalse(everything.contains("hunter2secret"))
        assertFalse(everything.contains("482910"))
        assertFalse(everything.contains("4111"))
        assertFalse(MemoryRedactor.containsSecret(everything))
    }

    @Test
    fun `empty trace teaches nothing`() {
        assertNull(
            LessonDistiller.distil(
                TaskTrace("Nothing", success = false, summary = "", steps = emptyList()),
                4_000,
            ),
        )
    }

    @Test
    fun `feed shows only learned lessons newest first`() {
        val older = LessonDistiller.distil(successTrace(), 1_000)!!
            .memoryEntry.copy(id = 1, updatedAtMillis = 1_000)
        val newer = LessonDistiller.distil(successTrace(), 5_000)!!
            .memoryEntry.copy(id = 2, updatedAtMillis = 5_000)
        val owner = older.copy(
            id = 3, provenance = "owner", updatedAtMillis = 9_000,
        )
        val feed = LearnedFeed.feed(listOf(older, owner, newer))
        assertEquals(listOf(2L, 1L), feed.map { it.id })
    }
}
