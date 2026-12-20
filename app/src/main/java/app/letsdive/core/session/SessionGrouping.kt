package app.letsdive.core.session

import app.letsdive.domain.TaskItem
import app.letsdive.domain.TaskStatus

/**
 * Phase 13 talking sessions (owner directive): recent work is ONE box
 * per talking session, not line-by-line spam. A session is a
 * continuous listening / app-use window; its headline names the work,
 * and tapping the box expands the commands inside, each with its own
 * status, resume and delete.
 *
 * New commands carry a session id (Room v10). Tasks from before
 * sessions existed are grouped by time proximity so history reads the
 * same way. Pure Kotlin, JVM-tested.
 */
object SessionGrouping {

    /**
     * Gap that starts a new session for legacy tasks. Commands given
     * in one sitting land seconds/minutes apart; a new sitting is
     * usually much later.
     */
    const val SESSION_GAP_MILLIS = 30L * 60L * 1000L

    data class SessionBox(
        /** Session id, or "legacy-<firstTaskId>" for grouped old tasks. */
        val sessionId: String,
        val headline: String,
        /** Commands oldest-first, as they were given. */
        val tasks: List<TaskItem>,
        val startedAtMillis: Long,
        val lastActivityMillis: Long,
    ) {
        val commandCount: Int get() = tasks.size
        val runningCount: Int
            get() = tasks.count { it.status == TaskStatus.RUNNING }
        val needsAttention: Boolean
            get() = tasks.any {
                it.status == TaskStatus.BLOCKED ||
                    it.status == TaskStatus.FAILED ||
                    it.status == TaskStatus.PAUSED
            }

        /** One plain line under the headline. */
        val summaryLine: String
            get() = when {
                runningCount > 0 -> "Working on it…"
                needsAttention -> "Needs your eye"
                tasks.all { it.status == TaskStatus.COMPLETED } &&
                    tasks.isNotEmpty() -> "Done"
                else -> "${tasks.size} command" +
                    if (tasks.size == 1) "" else "s"
            }
    }

    /**
     * Group tasks into session boxes, newest session first.
     * [sessionIdOf] returns the stored session id for a task, or null
     * for pre-session tasks (grouped by time proximity instead).
     */
    fun group(
        tasks: List<TaskItem>,
        sessionIdOf: (TaskItem) -> String? = { null },
    ): List<SessionBox> {
        if (tasks.isEmpty()) return emptyList()
        val bySession = LinkedHashMap<String, MutableList<TaskItem>>()
        val legacy = mutableListOf<TaskItem>()
        for (task in tasks) {
            val sid = sessionIdOf(task)?.takeIf { it.isNotBlank() }
            if (sid != null) {
                bySession.getOrPut(sid) { mutableListOf() } += task
            } else {
                legacy += task
            }
        }
        val boxes = mutableListOf<SessionBox>()
        for ((sid, sessionTasks) in bySession) {
            boxes += box(sid, sessionTasks)
        }
        // Legacy: sort oldest-first, split on long gaps.
        val sortedLegacy = legacy.sortedBy { it.createdAtMillis }
        var current = mutableListOf<TaskItem>()
        var previousAt = Long.MIN_VALUE
        for (task in sortedLegacy) {
            if (current.isNotEmpty() &&
                task.createdAtMillis - previousAt > SESSION_GAP_MILLIS
            ) {
                boxes += box("legacy-${current.first().id}", current)
                current = mutableListOf()
            }
            current += task
            previousAt = task.createdAtMillis
        }
        if (current.isNotEmpty()) {
            boxes += box("legacy-${current.first().id}", current)
        }
        return boxes.sortedByDescending { it.lastActivityMillis }
    }

    private fun box(sessionId: String, tasks: List<TaskItem>): SessionBox {
        val ordered = tasks.sortedBy { it.createdAtMillis }
        return SessionBox(
            sessionId = sessionId,
            headline = headlineFor(ordered),
            tasks = ordered,
            startedAtMillis = ordered.first().createdAtMillis,
            lastActivityMillis = ordered.maxOf { it.updatedAtMillis },
        )
    }

    /**
     * Headline names the work: the first real command, shortened.
     * "Open YouTube and search Techno Gamer" stays recognisable;
     * a session of one command is just that command.
     */
    fun headlineFor(tasks: List<TaskItem>): String {
        val first = tasks.minByOrNull { it.createdAtMillis }
            ?: return "Session"
        val raw = first.title.ifBlank { first.objective }.trim()
        val clean = raw.replace(Regex("\\s+"), " ")
            .removeSuffix(".")
        if (clean.isBlank()) return "Session"
        val capped = if (clean.length <= 64) {
            clean
        } else {
            clean.take(61).substringBeforeLast(' ').ifBlank { clean.take(61) } + "…"
        }
        return capped.replaceFirstChar { it.uppercaseChar() }
    }

    /** New session id for a listening/app window starting now. */
    fun newSessionId(nowMillis: Long): String = "session-$nowMillis"
}
