package dev.neolevel.attention.ui

import dev.neolevel.attention.domain.Clock
import dev.neolevel.attention.domain.CreateTask
import dev.neolevel.attention.domain.IdGenerator
import dev.neolevel.attention.domain.TaskRepository
import dev.neolevel.attention.domain.UpdateTask
import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.ui.inbox.TaskEditorViewModel
import dev.neolevel.attention.ui.inbox.parseDue
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorViewModelTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val now = Instant.parse("2026-12-07T08:00:00Z")
    private val repository = FakeTaskRepository()
    private val clock = object : Clock { override fun now(): Instant = now }
    private val ids = object : IdGenerator {
        private var next = 0
        override fun newId(): UUID = UUID.fromString("00000000-0000-0000-0000-${(++next).toString().padStart(12, '0')}")
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `invalid save keeps input and exposes field errors`() = runTest {
        val viewModel = newViewModel()
        viewModel.onTitleChange("   ")
        viewModel.onDurationChange("0")
        viewModel.save()
        advanceUntilIdle()

        val state = viewModel.state.value
        assertFalse(state.saved)
        assertEquals("   ", state.title)
        assertEquals("0", state.duration)
        assertEquals(dev.neolevel.attention.domain.model.TaskValidationError.TITLE_BLANK, state.titleError)
        assertEquals(
            dev.neolevel.attention.domain.model.TaskValidationError.DURATION_NOT_POSITIVE,
            state.durationError,
        )
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun `valid save creates task with local due instant`() = runTest {
        val viewModel = newViewModel()
        viewModel.onTitleChange("  Сдать отчёт ")
        viewModel.onDescriptionChange("  важно ")
        viewModel.onDurationChange("45")
        viewModel.onPriorityChange(Priority.HIGH)
        viewModel.onDueDateChange("08.12.2026")
        viewModel.onDueTimeChange("10:30")
        viewModel.save()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.saved)
        val task = repository.saved.values.single()
        assertEquals("Сдать отчёт", task.title)
        assertEquals("важно", task.description)
        assertEquals(45, task.durationMinutes)
        assertEquals(Priority.HIGH, task.priority)
        assertEquals(Instant.parse("2026-12-08T07:30:00Z"), task.dueAt)
        assertNull(task.scheduledDate)
    }

    @Test
    fun `editing preserves scheduled date and loads due in explicit zone`() = runTest {
        val existing = Task(
            id = UUID.fromString("00000000-0000-0000-0000-000000000001"),
            title = "Старое",
            description = "",
            durationMinutes = 20,
            dueAt = Instant.parse("2026-12-08T07:30:00Z"),
            scheduledDate = LocalDate.parse("2026-12-09"),
            priority = Priority.LOW,
            createdAt = now,
            updatedAt = now,
            completedAt = null,
        )
        repository.save(existing)
        val viewModel = newViewModel(existing.id) {
            repository.getById(existing.id)
        }
        advanceUntilIdle()
        assertEquals("08.12.2026", viewModel.state.value.dueDate)
        assertEquals("10:30", viewModel.state.value.dueTime)

        viewModel.onTitleChange("Новое")
        viewModel.save()
        advanceUntilIdle()

        val updated = repository.saved.getValue(existing.id)
        assertEquals("Новое", updated.title)
        assertEquals(LocalDate.parse("2026-12-09"), updated.scheduledDate)
        assertEquals(existing.dueAt, updated.dueAt)
    }

    @Test
    fun `incomplete due is rejected without clearing fields`() = runTest {
        val viewModel = newViewModel()
        viewModel.onTitleChange("Задача")
        viewModel.onDueDateChange("08.12.2026")
        viewModel.save()
        advanceUntilIdle()

        assertTrue(viewModel.state.value.dueError)
        assertEquals("08.12.2026", viewModel.state.value.dueDate)
        assertEquals("", viewModel.state.value.dueTime)
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun `parseDue handles valid and invalid local values`() {
        assertEquals(
            Instant.parse("2026-12-08T07:30:00Z"),
            parseDue("08.12.2026", "10:30", zone),
        )
        assertNull(parseDue("31.02.2026", "10:30", zone))
        assertNull(parseDue("08.12.2026", "25:00", zone))
    }

    private fun newViewModel(
        id: UUID? = null,
        loadTask: suspend () -> Task? = { null },
    ) = TaskEditorViewModel(
        taskId = id,
        createTask = CreateTask(repository, clock, ids),
        updateTask = UpdateTask(repository, clock),
        zoneId = zone,
        loadTask = loadTask,
    )
}

private class FakeTaskRepository : TaskRepository {
    val saved = mutableMapOf<UUID, Task>()
    private val flow = MutableStateFlow<List<Task>>(emptyList())

    override fun observeInbox(): Flow<List<Task>> = flow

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