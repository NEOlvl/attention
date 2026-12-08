package dev.neolevel.attention.ui

import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.AcceptResult
import dev.neolevel.attention.domain.plan.PlanDayState
import dev.neolevel.attention.domain.plan.PlanException
import dev.neolevel.attention.domain.plan.PlanRevision
import dev.neolevel.attention.domain.plan.RevisionId
import dev.neolevel.attention.domain.plan.RevisionTrigger
import dev.neolevel.attention.ui.today.TodayUiState.Message
import dev.neolevel.attention.ui.today.TodayViewModel
import java.time.Instant
import java.time.LocalDate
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    private val date = LocalDate.parse("2026-12-07")
    private val dayFlow = MutableStateFlow(PlanDayState(plan = null, items = emptyList(), draft = null))
    private val selected = mutableSetOf<UUID>()
    private val task = Task(
        id = UUID.fromString("00000000-0000-0000-0000-000000000001"),
        title = "Задача",
        description = "",
        durationMinutes = 30,
        dueAt = null,
        scheduledDate = null,
        priority = Priority.MEDIUM,
        createdAt = Instant.parse("2026-12-07T05:00:00Z"),
        updatedAt = Instant.parse("2026-12-07T05:00:00Z"),
        completedAt = null,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `create without selection shows message`() = runTest {
        val viewModel = viewModel()
        viewModel.createDraft()
        advanceUntilIdle()

        assertEquals(Message.SELECT_TASKS, viewModel.state.value.message)
    }

    @Test
    fun `toggle and create uses selected tasks`() = runTest {
        var received: Set<UUID>? = null
        val viewModel = viewModel(onCreate = { _, ids, _ ->
            received = ids
            error("stop after capture")
        })
        viewModel.toggleSelection(task.id)
        viewModel.createDraft()
        advanceUntilIdle()

        assertEquals(setOf(task.id), received)
        assertEquals(Message.INVALID, viewModel.state.value.message)
    }

    @Test
    fun `late wakeup action delegates trigger`() = runTest {
        var received: RevisionTrigger? = null
        val viewModel = viewModel(onCreateAdaptation = { _, trigger, _ ->
            received = trigger
            revision()
        })

        viewModel.createAdaptationDraft(RevisionTrigger.LATE_WAKEUP)
        advanceUntilIdle()

        assertEquals(RevisionTrigger.LATE_WAKEUP, received)
        assertNull(viewModel.state.value.message)
    }

    @Test
    fun `adaptation failure shows dedicated message`() = runTest {
        val viewModel = viewModel(onCreateAdaptation = { _, _, _ ->
            throw PlanException(PlanException.Code.WINDOW_EXPIRED)
        })

        viewModel.createAdaptationDraft(RevisionTrigger.MANUAL_RESCHEDULE)
        advanceUntilIdle()

        assertEquals(Message.WINDOW_EXPIRED, viewModel.state.value.message)
    }

    @Test
    fun `manual reschedule confirmation delegates selected additional tasks`() = runTest {
        var receivedAdditional: Set<UUID>? = null
        val viewModel = viewModel(onCreateAdaptation = { _, _, additional ->
            receivedAdditional = additional
            revision()
        })

        viewModel.beginManualRescheduleSelection()
        viewModel.toggleAdditionalTaskSelection(task.id)
        viewModel.confirmManualReschedule()
        advanceUntilIdle()

        assertEquals(setOf(task.id), receivedAdditional)
        assertEquals(false, viewModel.state.value.selectingAdditionalTasks)
        assertEquals(emptySet<UUID>(), viewModel.state.value.selectedAdditionalTaskIds)
    }

    @Test
    fun `manual reschedule can continue without additional selection`() = runTest {
        var receivedAdditional: Set<UUID>? = null
        val viewModel = viewModel(onCreateAdaptation = { _, _, additional ->
            receivedAdditional = additional
            revision()
        })

        viewModel.beginManualRescheduleSelection()
        viewModel.confirmManualReschedule()
        advanceUntilIdle()

        assertEquals(emptySet<UUID>(), receivedAdditional)
    }

    @Test
    fun `cancelling additional task selection clears transient selection without draft creation`() = runTest {
        var calls = 0
        val viewModel = viewModel(onCreateAdaptation = { _, _, _ ->
            calls += 1
            revision()
        })

        viewModel.beginManualRescheduleSelection()
        viewModel.toggleAdditionalTaskSelection(task.id)
        viewModel.cancelAdditionalTaskSelection()
        advanceUntilIdle()

        assertEquals(0, calls)
        assertEquals(false, viewModel.state.value.selectingAdditionalTasks)
        assertEquals(emptySet<UUID>(), viewModel.state.value.selectedAdditionalTaskIds)
    }

    @Test
    fun `accept success refreshes tasks and shows accepted`() = runTest {
        var loads = 0
        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = revision())
        val viewModel = viewModel(
            onAccept = { AcceptResult.Accepted },
            loadTasks = {
                loads += 1
                listOf(task)
            },
        )
        advanceUntilIdle()
        viewModel.acceptDraft()
        advanceUntilIdle()

        assertEquals(Message.ACCEPTED, viewModel.state.value.message)
        assertTrue(loads >= 2)
    }

    @Test
    fun `accept stale shows stale message`() = runTest {
        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = revision())
        val viewModel = viewModel(onAccept = { AcceptResult.Stale })
        advanceUntilIdle()
        viewModel.acceptDraft()
        advanceUntilIdle()

        assertEquals(Message.STALE, viewModel.state.value.message)
    }

    @Test
    fun `accept write failure shows write failure message`() = runTest {
        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = revision())
        val viewModel = viewModel(onAccept = { throw RuntimeException("write failed") })
        advanceUntilIdle()

        viewModel.acceptDraft()
        advanceUntilIdle()

        assertEquals(Message.WRITE_FAILED, viewModel.state.value.message)
    }

    @Test
    fun `cancel uses pending revision`() = runTest {
        var cancelled: RevisionId? = null
        val revision = revision()
        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = revision)
        val viewModel = viewModel(onCancel = { cancelled = it })
        advanceUntilIdle()

        viewModel.cancelDraft()
        advanceUntilIdle()

        assertEquals(revision.id, cancelled)
        assertEquals(Message.CANCELLED, viewModel.state.value.message)
    }

    @Test
    fun `manual order reorder moves blocks`() = runTest {
        val secondId = UUID.fromString("00000000-0000-0000-0000-000000000002")
        var updatedOrder: Map<UUID, Int>? = null
        dayFlow.value = PlanDayState(
            plan = null,
            items = emptyList(),
            draft = revision(
                blocks = listOf(
                    block(task.id, "2026-12-07T05:00:00Z"),
                    block(secondId, "2026-12-07T06:00:00Z"),
                ),
            ),
        )
        val viewModel = viewModel(onUpdateOrder = { _, edits ->
            updatedOrder = edits.manualOrder
            error("stop after capture")
        })
        advanceUntilIdle()
        viewModel.moveUp(secondId)
        advanceUntilIdle()

        assertEquals(mapOf(task.id to 2, secondId to 1), updatedOrder)
        assertEquals(Message.STALE, viewModel.state.value.message)
    }

    @Test
    fun `day state is reflected in ui state`() = runTest {
        val viewModel = viewModel()
        assertNull(viewModel.state.value.day)

        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = revision())
        advanceUntilIdle()
        assertEquals(dayFlow.value, viewModel.state.value.day)
    }

    @Test
    fun `setOutcome applies outcome for active plan item`() = runTest {
        var received: Triple<UUID, dev.neolevel.attention.domain.plan.PlanItemOutcome, LocalDate?>? = null
        val plan = dev.neolevel.attention.domain.plan.DailyPlan(
            id = dev.neolevel.attention.domain.plan.PlanId(UUID.randomUUID()),
            date = date,
            zoneId = java.time.ZoneId.of("Europe/Moscow"),
            windowStart = Instant.parse("2026-12-07T05:00:00Z"),
            windowEnd = Instant.parse("2026-12-07T19:00:00Z"),
            version = 1,
            createdAt = Instant.parse("2026-12-07T05:00:00Z"),
        )
        val item = dev.neolevel.attention.domain.plan.PlanItem(
            planId = plan.id,
            taskId = task.id,
            start = plan.windowStart,
            end = plan.windowStart.plusSeconds(3600),
            manualPosition = null,
            pinned = false,
            outcome = dev.neolevel.attention.domain.plan.PlanItemOutcome.UNMARKED,
            deferredToDate = null,
        )
        dayFlow.value = PlanDayState(plan = plan, items = listOf(item), draft = null)
        val viewModel = viewModel(onSetOutcome = { _, taskId, outcome, date ->
            received = Triple(taskId, outcome, date)
        })
        advanceUntilIdle()

        viewModel.setOutcome(task.id, dev.neolevel.attention.domain.plan.PlanItemOutcome.COMPLETED)
        advanceUntilIdle()

        assertEquals(Triple(task.id, dev.neolevel.attention.domain.plan.PlanItemOutcome.COMPLETED, null), received)
        assertEquals(Message.OUTCOME_APPLIED, viewModel.state.value.message)
    }

    @Test
    fun `setOutcome failure shows failure message`() = runTest {
        val plan = dev.neolevel.attention.domain.plan.DailyPlan(
            id = dev.neolevel.attention.domain.plan.PlanId(UUID.randomUUID()),
            date = date,
            zoneId = java.time.ZoneId.of("Europe/Moscow"),
            windowStart = Instant.parse("2026-12-07T05:00:00Z"),
            windowEnd = Instant.parse("2026-12-07T19:00:00Z"),
            version = 1,
            createdAt = Instant.parse("2026-12-07T05:00:00Z"),
        )
        dayFlow.value = PlanDayState(plan = plan, items = emptyList(), draft = null)
        val viewModel = viewModel(onSetOutcome = { _, _, _, _ ->
            throw PlanException(PlanException.Code.INVALID_TRANSITION)
        })
        advanceUntilIdle()

        viewModel.setOutcome(task.id, dev.neolevel.attention.domain.plan.PlanItemOutcome.COMPLETED)
        advanceUntilIdle()

        assertEquals(Message.OUTCOME_FAILED, viewModel.state.value.message)
    }

    @Test
    fun `setDraftDeferDate delegates future date edit`() = runTest {
        var updatedDeferDates: Map<UUID, LocalDate>? = null
        val proposed = dev.neolevel.attention.domain.planning.PlanningTaskPlacement(
            taskId = task.id,
            reason = dev.neolevel.attention.domain.planning.PlanningReason.NO_CAPACITY,
        )
        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = revision(proposedToMove = listOf(proposed)))
        val viewModel = viewModel(onUpdateOrder = { _, edits ->
            updatedDeferDates = edits.deferDates
            error("stop after capture")
        })
        advanceUntilIdle()

        val target = date.plusDays(2)
        viewModel.setDraftDeferDate(task.id, target)
        advanceUntilIdle()

        assertEquals(mapOf(task.id to target), updatedDeferDates)
    }

    @Test
    fun `setDraftDeferDate can clear date back to inbox`() = runTest {
        var updatedDeferDates: Map<UUID, LocalDate>? = null
        val proposed = dev.neolevel.attention.domain.planning.PlanningTaskPlacement(
            taskId = task.id,
            reason = dev.neolevel.attention.domain.planning.PlanningReason.NO_CAPACITY,
        )
        val draft = revision(proposedToMove = listOf(proposed)).let {
            it.copy(edits = it.edits.copy(deferDates = mapOf(task.id to date.plusDays(1))))
        }
        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = draft)
        val viewModel = viewModel(onUpdateOrder = { _, edits ->
            updatedDeferDates = edits.deferDates
            error("stop after capture")
        })
        advanceUntilIdle()

        viewModel.setDraftDeferDate(task.id, null)
        advanceUntilIdle()

        assertEquals(emptyMap<UUID, LocalDate>(), updatedDeferDates)
    }

    @Test
    fun `removed draft task title is loaded for restore row`() = runTest {
        val revision = revision()
            .let { it.copy(edits = it.edits.copy(removedTaskIds = setOf(task.id))) }
        dayFlow.value = PlanDayState(plan = null, items = emptyList(), draft = revision)
        val viewModel = viewModel(onLoadTask = { id -> if (id == task.id) task else null })
        advanceUntilIdle()

        assertEquals("Задача", viewModel.state.value.tasksById[task.id]?.title)
    }

    private fun viewModel(
        onCreate: suspend (LocalDate, Set<UUID>, Map<UUID, Int>) -> PlanRevision = { _, _, _ ->
            throw PlanException(PlanException.Code.NO_ACTIVE_DRAFT)
        },
        onCreateAdaptation: suspend (LocalDate, dev.neolevel.attention.domain.plan.RevisionTrigger, Set<UUID>) -> PlanRevision = { _, _, _ ->
            throw PlanException(PlanException.Code.NO_ACTIVE_DRAFT)
        },
        onAccept: suspend (RevisionId) -> AcceptResult = { AcceptResult.Stale },
        onCancel: suspend (RevisionId) -> Unit = {},
        onUpdateOrder: suspend (LocalDate, dev.neolevel.attention.domain.plan.DraftEdits) -> PlanRevision = { _, _ ->
            throw PlanException(PlanException.Code.NO_ACTIVE_DRAFT)
        },
        loadTasks: suspend () -> List<Task> = { emptyList() },
        onSetOutcome: suspend (dev.neolevel.attention.domain.plan.PlanId, UUID, dev.neolevel.attention.domain.plan.PlanItemOutcome, LocalDate?) -> Unit = { _, _, _, _ -> },
        onLoadTask: suspend (UUID) -> Task? = { null },
    ) = TodayViewModel(
        date = date,
        observePlanDay = { dayFlow },
        createPlanDraft = onCreate,
        createAdaptationDraft = onCreateAdaptation,
        updateDraftEdits = onUpdateOrder,
        cancelPlanDraft = onCancel,
        acceptPlanDraft = onAccept,
        loadAvailableTasks = loadTasks,
        setPlanItemOutcome = onSetOutcome,
        loadTask = onLoadTask,
    )

    private fun revision(
        blocks: List<dev.neolevel.attention.domain.planning.PlanningBlock> = listOf(
            block(task.id, "2026-12-07T05:00:00Z"),
        ),
        proposedToMove: List<dev.neolevel.attention.domain.planning.PlanningTaskPlacement> = emptyList(),
    ) = PlanRevision(
        id = RevisionId(UUID.fromString("10000000-0000-0000-0000-000000000001")),
        planId = null,
        date = date,
        zoneId = java.time.ZoneId.of("Europe/Moscow"),
        windowStart = Instant.parse("2026-12-07T05:00:00Z"),
        windowEnd = Instant.parse("2026-12-07T19:00:00Z"),
        trigger = dev.neolevel.attention.domain.plan.RevisionTrigger.INITIAL,
        basePlanVersion = 0,
        inputVersion = 0,
        settingsVersion = 0,
        result = dev.neolevel.attention.domain.planning.PlanningResult(
            date = date,
            windowStart = Instant.parse("2026-12-07T05:00:00Z"),
            windowEnd = Instant.parse("2026-12-07T19:00:00Z"),
            reserveMinutes = 0,
            blocks = blocks,
            withoutTime = emptyList(),
            proposedToMove = proposedToMove,
            conflicts = emptyList(),
        ),
        state = dev.neolevel.attention.domain.plan.RevisionState.PENDING,
        createdAt = Instant.parse("2026-12-07T05:00:00Z"),
    )

    private fun block(taskId: UUID, start: String) =
        dev.neolevel.attention.domain.planning.PlanningBlock(
            taskId = taskId,
            start = Instant.parse(start),
            end = Instant.parse(start).plusSeconds(3600),
            pinned = false,
            warnings = emptyList(),
        )
}