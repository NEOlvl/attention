package dev.neolevel.attention.domain.model

import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class Priority {
    LOW,
    MEDIUM,
    HIGH,
}

data class Task(
    val id: UUID,
    val title: String,
    val description: String,
    val durationMinutes: Int?,
    val dueAt: Instant?,
    val scheduledDate: LocalDate?,
    val priority: Priority,
    val createdAt: Instant,
    val updatedAt: Instant,
    val completedAt: Instant?,
) {
    init {
        require(title.isNotBlank()) { "title must not be blank" }
        require(durationMinutes == null || durationMinutes > 0) { "duration must be positive" }
    }

    val isCompleted: Boolean
        get() = completedAt != null
}

data class TaskInput(
    val title: String,
    val description: String = "",
    val durationMinutes: Int? = null,
    val dueAt: Instant? = null,
    val scheduledDate: LocalDate? = null,
    val priority: Priority = Priority.MEDIUM,
) {
    fun normalized(): TaskInput = copy(title = title.trim(), description = description.trim())

    fun validate(): List<TaskValidationError> = buildList {
        val normalized = normalized()
        if (normalized.title.isEmpty()) add(TaskValidationError.TITLE_BLANK)
        if (normalized.durationMinutes != null && normalized.durationMinutes <= 0) {
            add(TaskValidationError.DURATION_NOT_POSITIVE)
        }
    }
}

enum class TaskValidationError {
    TITLE_BLANK,
    DURATION_NOT_POSITIVE,
}