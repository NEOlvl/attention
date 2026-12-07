package dev.neolevel.attention.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey val id: String,
    val title: String,
    val description: String,
    val durationMinutes: Int?,
    val dueAtEpochMillis: Long?,
    val scheduledDate: String?,
    val priority: String,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val completedAtEpochMillis: Long?,
)

fun Task.toEntity(): TaskEntity = TaskEntity(
    id = id.toString(),
    title = title,
    description = description,
    durationMinutes = durationMinutes,
    dueAtEpochMillis = dueAt?.toEpochMilli(),
    scheduledDate = scheduledDate?.toString(),
    priority = priority.name,
    createdAtEpochMillis = createdAt.toEpochMilli(),
    updatedAtEpochMillis = updatedAt.toEpochMilli(),
    completedAtEpochMillis = completedAt?.toEpochMilli(),
)

fun TaskEntity.toDomain(): Task = Task(
    id = UUID.fromString(id),
    title = title,
    description = description,
    durationMinutes = durationMinutes,
    dueAt = dueAtEpochMillis?.let(Instant::ofEpochMilli),
    scheduledDate = scheduledDate?.let(LocalDate::parse),
    priority = Priority.valueOf(priority),
    createdAt = Instant.ofEpochMilli(createdAtEpochMillis),
    updatedAt = Instant.ofEpochMilli(updatedAtEpochMillis),
    completedAt = completedAtEpochMillis?.let(Instant::ofEpochMilli),
)