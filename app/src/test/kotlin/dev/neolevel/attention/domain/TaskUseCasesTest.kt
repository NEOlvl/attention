package dev.neolevel.attention.domain

import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.model.TaskInput
import dev.neolevel.attention.domain.model.TaskValidationError
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TaskUseCasesTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val fixedNow = Instant.parse("2026-12-07T08:00:00Z")
    private val repository = FakeTaskRepository()
    private val clock = FakeClock(fixedNow)
    private val ids = FakeIdGenerator()
    private val createTask = CreateTask(repository, clock, ids)
    private val updateTask = UpdateTask(repository, clock)
    private val deleteTask = DeleteTask(repository)

    @Test
    fun `create trims title and defaults priority`() = runTest {
        val task = createTask(TaskInput(title = "  Позвонить  "))

        assertEquals("Позвонить", task.title)
        assertEquals(Priority.MEDIUM, task.priority)
        assertEquals(fixedNow, task.createdAt)
        assertEquals(fixedNow, task.updatedAt)
        assertNull(task.completedAt)
        assertEquals(task, repository.getById(task.id))
    }

    @Test
    fun `blank title and non-positive duration are rejected`() = runTest {
        assertErrors(TaskInput(title = "   "), TaskValidationError.TITLE_BLANK)
        assertErrors(TaskInput(title = "ok", durationMinutes = 0), TaskValidationError.DURATION_NOT_POSITIVE)
        assertErrors(TaskInput(title = "ok", durationMinutes = -5), TaskValidationError.DURATION_NOT_POSITIVE)
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun `update keeps id and createdAt and refreshes updatedAt`() = runTest {
        val created = createTask(TaskInput(title = "Old", priority = Priority.LOW))
        clock.now = fixedNow.plusSeconds(60)
        val updated = updateTask(
            created.id,
            TaskInput(title = " New ", description = " note ", durationMinutes = 25, priority = Priority.HIGH),
        )

        assertEquals(created.id, updated.id)
        assertEquals(created.createdAt, updated.createdAt)
        assertEquals(fixedNow.plusSeconds(60), updated.updatedAt)
        assertEquals("New", updated.title)
        assertEquals("note", updated.description)
        assertEquals(25, updated.durationMinutes)
        assertEquals(Priority.HIGH, updated.priority)
    }

    @Test
    fun `due instant and scheduled date are independent`() = runTest {
        val due = Instant.parse("2026-12-08T12:00:00Z")
        val scheduled = LocalDate.parse("2026-12-09")
        val task = createTask(TaskInput(title = "Task", dueAt = due, scheduledDate = scheduled))

        assertEquals(due, task.dueAt)
        assertEquals(scheduled, task.scheduledDate)
        assertEquals(due, repository.getById(task.id)?.dueAt)
    }

    @Test
    fun `delete removes task`() = runTest {
        val task = createTask(TaskInput(title = "Delete me"))
        deleteTask(task.id)
        assertNull(repository.getById(task.id))
    }

    @Test
    fun `inbox contains only uncompleted tasks`() = runTest {
        val active = createTask(TaskInput(title = "Active"))
        val completed = createTask(TaskInput(title = "Done")).copy(
            completedAt = fixedNow,
            updatedAt = fixedNow,
        )
        repository.save(completed)

        val inbox = ObserveInbox(repository)().first()
        assertEquals(listOf(active.id), inbox.map { it.id })
    }

    @Test
    fun `today uses explicit zone and separates due from scheduled date`() = runTest {
        val dueToday = createTask(
            TaskInput(
                title = "Due today",
                dueAt = LocalDate.parse("2026-12-07").atStartOfDay(zone).plusHours(23).toInstant(),
            ),
        )
        val scheduledToday = createTask(
            TaskInput(title = "Scheduled today", scheduledDate = LocalDate.parse("2026-12-07")),
        )
        createTask(
            TaskInput(title = "Due tomorrow", dueAt = LocalDate.parse("2026-12-08").atStartOfDay(zone).toInstant()),
        )

        val today = ObserveToday(repository, clock, zone)(LocalDate.parse("2026-12-07")).first()
        assertEquals(setOf(dueToday.id, scheduledToday.id), today.map { it.id }.toSet())
    }

    private suspend fun assertErrors(input: TaskInput, vararg expected: TaskValidationError) {
        try {
            createTask(input)
            fail("Expected validation error")
        } catch (e: TaskException) {
            assertEquals(expected.toSet(), e.errors.toSet())
        }
    }
}

private class FakeClock(var now: Instant) : Clock {
    override fun now(): Instant = now
}

private class FakeIdGenerator : IdGenerator {
    private var counter = 0
    override fun newId(): UUID = UUID.fromString("00000000-0000-0000-0000-${(++counter).toString().padStart(12, '0')}")
}

private class FakeTaskRepository : TaskRepository {
    val saved = mutableMapOf<UUID, Task>()
    private val flow = MutableStateFlow<List<Task>>(emptyList())

    override fun observeInbox(): Flow<List<Task>> = flow.map { tasks ->
        tasks.filter { !it.isCompleted }.sortedByDescending { it.createdAt }
    }

    override suspend fun getById(id: UUID): Task? = saved[id]

    override suspend fun getUncompleted(): List<Task> = saved.values.filter { !it.isCompleted }

    override suspend fun save(task: Task) {
        saved[task.id] = task
        flow.value = saved.values.toList()
    }

    override suspend fun delete(id: UUID) {
        saved.remove(id)
        flow.value = saved.values.toList()
    }
}