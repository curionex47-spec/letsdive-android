package app.letsdive.core.workflow

/**
 * v2 saved tasks with fill-in blanks (clean-room mechanism).
 *
 * Owner saves a task text once ("Message {{Contact}}: {{Text}}").
 * Using it fills the blanks in a form, then puts the finished
 * text in the composer for the owner to edit/send — saving,
 * filling and selecting never call a model and never run
 * anything. Blank values are never persisted back into the saved
 * task; cancelling the fill leaves the composer untouched.
 */
data class SavedTask(
    val id: String,
    val title: String,
    val template: String,
    val sortOrder: Int = 0,
) {
    /** Distinct blank names in first-appearance order. */
    val blanks: List<String> get() = SavedTaskBlanks.names(template)

    val isValid: Boolean
        get() = title.isNotBlank() && template.isNotBlank() &&
            blanks.size <= SavedTaskBlanks.MAX_BLANKS
}

object SavedTaskBlanks {
    const val MAX_BLANKS = 12
    private val blankPattern = Regex("\\{\\{\\s*([^{}]+?)\\s*}}")

    fun names(template: String): List<String> =
        blankPattern.findAll(template)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()

    sealed interface FillResult {
        data class Filled(val text: String) : FillResult
        data class Missing(val names: List<String>) : FillResult
        data class Invalid(val reason: String) : FillResult
    }

    /**
     * Fill every blank. A repeated name shares one value. Missing
     * or blank values refuse the whole fill — a half-filled task
     * must never reach the composer as if complete.
     */
    fun fill(template: String, values: Map<String, String>): FillResult {
        val names = names(template)
        if (names.size > MAX_BLANKS) {
            return FillResult.Invalid(
                "Too many blanks (${names.size}); keep it to $MAX_BLANKS or fewer.",
            )
        }
        val missing = names.filter { values[it].isNullOrBlank() }
        if (missing.isNotEmpty()) return FillResult.Missing(missing)
        val text = blankPattern.replace(template) { match ->
            values[match.groupValues[1].trim()]!!.trim()
        }
        return FillResult.Filled(text)
    }
}

/** Ordered saved-task list operations (persistence is caller's). */
object SavedTaskList {
    fun sorted(tasks: List<SavedTask>): List<SavedTask> =
        tasks.sortedWith(compareBy({ it.sortOrder }, { it.title.lowercase() }))

    /** Move one task up/down; returns renumbered list. */
    fun move(tasks: List<SavedTask>, id: String, delta: Int): List<SavedTask> {
        val ordered = sorted(tasks).toMutableList()
        val from = ordered.indexOfFirst { it.id == id }
        if (from < 0) return ordered
        val to = (from + delta).coerceIn(0, ordered.lastIndex)
        if (to == from) return renumber(ordered)
        val item = ordered.removeAt(from)
        ordered.add(to, item)
        return renumber(ordered)
    }

    fun renumber(tasks: List<SavedTask>): List<SavedTask> =
        tasks.mapIndexed { index, task -> task.copy(sortOrder = index) }

    /**
     * Storage encoding. Deliberately has no field for blank
     * values — they cannot be saved back even by accident.
     */
    fun encode(task: SavedTask): String = listOf(
        task.id, task.title, task.template, task.sortOrder.toString(),
    ).joinToString("\u001F") { it.replace("\u001F", " ") }

    fun decode(line: String): SavedTask? {
        val parts = line.split("\u001F")
        if (parts.size != 4) return null
        return SavedTask(
            id = parts[0],
            title = parts[1],
            template = parts[2],
            sortOrder = parts[3].toIntOrNull() ?: 0,
        )
    }
}
