package dev.neolevel.attention.ui.results

import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.DailyPlan
import dev.neolevel.attention.domain.plan.PlanDayState
import dev.neolevel.attention.domain.plan.PlanId
import dev.neolevel.attention.domain.plan.PlanItem
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResultsViewModelTest {
    private val date = LocalDate.parse("2026-12-07")
    private val zoneId = ZoneId.of("Europe/Moscow")
    private val dayFlow = MutableStateFlow(PlanDayState(plan = null, items = emptyList(), draft = null))

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `items are grouped in factual scenario order and unmarked stay visible`() = runTest {
        val completed = item(1, PlanItemOutcome.COMPLETED)
        val skipped = item(2, PlanItemOutcome.SKIPPED)
        val deferred = item(3, PlanItemOutcome.DEFERRED, deferredToDate = date.plusDays(1))
        val unmarked = item(4, PlanItemOutcome.UNMARKED)
        val plan = plan()
        dayFlow.value = PlanDayState(
            plan = plan,
            items = listOf(unmarked, deferred, completed, skipped),
            draft = null,
        )

        val viewModel = viewModel()
        advanceUntilIdle()

        assertEquals(plan, viewModel.state.value.plan)
        assertEquals(
            listOf(
                PlanItemOutcome.COMPLETED,
                PlanItemOutcome.SKIPPED,
                PlanItemOutcome.DEFERRED,
                PlanItemOutcome.UNMARKED,
            ),
            viewModel.state.value.sections.map { it.outcome },
        )
        assertEquals(listOf(completed), viewModel.state.value.sections[0].items)
        assertEquals(listOf(skipped), viewModel.state.value.sections[1].items)
        assertEquals(listOf(deferred), viewModel.state.value.sections[2].items)
        assertEquals(listOf(unmarked), viewModel.state.value.sections[3].items)
    }

    @Test
    fun `task titles are loaded for visible result items`() = runTest {
        val first = item(1, PlanItemOutcome.COMPLETED)
        val second = item(2, PlanItemOutcome.UNMARKED)
        dayFlow.value = PlanDayState(plan = plan(), items = listOf(first, second), draft = null)
        val tasks = mapOf(
            first.taskId to task(first.taskId, "Первая"),
            second.taskId to task(second.taskId, "Вторая"),
        )
        val viewModel = viewModel(loadTask = { tasks[it] })
        advanceUntilIdle()

        assertEquals("Первая", viewModel.state.value.tasksById[first.taskId]?.title)
        assertEquals("Вторая", viewModel.state.value.tasksById[second.taskId]?.title)
    }

    @Test
    fun `refresh reloads current task titles for existing result items`() = runTest {
        val resultItem = item(1, PlanItemOutcome.SKIPPED)
        dayFlow.value = PlanDayState(plan = plan(), items = listOf(resultItem), draft = null)
        var currentTask = task(resultItem.taskId, "Старое название")
        val viewModel = viewModel(loadTask = { id -> currentTask.takeIf { it.id == id } })
        advanceUntilIdle()
        assertEquals("Старое название", viewModel.state.value.tasksById[resultItem.taskId]?.title)

        currentTask = currentTask.copy(title = "Новое название")
        viewModel.refreshTasks()
        advanceUntilIdle()

        assertEquals("Новое название", viewModel.state.value.tasksById[resultItem.taskId]?.title)
    }

    @Test
    fun `missing task does not remove plan item from result`() = runTest {
        val missing = item(1, PlanItemOutcome.UNMARKED)
        dayFlow.value = PlanDayState(plan = plan(), items = listOf(missing), draft = null)

        val viewModel = viewModel(loadTask = { null })
        advanceUntilIdle()

        assertTrue(viewModel.state.value.sections.single().items.contains(missing))
        assertNull(viewModel.state.value.tasksById[missing.taskId])
    }

    @Test
    fun `selecting another date observes that plan date`() = runTest {
        val requestedDates = mutableListOf<LocalDate>()
        val viewModel = ResultsViewModel(
            date = date,
            observePlanDay = { requested ->
                requestedDates += requested
                dayFlow
            },
            loadTask = { null },
            setOutcome = { _, _, _, _ -> },
        )
        advanceUntilIdle()
        val previousDate = date.minusDays(1)

        viewModel.selectDate(previousDate)
        advanceUntilIdle()

        assertEquals(listOf(date, previousDate), requestedDates)
        assertEquals(previousDate, viewModel.state.value.date)
    }

    @Test
    fun `applying completed outcome delegates to selected plan`() = runTest {
        val resultItem = item(1, PlanItemOutcome.UNMARKED)
        val selectedPlan = plan()
        dayFlow.value = PlanDayState(plan = selectedPlan, items = listOf(resultItem), draft = null)
        val calls = mutableListOf<List<Any?>>()
        val viewModel = viewModel(setOutcome = { planId, taskId, outcome, deferDate ->
            calls += listOf(planId, taskId, outcome, deferDate)
        })
        advanceUntilIdle()

        viewModel.applyOutcome(resultItem.taskId, PlanItemOutcome.COMPLETED)
        advanceUntilIdle()

        assertEquals(
            listOf(listOf(selectedPlan.id, resultItem.taskId, PlanItemOutcome.COMPLETED, null)),
            calls,
        )
        assertEquals(ResultsMessage.OUTCOME_APPLIED, viewModel.state.value.message)
    }

    @Test
    fun `applying deferred outcome passes chosen future date`() = runTest {
        val resultItem = item(1, PlanItemOutcome.UNMARKED)
        dayFlow.value = PlanDayState(plan = plan(), items = listOf(resultItem), draft = null)
        val targetDate = date.plusDays(2)
        var capturedDate: LocalDate? = null
        val viewModel = viewModel(setOutcome = { _, _, _, deferDate -> capturedDate = deferDate })
        advanceUntilIdle()

        viewModel.applyOutcome(resultItem.taskId, PlanItemOutcome.DEFERRED, targetDate)
        advanceUntilIdle()

        assertEquals(targetDate, capturedDate)
    }

    @Test
    fun `failed outcome write exposes failure message and does not clear item`() = runTest {
        val resultItem = item(1, PlanItemOutcome.UNMARKED)
        dayFlow.value = PlanDayState(plan = plan(), items = listOf(resultItem), draft = null)
        val viewModel = viewModel(setOutcome = { _, _, _, _ ->
            throw dev.neolevel.attention.domain.plan.PlanException(
                dev.neolevel.attention.domain.plan.PlanException.Code.INVALID_TRANSITION,
            )
        })
        advanceUntilIdle()

        viewModel.applyOutcome(resultItem.taskId, PlanItemOutcome.COMPLETED)
        advanceUntilIdle()

        assertEquals(ResultsMessage.OUTCOME_FAILED, viewModel.state.value.message)
        assertTrue(viewModel.state.value.sections.flatMap { it.items }.contains(resultItem))
    }

    @Test
    fun `no existing plan exposes empty result state`() = runTest {
        val viewModel = viewModel()
        advanceUntilIdle()

        assertNull(viewModel.state.value.plan)
        assertEquals(emptyList<ResultsSectionUi>(), viewModel.state.value.sections)
    }

    private fun viewModel(
        loadTask: suspend (UUID) -> Task? = { null },
        setOutcome: suspend (PlanId, UUID, PlanItemOutcome, LocalDate?) -> Unit = { _, _, _, _ -> },
    ) = ResultsViewModel(
        date = date,
        observePlanDay = { dayFlow },
        loadTask = loadTask,
        setOutcome = setOutcome,
    )

    private fun plan() = DailyPlan(
        id = PlanId(UUID.fromString("10000000-0000-0000-0000-000000000001")),
        date = date,
        zoneId = zoneId,
        windowStart = Instant.parse("2026-12-07T05:00:00Z"),
        windowEnd = Instant.parse("2026-12-07T19:00:00Z"),
        version = 1,
        createdAt = Instant.parse("2026-12-07T05:00:00Z"),
    )

    private fun item(
        ordinal: Int,
        outcome: PlanItemOutcome,
        deferredToDate: LocalDate? = null,
    ) = PlanItem(
        planId = plan().id,
        taskId = UUID.fromString("00000000-0000-0000-0000-%012d".format(ordinal)),
        start = Instant.parse("2026-12-07T05:00:00Z").plusSeconds(ordinal * 3600L),
        end = Instant.parse("2026-12-07T05:00:00Z").plusSeconds(ordinal * 3600L + 1800),
        manualPosition = null,
        pinned = false,
        outcome = outcome,
        deferredToDate = deferredToDate,
    )

    private fun task(id: UUID, title: String) = Task(
        id = id,
        title = title,
        description = "",
        durationMinutes = 30,
        dueAt = null,
        scheduledDate = null,
        priority = Priority.MEDIUM,
        createdAt = Instant.parse("2026-12-07T05:00:00Z"),
        updatedAt = Instant.parse("2026-12-07T05:00:00Z"),
        completedAt = null,
    )
}
