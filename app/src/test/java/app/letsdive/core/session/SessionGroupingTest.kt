package app.letsdive.core.session

import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 13: one box per talking session, headline names the work. */
class SessionGroupingTest {

    private fun task(
        id: Long,
        title: String,
        createdAt: Long,
        status: TaskStatus = TaskStatus.COMPLETED,
        sessionId: String? = null,
    ) = TaskItem(
        id = id, title = title, objective = title, status = status,
        attachments = emptyList(), createdAtMillis = createdAt,
        updatedAtMillis = createdAt, sessionId = sessionId,
    )

    @Test fun sessionIdGroupsCommandsIntoOneBox() {
        val tasks = listOf(
            task(1, "Open YouTube", 1_000, sessionId = "session-1"),
            task(2, "Search Techno Gamer", 2_000, sessionId = "session-1"),
            task(3, "Play first result", 3_000, sessionId = "session-1"),
            task(4, "Open WhatsApp", 9_000, sessionId = "session-2"),
        )
        val boxes = SessionGrouping.group(tasks) { it.sessionId }
        assertEquals(2, boxes.size)
        // Newest session first.
        assertEquals("Open WhatsApp", boxes[0].headline)
        assertEquals("Open YouTube", boxes[1].headline)
        assertEquals(3, boxes[1].commandCount)
        assertEquals(
            listOf(1L, 2L, 3L),
            boxes[1].tasks.map { it.id },
        )
    }

    @Test fun legacyTasksGroupByTimeProximity() {
        val minute = 60_000L
        val tasks = listOf(
            task(1, "Open YouTube", 0),
            task(2, "Search lofi", 2 * minute),
            task(3, "Play it", 5 * minute),
            // Two hours later: a new sitting, a new box.
            task(4, "Open WhatsApp", 125 * minute),
            task(5, "Message mom", 127 * minute),
        )
        val boxes = SessionGrouping.group(tasks) { it.sessionId }
        assertEquals(2, boxes.size)
        assertEquals(3, boxes[1].commandCount)
        assertEquals(2, boxes[0].commandCount)
        assertEquals("Open WhatsApp", boxes[0].headline)
    }

    @Test fun headlineCapsAndCapitalises() {
        val long = task(
            1,
            "open youtube and search for the longest techno gamer " +
                "gameplay video ever made please",
            0,
        )
        val headline = SessionGrouping.headlineFor(listOf(long))
        assertTrue(headline.length <= 65)
        assertTrue(headline.first().isUpperCase())
        assertTrue(headline.endsWith("…"))
    }

    @Test fun summaryLinePlainWords() {
        val running = SessionGrouping.group(
            listOf(
                task(
                    1, "Search lofi", 0,
                    status = TaskStatus.RUNNING, sessionId = "s",
                ),
            ),
        ) { it.sessionId }.single()
        assertEquals("Working on it…", running.summaryLine)
        val done = SessionGrouping.group(
            listOf(task(1, "Search lofi", 0, sessionId = "s")),
        ) { it.sessionId }.single()
        assertEquals("Done", done.summaryLine)
    }

    @Test fun emptyStaysEmpty() {
        assertTrue(SessionGrouping.group(emptyList()).isEmpty())
    }
}
