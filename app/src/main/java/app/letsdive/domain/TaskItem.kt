package app.letsdive.domain

/**
 * A user task as stored locally. Phase 1 tasks are real, owner-created
 * records (title/objective, attachments inventory, status) persisted in
 * Room; they are not executed yet — execution arrives with the automation
 * engine (Phase 3) and Project Worker (Phase 7). The status vocabulary
 * mirrors the project-worker pipeline so no migration of meaning is needed.
 */
enum class TaskStatus {
    DRAFT, RECEIVED, PAUSED, BLOCKED, COMPLETED, CANCELLED, FAILED;

    val label: String get() = when (this) {
        DRAFT -> "Draft"
        RECEIVED -> "Received — not started"
        PAUSED -> "Paused"
        BLOCKED -> "Blocked"
        COMPLETED -> "Completed"
        CANCELLED -> "Cancelled"
        FAILED -> "Failed"
    }
}

data class AttachmentRef(
    val uri: String,
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long?,
)

data class TaskItem(
    val id: Long,
    val title: String,
    val objective: String,
    val status: TaskStatus,
    val attachments: List<AttachmentRef>,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)
