package dev.neolevel.attention.data

import dev.neolevel.attention.domain.Clock
import dev.neolevel.attention.domain.TaskRepository
import dev.neolevel.attention.domain.model.Task
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomTaskRepository(
    private val dao: TaskDao,
    private val clock: Clock,
) : TaskRepository {
    override fun observeInbox(): Flow<List<Task>> = dao.observeInbox(clock.now().toEpochMilli()).map { entities ->
        entities.map(TaskEntity::toDomain)
    }

    override suspend fun getById(id: UUID): Task? = dao.findAnyById(id.toString())?.toDomain()

    override suspend fun getUncompleted(): List<Task> =
        dao.getUncompleted(clock.now().toEpochMilli()).map(TaskEntity::toDomain)

    override suspend fun save(task: Task) {
        dao.upsertAndBump(task.toEntity())
    }

    override suspend fun delete(id: UUID) {
        dao.deleteAndBump(id.toString())
    }
}
