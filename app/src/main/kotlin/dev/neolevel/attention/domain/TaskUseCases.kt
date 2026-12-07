package dev.neolevel.attention.domain

import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.model.TaskInput
import dev.neolevel.attention.domain.model.TaskValidationError
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TaskException(val errors: List<TaskValidationError>) : IllegalArgumentException()

class CreateTask(
    private val repository: TaskRepository,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
) {
    suspend operator fun invoke(input: TaskInput): Task {
        val normalized = input.normalized()
        val errors = normalized.validate()
        if (errors.isNotEmpty()) throw TaskException(errors)
        val now = clock.now()
        val task = Task(
            id = idGenerator.newId(),
            title = normalized.title,
            description = normalized.description,
            durationMinutes = normalized.durationMinutes,
            dueAt = normalized.dueAt,
            scheduledDate = normalized.scheduledDate,
            priority = normalized.priority,
            createdAt = now,
            updatedAt = now,
            completedAt = null,
        )
        repository.save(task)
        return task
    }
}

class UpdateTask(
    private val repository: TaskRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(id: UUID, input: TaskInput): Task {
        val current = repository.getById(id) ?: throw TaskNotFoundException()
        val normalized = input.normalized()
        val errors = normalized.validate()
        if (errors.isNotEmpty()) throw TaskException(errors)
        val updated = current.copy(
            title = normalized.title,
            description = normalized.description,
            durationMinutes = normalized.durationMinutes,
            dueAt = normalized.dueAt,
            scheduledDate = normalized.scheduledDate ?: current.scheduledDate,
            priority = normalized.priority,
            updatedAt = clock.now(),
        )
        repository.save(updated)
        return updated
    }
}

class DeleteTask(
    private val repository: TaskRepository,
) {
    suspend operator fun invoke(id: UUID) {
        repository.delete(id)
    }
}

class ObserveInbox(
    private val repository: TaskRepository,
) {
    operator fun invoke(): Flow<List<Task>> = repository.observeInbox()
}

class ObserveToday(
    private val repository: TaskRepository,
    private val clock: Clock,
    private val zoneId: ZoneId,
) {
    operator fun invoke(date: LocalDate = clock.now().atZone(zoneId).toLocalDate()): Flow<List<Task>> =
        repository.observeInbox().map { tasks ->
            tasks.filter { task ->
                task.scheduledDate == date ||
                    task.dueAt?.atZone(zoneId)?.toLocalDate() == date
            }
        }
}

class TaskNotFoundException : IllegalArgumentException("Task not found")