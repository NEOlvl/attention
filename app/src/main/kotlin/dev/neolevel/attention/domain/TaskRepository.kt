package dev.neolevel.attention.domain

import dev.neolevel.attention.domain.model.Task
import java.util.UUID
import kotlinx.coroutines.flow.Flow

interface TaskRepository {
    fun observeInbox(): Flow<List<Task>>
    suspend fun getById(id: UUID): Task?
    suspend fun getUncompleted(): List<Task>
    suspend fun save(task: Task)
    suspend fun delete(id: UUID)
}

interface Clock {
    fun now(): java.time.Instant
}

interface IdGenerator {
    fun newId(): UUID
}

class SystemClock : Clock {
    override fun now(): java.time.Instant = java.time.Instant.now()
}

class UuidGenerator : IdGenerator {
    override fun newId(): UUID = UUID.randomUUID()
}