package dev.neolevel.attention.domain.plan

import dev.neolevel.attention.domain.Clock
import dev.neolevel.attention.domain.IdGenerator
import dev.neolevel.attention.domain.TaskRepository
import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.planning.DeterministicPlanner
import dev.neolevel.attention.domain.planning.PlanningBlock
import dev.neolevel.attention.domain.planning.PlanningReason
import dev.neolevel.attention.domain.planning.PlanningResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanUseCasesTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val date = LocalDate.parse("2026-12-07")
    private val now = Instant.parse("2026-12-07T05:00:00Z")
    private val tasks = mutableMapOf<UUID, Task>()
    private lateinit var taskRepository: FakeTaskRepository
    private lateinit var planRepository: FakePlanRepository
    private val clock = FakeClock(now)
    private val ids = FakeIdGenerator()
    private val planner = DeterministicPlanner()
    private var currentInputVersion = 0L

    @org.junit.Before
    fun setUp() {
        planRepository = FakePlanRepository(tasks) { currentInputVersion++ }
        taskRepository = FakeTaskRepository(tasks) { currentInputVersion++ }
        planRepository.setInputVersionProvider { currentInputVersion }
    }

    @Test
    fun `draft does not create active plan until accepted`() = runTest {
        val task = addTask("Task")
        val revision = createDraft(selected = setOf(task.id))

        assertEquals(RevisionState.PENDING, revision.state)
        assertNull(planRepository.getPlan(date))
        assertEquals(1, revision.result.blocks.size)
    }

    @Test
    fun `accept writes plan items atomically and is idempotent`() = runTest {
        val first = addTask("First")
        val second = addTask("Second")
        val revision = createDraft(selected = setOf(first.id, second.id))

        val accepted = acceptDraft(revision.id)
        assertEquals(AcceptResult.Accepted, accepted)
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        assertEquals(1L, plan.version)
        assertEquals(2, planRepository.getItems(plan.id).size)
        assertNull(planRepository.getDraft(date))
        assertEquals(RevisionState.ACCEPTED, planRepository.getRevision(revision.id)?.state)

        val again = acceptDraft(revision.id)
        assertEquals(AcceptResult.AlreadyAccepted, again)
        assertEquals(1L, planRepository.getPlan(date)?.version)
    }

    @Test
    fun `accept becomes stale after task changes`() = runTest {
        val task = addTask("Task")
        val revision = createDraft(selected = setOf(task.id))
        taskRepository.save(task.copy(title = "Changed", updatedAt = now.plusSeconds(1)))

        val result = acceptDraft(revision.id)
        assertEquals(AcceptResult.Stale, result)
        assertNull(planRepository.getPlan(date))
        assertEquals(RevisionState.PENDING, planRepository.getRevision(revision.id)?.state)
    }

    @Test
    fun `accept is invalid when block moved into past`() = runTest {
        val task = addTask("Task")
        val revision = createDraft(selected = setOf(task.id))
        clock.now = now.plusSeconds(3600)

        val result = acceptDraft(revision.id)
        assertEquals(AcceptResult.InvalidPlan, result)
        assertNull(planRepository.getPlan(date))
    }

    @Test
    fun `cancel leaves active plan unchanged`() = runTest {
        val first = addTask("First")
        val revision = createDraft(selected = setOf(first.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(revision.id))
        val active = planRepository.getPlan(date)

        cancelDraft(revision.id)
        assertEquals(active, planRepository.getPlan(date))
        assertEquals(1, planRepository.getItems(requireNotNull(active).id).size)

        val second = addTask("Second")
        val otherDate = date.plusDays(1)
        val next = CreatePlanDraft(planRepository, taskRepository, planner, clock, ids, zone)(
            otherDate,
            setOf(second.id),
        )
        cancelDraft(next.id)
        assertNull(planRepository.getDraft(otherDate))
        assertNull(planRepository.getPlan(otherDate))
    }

    @Test
    fun `initial draft uses configured day window`() = runTest {
        val task = addTask("Window", duration = 60)
        val window = dev.neolevel.attention.domain.settings.DayWindow(9 * 60, 13 * 60 + 30)
        val revision = CreatePlanDraft(planRepository, taskRepository, planner, clock, ids, zone, { zone }, { window })(
            date,
            setOf(task.id),
        )

        assertEquals(java.time.LocalTime.of(9, 0), revision.windowStart.atZone(zone).toLocalTime())
        assertEquals(java.time.LocalTime.of(13, 30), revision.windowEnd.atZone(zone).toLocalTime())
    }

    @Test
    fun `initial draft uses configured time zone`() = runTest {
        val task = addTask("Zone", duration = 60)
        val configuredZone = ZoneId.of("America/New_York")
        val revision = CreatePlanDraft(
            planRepository,
            taskRepository,
            planner,
            clock,
            ids,
            zone,
            { configuredZone },
            { dev.neolevel.attention.domain.settings.DayWindow.DEFAULT },
        )(date, setOf(task.id))

        assertEquals(configuredZone, revision.zoneId)
        assertEquals(java.time.LocalTime.of(8, 0), revision.windowStart.atZone(configuredZone).toLocalTime())
    }

    @Test
    fun `effective today keeps confirmed plan before window start when time zone differs`() = runTest {
        val task = addTask("Before start")
        val initial = createDraft(selected = setOf(task.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        clock.now = now.minusSeconds(30 * 60)

        val resolved = ResolveEffectiveToday(planRepository, clock) { ZoneId.of("Pacific/Honolulu") }()

        assertEquals(date, resolved)
    }

    @Test
    fun `effective today is not captured by future confirmed plan`() = runTest {
        val task = addTask("Future")
        val futureDate = date.plusDays(1)
        val future = CreatePlanDraft(planRepository, taskRepository, planner, clock, ids, zone)(
            futureDate,
            setOf(task.id),
        )
        assertEquals(AcceptResult.Accepted, acceptDraft(future.id))

        val resolved = ResolveEffectiveToday(planRepository, clock) { zone }()

        assertEquals(date, resolved)
    }

    @Test
    fun `new window in another time zone cannot overlap unexpired confirmed window`() = runTest {
        val task = addTask("Active")
        val initial = createDraft(selected = setOf(task.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val overlappingZone = ZoneId.of("Pacific/Kiritimati")

        val result = runCatching {
            CreatePlanDraft(
                planRepository,
                taskRepository,
                planner,
                clock,
                ids,
                zone,
                { overlappingZone },
                { dev.neolevel.attention.domain.settings.DayWindow.DEFAULT },
            )(date.plusDays(1), setOf(task.id))
        }.exceptionOrNull()

        assertEquals(PlanException.Code.PLAN_ALREADY_ACTIVE, (result as? PlanException)?.code)
    }

    @Test
    fun `manual order override is used by planner`() = runTest {
        val high = addTask("High", priority = Priority.HIGH)
        val low = addTask("Low", priority = Priority.LOW)
        val revision = createDraft(selected = setOf(high.id, low.id))
        val updated = updateOrder(date, mapOf(low.id to 1, high.id to 2))

        assertNotEquals(revision.result.blocks.map { it.taskId }, updated.result.blocks.map { it.taskId })
        assertEquals(low.id, updated.result.blocks.first().taskId)
        assertTrue(updated.result.blocks.first().start.isBefore(updated.result.blocks[1].start))
    }

    @Test
    fun `draft survives repository recreation`() = runTest {
        val task = addTask("Task")
        val revision = createDraft(selected = setOf(task.id))
        val recreated = FakePlanRepository(tasks) { }
        recreated.restore(planRepository.snapshot())

        assertEquals(revision.id, recreated.getDraft(date)?.id)
        assertEquals(1, recreated.getDraft(date)?.result?.blocks?.size)
    }

    @Test
    fun `new draft replaces previous pending draft`() = runTest {
        val first = addTask("First")
        val second = addTask("Second")
        val old = createDraft(selected = setOf(first.id))
        val new = createDraft(selected = setOf(second.id))

        assertNotEquals(old.id, new.id)
        assertEquals(new.id, planRepository.getDraft(date)?.id)
    }

    @Test
    fun `accepted draft can be observed as plan day state`() = runTest {
        val task = addTask("Task")
        val revision = createDraft(selected = setOf(task.id))
        acceptDraft(revision.id)

        val state = ObservePlanDay(planRepository)(date).first()
        requireNotNull(state.plan)
        assertEquals(1, state.items.size)
        assertNull(state.draft)
    }

    @Test
    fun `pin fixes block at pinned start and unpin restores movable layout`() = runTest {
        val task = addTask("Task")
        createDraft(selected = setOf(task.id))
        val pinStart = Instant.parse("2026-12-07T12:00:00Z")

        val pinned = updateEdits(date, DraftEdits(pins = mapOf(task.id to pinStart)))
        val block = pinned.result.blockFor(task.id)
        requireNotNull(block)
        assertEquals(pinStart, block.start)
        assertTrue(block.pinned)
        assertEquals(mapOf(task.id to pinStart), pinned.edits.pins)

        val unpinned = updateEdits(date, DraftEdits())
        val movable = unpinned.result.blockFor(task.id)
        requireNotNull(movable)
        assertTrue(!movable.pinned)
        assertTrue(movable.start.isBefore(pinStart))
    }

    @Test
    fun `removing task excludes it from draft and restoring re-includes it`() = runTest {
        val first = addTask("First")
        val second = addTask("Second")
        createDraft(selected = setOf(first.id, second.id))

        val removed = updateEdits(date, DraftEdits(removedTaskIds = setOf(first.id)))
        assertNull(removed.result.blockFor(first.id))
        assertEquals(1, removed.result.blocks.size)
        assertEquals(setOf(first.id), removed.edits.removedTaskIds)

        val restored = updateEdits(date, DraftEdits())
        assertEquals(2, restored.result.blocks.size)
    }

    @Test
    fun `pin of task without duration is rejected`() = runTest {
        val task = addTask("No duration")
        tasks[task.id] = task.copy(durationMinutes = null)
        createDraft(selected = setOf(task.id))

        val failure = runCatching {
            updateEdits(date, DraftEdits(pins = mapOf(task.id to Instant.parse("2026-12-07T12:00:00Z"))))
        }
        assertTrue(failure.exceptionOrNull() is PlanException)
        assertEquals(
            PlanException.Code.INVALID_TRANSITION,
            (failure.exceptionOrNull() as PlanException).code,
        )
    }

    @Test
    fun `overlapping pins produce conflict and block acceptance`() = runTest {
        val first = addTask("First")
        val second = addTask("Second")
        val revision = createDraft(selected = setOf(first.id, second.id))
        val sameStart = Instant.parse("2026-12-07T12:00:00Z")
        updateEdits(
            date,
            DraftEdits(pins = mapOf(first.id to sameStart, second.id to sameStart)),
        )

        val draft = planRepository.getDraft(date)
        requireNotNull(draft)
        assertTrue(draft.result.conflicts.any { it.reason == PlanningReason.PIN_OVERLAP })
        assertEquals(AcceptResult.UnresolvedConflicts, acceptDraft(revision.id))
        assertNull(planRepository.getPlan(date))
    }

    @Test
    fun `pin at current block start terminates and keeps placement`() = runTest {
        val task = addTask("Task")
        val revision = createDraft(selected = setOf(task.id))
        val start = revision.result.blockFor(task.id)?.start
        requireNotNull(start)

        val pinned = updateEdits(date, DraftEdits(pins = mapOf(task.id to start)))
        val block = pinned.result.blockFor(task.id)
        requireNotNull(block)
        assertEquals(start, block.start)
        assertTrue(block.pinned)
    }

    @Test
    fun `late wakeup rebuilds unmarked items and preserves terminal outcomes`() = runTest {
        val completed = addTask("Completed", duration = 30)
        val skipped = addTask("Skipped", duration = 30)
        val deferred = addTask("Deferred", duration = 30)
        val active = addTask("Active", duration = 60)
        val initial = createDraft(selected = setOf(completed.id, skipped.id, deferred.id, active.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        val originalItems = planRepository.getItems(plan.id).associateBy { it.taskId }
        val setOutcome = SetPlanItemOutcome(planRepository, taskRepository, clock)
        setOutcome(plan.id, completed.id, PlanItemOutcome.COMPLETED)
        setOutcome(plan.id, skipped.id, PlanItemOutcome.SKIPPED)
        setOutcome(plan.id, deferred.id, PlanItemOutcome.DEFERRED, date.plusDays(1))

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.LATE_WAKEUP)

        assertEquals(RevisionTrigger.LATE_WAKEUP, adaptation.trigger)
        assertEquals(plan.id, adaptation.planId)
        assertEquals(plan.version, adaptation.basePlanVersion)
        assertNull(adaptation.result.blockFor(completed.id))
        assertNull(adaptation.result.blockFor(skipped.id))
        assertNull(adaptation.result.blockFor(deferred.id))
        val rebuilt = adaptation.result.blockFor(active.id)
        requireNotNull(rebuilt)
        assertEquals(clock.now, rebuilt.start)

        assertEquals(AcceptResult.Accepted, acceptDraft(adaptation.id))
        val items = planRepository.getItems(plan.id).associateBy { it.taskId }
        assertEquals(PlanItemOutcome.COMPLETED, items[completed.id]?.outcome)
        assertEquals(PlanItemOutcome.SKIPPED, items[skipped.id]?.outcome)
        assertEquals(PlanItemOutcome.DEFERRED, items[deferred.id]?.outcome)
        assertEquals(originalItems[completed.id]?.start, items[completed.id]?.start)
        assertEquals(originalItems[skipped.id]?.start, items[skipped.id]?.start)
        assertEquals(date.plusDays(1), items[deferred.id]?.deferredToDate)
        assertEquals(PlanItemOutcome.UNMARKED, items[active.id]?.outcome)
        assertEquals(rebuilt.start, items[active.id]?.start)
        assertNull(tasks[active.id]?.completedAt)
        assertEquals(4, items.size)
    }

    @Test
    fun `manual reschedule cancel leaves active plan unchanged`() = runTest {
        val active = addTask("Active", duration = 60)
        val initial = createDraft(selected = setOf(active.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        val planBefore = planRepository.getPlan(date)
        val itemsBefore = planRepository.getItems(plan.id)

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)
        cancelDraft(adaptation.id)

        assertEquals(planBefore, planRepository.getPlan(date))
        assertEquals(itemsBefore, planRepository.getItems(plan.id))
        assertNull(planRepository.getDraft(date))
    }

    @Test
    fun `accepted adaptation defers task without capacity and clears scheduled date atomically`() = runTest {
        val large = addTask("Too large", duration = 600)
        val small = addTask("Small", duration = 60)
        tasks[large.id] = tasks.getValue(large.id).copy(scheduledDate = date)
        val initial = createDraft(selected = setOf(large.id, small.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        val inputVersionBefore = currentInputVersion

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)
        assertEquals(PlanningReason.NO_CAPACITY, adaptation.result.proposedToMove.firstOrNull { it.taskId == large.id }?.reason)

        assertEquals(AcceptResult.Accepted, acceptDraft(adaptation.id))
        val items = planRepository.getItems(plan.id).associateBy { it.taskId }
        assertEquals(PlanItemOutcome.DEFERRED, items[large.id]?.outcome)
        assertNull(items[large.id]?.deferredToDate)
        assertNull(tasks[large.id]?.scheduledDate)
        assertEquals(PlanItemOutcome.UNMARKED, items[small.id]?.outcome)
        assertTrue(currentInputVersion > inputVersionBefore)
    }

    @Test
    fun `accepted adaptation applies chosen future defer date atomically`() = runTest {
        val large = addTask("Too large", duration = 600)
        val small = addTask("Small", duration = 60)
        val initial = createDraft(selected = setOf(large.id, small.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        val targetDate = date.plusDays(2)

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)
        assertEquals(PlanningReason.NO_CAPACITY, adaptation.result.proposedToMove.firstOrNull { it.taskId == large.id }?.reason)
        val edited = updateEdits(
            date,
            adaptation.edits.copy(deferDates = mapOf(large.id to targetDate)),
        )

        assertEquals(AcceptResult.Accepted, acceptDraft(edited.id))
        val items = planRepository.getItems(plan.id).associateBy { it.taskId }
        assertEquals(PlanItemOutcome.DEFERRED, items[large.id]?.outcome)
        assertEquals(targetDate, items[large.id]?.deferredToDate)
        assertEquals(targetDate, tasks[large.id]?.scheduledDate)
        assertEquals(PlanItemOutcome.UNMARKED, items[small.id]?.outcome)
    }

    @Test
    fun `draft defer date must be after plan date`() = runTest {
        val large = addTask("Too large", duration = 600)
        val small = addTask("Small", duration = 60)
        val initial = createDraft(selected = setOf(large.id, small.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)
        val failure = runCatching {
            updateEdits(
                date,
                adaptation.edits.copy(deferDates = mapOf(large.id to date)),
            )
        }

        assertEquals(PlanException.Code.INVALID_TRANSITION, (failure.exceptionOrNull() as? PlanException)?.code)
        assertEquals(emptyMap<UUID, LocalDate>(), planRepository.getDraft(date)?.edits?.deferDates)
    }

    @Test
    fun `removing proposed task clears its draft defer date`() = runTest {
        val large = addTask("Too large", duration = 600)
        val small = addTask("Small", duration = 60)
        val initial = createDraft(selected = setOf(large.id, small.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)
        updateEdits(
            date,
            adaptation.edits.copy(deferDates = mapOf(large.id to date.plusDays(1))),
        )
        val removed = updateEdits(
            date,
            adaptation.edits.copy(
                removedTaskIds = setOf(large.id),
                deferDates = mapOf(large.id to date.plusDays(1)),
            ),
        )

        assertEquals(emptyMap<UUID, LocalDate>(), removed.edits.deferDates)
    }

    @Test
    fun `accepted initial draft applies chosen date to overflow task without creating outcome`() = runTest {
        val overflow = addTask("Overflow", duration = 900)
        val targetDate = date.plusDays(1)
        val initial = createDraft(selected = setOf(overflow.id))
        assertEquals(PlanningReason.NO_CAPACITY, initial.result.proposedToMove.singleOrNull()?.reason)
        val edited = updateEdits(
            date,
            initial.edits.copy(deferDates = mapOf(overflow.id to targetDate)),
        )

        assertEquals(AcceptResult.Accepted, acceptDraft(edited.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        assertTrue(planRepository.getItems(plan.id).none { it.taskId == overflow.id })
        assertEquals(targetDate, tasks[overflow.id]?.scheduledDate)
    }

    @Test
    fun `accepted initial draft without chosen date returns overflow task to inbox without date`() = runTest {
        val overflow = addTask("Overflow", duration = 900)
        tasks[overflow.id] = tasks.getValue(overflow.id).copy(scheduledDate = date)
        val initial = createDraft(selected = setOf(overflow.id))
        assertEquals(PlanningReason.NO_CAPACITY, initial.result.proposedToMove.singleOrNull()?.reason)

        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        assertTrue(planRepository.getItems(plan.id).none { it.taskId == overflow.id })
        assertNull(tasks[overflow.id]?.scheduledDate)
    }

    @Test
    fun `adaptation accept is stale after outcome changes and does not rewrite plan`() = runTest {
        val active = addTask("Active", duration = 60)
        val initial = createDraft(selected = setOf(active.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.LATE_WAKEUP)
        val itemsBefore = planRepository.getItems(plan.id)
        val versionBefore = planRepository.getPlan(date)?.version

        SetPlanItemOutcome(planRepository, taskRepository, clock)(
            plan.id,
            active.id,
            PlanItemOutcome.SKIPPED,
        )
        val result = acceptDraft(adaptation.id)

        assertEquals(AcceptResult.Stale, result)
        assertEquals(versionBefore, planRepository.getPlan(date)?.version)
        assertEquals(itemsBefore.map { it.copy(outcome = PlanItemOutcome.SKIPPED) }, planRepository.getItems(plan.id))
    }

    @Test
    fun `adaptation accept removes only explicitly removed task without deleting task`() = runTest {
        val removed = addTask("Removed", duration = 30)
        val kept = addTask("Kept", duration = 30)
        val initial = createDraft(selected = setOf(removed.id, kept.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)
        val edited = updateEdits(
            date,
            adaptation.edits.copy(removedTaskIds = setOf(removed.id)),
        )
        assertEquals(AcceptResult.Accepted, acceptDraft(edited.id))

        val items = planRepository.getItems(plan.id)
        assertEquals(listOf(kept.id), items.map { it.taskId })
        assertTrue(tasks.containsKey(removed.id))
        assertNull(tasks[removed.id]?.completedAt)
    }

    @Test
    fun `adaptation accept is invalid when proposed block moves into past`() = runTest {
        val active = addTask("Active", duration = 60)
        val initial = createDraft(selected = setOf(active.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        val original = planRepository.getItems(plan.id).single()

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.LATE_WAKEUP)
        clock.now = Instant.parse("2026-12-07T07:16:00Z")

        assertEquals(AcceptResult.InvalidPlan, acceptDraft(adaptation.id))
        assertEquals(1L, planRepository.getPlan(date)?.version)
        assertEquals(listOf(original), planRepository.getItems(plan.id))
    }

    @Test
    fun `adaptation keeps accepted pin when draft recalculated`() = runTest {
        val task = addTask("Pinned", duration = 60)
        val pinStart = Instant.parse("2026-12-07T07:30:00Z")
        val initial = createDraft(selected = setOf(task.id))
        updateEdits(date, DraftEdits(pins = mapOf(task.id to pinStart)))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)
        assertEquals(pinStart, adaptation.edits.pins[task.id])

        val recalculated = updateEdits(date, adaptation.edits)
        val block = recalculated.result.blockFor(task.id)
        requireNotNull(block)
        assertTrue(block.pinned)
        assertEquals(pinStart, block.start)
    }

    @Test
    fun `adaptation before window starts from window start`() = runTest {
        val active = addTask("Active", duration = 60)
        val initial = createDraft(selected = setOf(active.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))

        clock.now = Instant.parse("2026-12-07T04:00:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE)

        assertEquals(Instant.parse("2026-12-07T05:00:00Z"), adaptation.result.blockFor(active.id)?.start)
    }

    @Test
    fun `adaptation keeps urgent task ahead of ordinary task`() = runTest {
        val ordinary = addTask("Ordinary", priority = Priority.MEDIUM, duration = 60)
        val urgent = addTask("Urgent", priority = Priority.HIGH, duration = 60)
        tasks[urgent.id] = tasks.getValue(urgent.id).copy(
            dueAt = Instant.parse("2026-12-07T10:00:00Z"),
        )
        val initial = createDraft(selected = setOf(ordinary.id, urgent.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.LATE_WAKEUP)

        assertEquals(urgent.id, adaptation.result.blocks.first().taskId)
        assertEquals(Instant.parse("2026-12-07T07:15:00Z"), adaptation.result.blocks.first().start)
    }

    @Test
    fun `adaptation requires active plan and open window`() = runTest {
        val noPlan = runCatching { createAdaptation(RevisionTrigger.LATE_WAKEUP) }
        assertEquals(PlanException.Code.NO_ACTIVE_PLAN, (noPlan.exceptionOrNull() as? PlanException)?.code)

        val active = addTask("Active", duration = 60)
        val initial = createDraft(selected = setOf(active.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        clock.now = Instant.parse("2026-12-07T19:00:00Z")
        val expired = runCatching { createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE) }
        assertEquals(PlanException.Code.WINDOW_EXPIRED, (expired.exceptionOrNull() as? PlanException)?.code)
    }

    @Test
    fun `adaptation can include explicitly selected new inbox task`() = runTest {
        val existing = addTask("Existing", duration = 60)
        val initial = createDraft(selected = setOf(existing.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val fresh = addTask("Fresh", duration = 30)

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE, additional = setOf(fresh.id))

        assertTrue(adaptation.result.blocks.any { it.taskId == fresh.id })
        assertTrue(adaptation.result.blocks.any { it.taskId == existing.id })
    }

    @Test
    fun `adaptation rejects selection of missing task`() = runTest {
        val existing = addTask("Existing", duration = 60)
        val initial = createDraft(selected = setOf(existing.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val missing = UUID.randomUUID()
        val result = runCatching {
            createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE, additional = setOf(missing))
        }
        assertEquals(PlanException.Code.ITEM_NOT_FOUND, (result.exceptionOrNull() as? PlanException)?.code)
    }

    @Test
    fun `accepted adaptation includes selected new inbox task in active plan`() = runTest {
        val existing = addTask("Existing", duration = 60)
        val initial = createDraft(selected = setOf(existing.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val fresh = addTask("Fresh", duration = 30)

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE, additional = setOf(fresh.id))

        assertEquals(AcceptResult.Accepted, acceptDraft(adaptation.id))
        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        val items = planRepository.getItems(plan.id).associateBy { it.taskId }
        assertEquals(2, items.size)
        assertEquals(PlanItemOutcome.UNMARKED, items[existing.id]?.outcome)
        assertEquals(PlanItemOutcome.UNMARKED, items[fresh.id]?.outcome)
    }

    @Test
    fun `cancelled adaptation with selected new task keeps plan and inbox unchanged`() = runTest {
        val existing = addTask("Existing", duration = 60)
        val initial = createDraft(selected = setOf(existing.id))
        assertEquals(AcceptResult.Accepted, acceptDraft(initial.id))
        val fresh = addTask("Fresh", duration = 30)

        clock.now = Instant.parse("2026-12-07T07:15:00Z")
        val adaptation = createAdaptation(RevisionTrigger.MANUAL_RESCHEDULE, additional = setOf(fresh.id))
        cancelDraft(adaptation.id)

        val plan = planRepository.getPlan(date)
        requireNotNull(plan)
        assertEquals(1, planRepository.getItems(plan.id).size)
        val freshAfter = taskRepository.getById(fresh.id)
        requireNotNull(freshAfter)
        assertNull(freshAfter.scheduledDate)
        assertNull(freshAfter.completedAt)
    }

    private suspend fun createDraft(selected: Set<UUID>): PlanRevision =
        CreatePlanDraft(planRepository, taskRepository, planner, clock, ids, zone)(date, selected)

    private suspend fun createAdaptation(
        trigger: RevisionTrigger,
        additional: Set<UUID> = emptySet(),
    ): PlanRevision =
        CreateAdaptationDraft(planRepository, taskRepository, planner, clock, ids)(date, trigger, additional)

    private suspend fun updateOrder(date: LocalDate, order: Map<UUID, Int>): PlanRevision =
        UpdateDraftEdits(planRepository, taskRepository, planner, clock)(date, DraftEdits(manualOrder = order))

    private suspend fun updateEdits(date: LocalDate, edits: DraftEdits): PlanRevision =
        UpdateDraftEdits(planRepository, taskRepository, planner, clock)(date, edits)

    private suspend fun acceptDraft(id: RevisionId): AcceptResult =
        AcceptPlanDraft(planRepository, taskRepository, clock, ids)(id)

    private suspend fun cancelDraft(id: RevisionId) =
        CancelPlanDraft(planRepository)(id)

    private fun addTask(
        title: String,
        priority: Priority = Priority.MEDIUM,
        duration: Int = 60,
    ): Task {
        val task = Task(
            id = UUID.nameUUIDFromBytes(title.toByteArray()),
            title = title,
            description = "",
            durationMinutes = duration,
            dueAt = null,
            scheduledDate = null,
            priority = priority,
            createdAt = now,
            updatedAt = now,
            completedAt = null,
        )
        tasks[task.id] = task
        return task
    }

    private class FakeClock(var now: Instant) : Clock {
        override fun now(): Instant = now
    }

    private class FakeIdGenerator : IdGenerator {
        private var counter = 0
        override fun newId(): UUID = UUID.fromString(
            "10000000-0000-0000-0000-${(++counter).toString().padStart(12, '0')}",
        )
    }

    private class FakeTaskRepository(
        private val tasks: MutableMap<UUID, Task>,
        private val onVersionChanged: () -> Unit,
    ) : TaskRepository {
        private val flow = MutableStateFlow<List<Task>>(emptyList())
        override fun observeInbox(): Flow<List<Task>> = flow
        override suspend fun getById(id: UUID): Task? = tasks[id]
        override suspend fun getUncompleted(): List<Task> = tasks.values.filter { !it.isCompleted }
        override suspend fun save(task: Task) {
            tasks[task.id] = task
            flow.value = tasks.values.toList()
            onVersionChanged()
        }
        override suspend fun delete(id: UUID) {
            tasks.remove(id)
            flow.value = tasks.values.toList()
            onVersionChanged()
        }
    }

    private class FakePlanRepository(
        private val tasks: MutableMap<UUID, Task>,
        private val onInputVersionChanged: () -> Unit,
    ) : PlanRepository {
        private var inputVersion = 0L
        private var settingsVersion = 0L
        private var inputVersionProvider: () -> Long = { inputVersion }

        fun setInputVersionProvider(provider: () -> Long) {
            inputVersionProvider = provider
        }
        private var plan: DailyPlan? = null
        private val items = mutableListOf<PlanItem>()
        private val revisions = mutableMapOf<RevisionId, PlanRevision>()
        private var draftId: RevisionId? = null

        override fun observePlan(date: LocalDate): Flow<DailyPlan?> = MutableStateFlow(plan)
        override fun observeItems(planId: PlanId): Flow<List<PlanItem>> =
            MutableStateFlow(items.filter { it.planId == planId })
        override fun observeDraft(date: LocalDate): Flow<PlanRevision?> =
            MutableStateFlow(draftId?.let(revisions::get))

        override suspend fun getPlan(date: LocalDate): DailyPlan? = plan?.takeIf { it.date == date }
        override suspend fun getPlanById(id: PlanId): DailyPlan? = plan?.takeIf { it.id == id }
        override suspend fun getItems(planId: PlanId): List<PlanItem> = items.filter { it.planId == planId }
        override suspend fun getDraft(date: LocalDate): PlanRevision? =
            draftId?.let(revisions::get)?.takeIf { it.date == date }
        override suspend fun getRevision(id: RevisionId): PlanRevision? = revisions[id]
        override suspend fun activePlansOverlapping(
            start: Instant,
            end: Instant,
            excludeId: PlanId?,
        ): List<DailyPlan> = listOfNotNull(plan).filter { it.id != excludeId && it.windowStart < end && it.windowEnd > start }

        override suspend fun activePlanAt(instant: Instant): DailyPlan? =
            plan?.takeIf {
                it.windowEnd > instant && instant.atZone(it.zoneId).toLocalDate() == it.date
            }

        override suspend fun inputVersion(): Long = inputVersionProvider()
        override suspend fun settingsVersion(): Long = settingsVersion

        override suspend fun saveDraft(revision: PlanRevision): Boolean {
            val existing = revisions[revision.id]
            if (existing?.state == RevisionState.ACCEPTED) return false
            revisions[revision.id] = revision
            draftId = revision.id
            return true
        }

        override suspend fun deleteDraft(id: RevisionId) {
            revisions.remove(id)
            if (draftId == id) draftId = null
        }

        override suspend fun acceptDraft(
            revision: PlanRevision,
            plan: DailyPlan,
            items: List<PlanItem>,
            expectedInputVersion: Long,
            expectedSettingsVersion: Long,
            expectedNow: Instant,
            currentTasks: Map<UUID, Task>,
            updatedTasks: Map<UUID, Task>,
            removedItemTaskIds: Set<UUID>,
        ): AcceptResult {
            val stored = revisions[revision.id] ?: return AcceptResult.Stale
            if (stored.state == RevisionState.ACCEPTED) return AcceptResult.AlreadyAccepted
            if (stored.state != RevisionState.PENDING) return AcceptResult.Stale
            if (stored.inputVersion != inputVersionProvider()) return AcceptResult.Stale
            if (stored.settingsVersion != settingsVersion) return AcceptResult.Stale
            if (stored.basePlanVersion != (this.plan?.version ?: 0L)) return AcceptResult.Stale
            if (stored.planId != null && stored.planId != plan.id) return AcceptResult.Stale
            if (plan.version != stored.basePlanVersion + 1) return AcceptResult.Stale
            if (!plan.windowStart.isBefore(plan.windowEnd)) return AcceptResult.InvalidPlan
            if (!expectedNow.isBefore(plan.windowEnd)) return AcceptResult.Expired
            if (updatedTasks.keys.any { it !in currentTasks }) return AcceptResult.InvalidPlan
            if (removedItemTaskIds.any { removedId -> items.any { it.taskId == removedId } }) {
                return AcceptResult.InvalidPlan
            }
            val lower = maxOf(plan.windowStart, expectedNow)
            val timedItems = items.filter { it.start != null || it.end != null }
            if (timedItems.any { it.start == null || it.end == null || !it.start.isBefore(it.end) }) {
                return AcceptResult.InvalidPlan
            }
            if (timedItems.any {
                    requireNotNull(it.start).isBefore(plan.windowStart) ||
                        requireNotNull(it.end).isAfter(plan.windowEnd)
                }
            ) {
                return AcceptResult.InvalidPlan
            }
            val executableBlocks = timedItems.filter { it.outcome == PlanItemOutcome.UNMARKED }
            if (executableBlocks.any { !it.pinned && requireNotNull(it.start).isBefore(lower) }) {
                return AcceptResult.InvalidPlan
            }
            if (executableBlocks.any { currentTasks[it.taskId]?.completedAt != null }) {
                return AcceptResult.InvalidPlan
            }
            val sorted = executableBlocks.sortedBy { it.start }
            sorted.zipWithNext { a, b ->
                if (requireNotNull(a.end).isAfter(requireNotNull(b.start))) return AcceptResult.InvalidPlan
            }
            if (items.any {
                    it.outcome == PlanItemOutcome.UNMARKED && currentTasks[it.taskId]?.completedAt != null
                }
            ) {
                return AcceptResult.InvalidPlan
            }
            this.plan = plan
            this.items.clear()
            this.items += items
            removedItemTaskIds.forEach { removedId ->
                this.items.removeAll { it.planId == plan.id && it.taskId == removedId }
            }
            updatedTasks.forEach { (id, task) -> tasks[id] = task }
            if (updatedTasks.isNotEmpty()) onInputVersionChanged()
            revisions[revision.id] = stored.copy(state = RevisionState.ACCEPTED)
            draftId = null
            return AcceptResult.Accepted
        }

        override suspend fun applyOutcome(
            planId: PlanId,
            taskId: UUID,
            expectedOutcome: PlanItemOutcome,
            updatedItem: PlanItem,
            updatedTask: Task,
        ): Boolean {
            val index = items.indexOfFirst { it.planId == planId && it.taskId == taskId }
            if (index < 0 || items[index].outcome != expectedOutcome) return false
            items[index] = updatedItem
            tasks[taskId] = updatedTask
            onInputVersionChanged()
            return true
        }

        fun snapshot(): Snapshot = Snapshot(plan, items.toList(), revisions.toMap(), draftId, inputVersion)
        fun restore(snapshot: Snapshot) {
            plan = snapshot.plan
            items.clear()
            items += snapshot.items
            revisions.clear()
            revisions += snapshot.revisions
            draftId = snapshot.draftId
            inputVersion = snapshot.inputVersion
        }

        data class Snapshot(
            val plan: DailyPlan?,
            val items: List<PlanItem>,
            val revisions: Map<RevisionId, PlanRevision>,
            val draftId: RevisionId?,
            val inputVersion: Long,
        )

        private fun maxOf(first: Instant, second: Instant): Instant =
            if (first.isAfter(second)) first else second
    }
}