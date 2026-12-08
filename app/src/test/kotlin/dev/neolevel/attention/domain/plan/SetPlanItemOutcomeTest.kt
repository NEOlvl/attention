package dev.neolevel.attention.domain.plan

import dev.neolevel.attention.domain.Clock
import dev.neolevel.attention.domain.TaskRepository
import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class SetPlanItemOutcomeTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val date = LocalDate.parse("2026-12-07")
    private val now = Instant.parse("2026-12-07T08:00:00Z")
    private lateinit var tasks: MutableMap<UUID, Task>
    private lateinit var planRepository: FakePlanRepository
    private lateinit var taskRepository: FakeTaskRepository
    private val clock = object : Clock {
        override fun now(): Instant = now
    }
    private var inputVersion = 0L

    @Before
    fun setUp() {
        tasks = mutableMapOf()
        inputVersion = 0
        planRepository = FakePlanRepository(tasks) { inputVersion++ }
        taskRepository = FakeTaskRepository(tasks)
    }

    @Test
    fun `completed sets item outcome and task completedAt atomically`() = runTest {
        val (plan, task) = activePlanWithTask()

        useCase()(plan.id, task.id, PlanItemOutcome.COMPLETED)

        val item = planRepository.getItems(plan.id).single()
        assertEquals(PlanItemOutcome.COMPLETED, item.outcome)
        assertEquals(now, tasks[task.id]?.completedAt)
        assertEquals(1L, inputVersion)
    }

    @Test
    fun `unmarking completed clears task completedAt`() = runTest {
        val (plan, task) = activePlanWithTask()
        val useCase = useCase()
        useCase(plan.id, task.id, PlanItemOutcome.COMPLETED)

        useCase(plan.id, task.id, PlanItemOutcome.UNMARKED)

        assertEquals(PlanItemOutcome.UNMARKED, planRepository.getItems(plan.id).single().outcome)
        assertNull(tasks[task.id]?.completedAt)
    }

    @Test
    fun `skipped keeps task uncompleted`() = runTest {
        val (plan, task) = activePlanWithTask()

        useCase()(plan.id, task.id, PlanItemOutcome.SKIPPED)

        assertEquals(PlanItemOutcome.SKIPPED, planRepository.getItems(plan.id).single().outcome)
        assertNull(tasks[task.id]?.completedAt)
    }

    @Test
    fun `completed can switch to skipped and clears completion`() = runTest {
        val (plan, task) = activePlanWithTask()
        val useCase = useCase()
        useCase(plan.id, task.id, PlanItemOutcome.COMPLETED)

        useCase(plan.id, task.id, PlanItemOutcome.SKIPPED)

        assertEquals(PlanItemOutcome.SKIPPED, planRepository.getItems(plan.id).single().outcome)
        assertNull(tasks[task.id]?.completedAt)
    }

    @Test
    fun `deferred to future date updates task scheduledDate in same write`() = runTest {
        val (plan, task) = activePlanWithTask()
        val target = date.plusDays(2)

        useCase()(plan.id, task.id, PlanItemOutcome.DEFERRED, target)

        val item = planRepository.getItems(plan.id).single()
        assertEquals(PlanItemOutcome.DEFERRED, item.outcome)
        assertEquals(target, item.deferredToDate)
        assertEquals(target, tasks[task.id]?.scheduledDate)
    }

    @Test
    fun `deferred without date returns task to inbox`() = runTest {
        val (plan, task) = activePlanWithTask()

        useCase()(plan.id, task.id, PlanItemOutcome.DEFERRED, null)

        val item = planRepository.getItems(plan.id).single()
        assertEquals(PlanItemOutcome.DEFERRED, item.outcome)
        assertNull(item.deferredToDate)
        assertNull(tasks[task.id]?.scheduledDate)
    }

    @Test
    fun `deferred is terminal`() = runTest {
        val (plan, task) = activePlanWithTask()
        val useCase = useCase()
        useCase(plan.id, task.id, PlanItemOutcome.DEFERRED, null)

        assertInvalidTransition {
            useCase(plan.id, task.id, PlanItemOutcome.UNMARKED)
        }
        assertInvalidTransition {
            useCase(plan.id, task.id, PlanItemOutcome.COMPLETED)
        }
    }

    @Test
    fun `skipped can be deferred without unmarking first`() = runTest {
        val (plan, task) = activePlanWithTask()
        val useCase = useCase()
        useCase(plan.id, task.id, PlanItemOutcome.SKIPPED)
        val target = date.plusDays(1)

        useCase(plan.id, task.id, PlanItemOutcome.DEFERRED, target)

        val item = planRepository.getItems(plan.id).single()
        assertEquals(PlanItemOutcome.DEFERRED, item.outcome)
        assertEquals(target, item.deferredToDate)
        assertEquals(target, tasks[task.id]?.scheduledDate)
    }

    @Test
    fun `repeat defer cannot rewrite original deferred state`() = runTest {
        val (plan, task) = activePlanWithTask()
        val useCase = useCase()
        val originalTarget = date.plusDays(1)
        useCase(plan.id, task.id, PlanItemOutcome.DEFERRED, originalTarget)

        assertInvalidTransition {
            useCase(plan.id, task.id, PlanItemOutcome.DEFERRED, date.plusDays(3))
        }

        val item = planRepository.getItems(plan.id).single()
        assertEquals(originalTarget, item.deferredToDate)
        assertEquals(originalTarget, tasks[task.id]?.scheduledDate)
    }

    @Test
    fun `completed cannot be deferred directly`() = runTest {
        val (plan, task) = activePlanWithTask()
        val useCase = useCase()
        useCase(plan.id, task.id, PlanItemOutcome.COMPLETED)

        assertInvalidTransition {
            useCase(plan.id, task.id, PlanItemOutcome.DEFERRED, date.plusDays(1))
        }
    }

    @Test
    fun `defer date must be after plan date`() = runTest {
        val (plan, task) = activePlanWithTask()

        assertInvalidTransition {
            useCase()(plan.id, task.id, PlanItemOutcome.DEFERRED, date)
        }
    }

    @Test
    fun `deferred date param rejected for other outcomes`() = runTest {
        val (plan, task) = activePlanWithTask()

        assertInvalidTransition {
            useCase()(plan.id, task.id, PlanItemOutcome.COMPLETED, date.plusDays(1))
        }
    }

    @Test
    fun `missing item throws not found`() = runTest {
        val (plan, _) = activePlanWithTask()
        try {
            useCase()(plan.id, UUID.randomUUID(), PlanItemOutcome.COMPLETED)
            fail("expected PlanException")
        } catch (e: PlanException) {
            assertEquals(PlanException.Code.ITEM_NOT_FOUND, e.code)
        }
    }

    @Test
    fun `stale write when outcome changed concurrently`() = runTest {
        val (plan, task) = activePlanWithTask()
        planRepository.failNextOutcomeCheck = true

        try {
            useCase()(plan.id, task.id, PlanItemOutcome.COMPLETED)
            fail("expected PlanException")
        } catch (e: PlanException) {
            assertEquals(PlanException.Code.STALE, e.code)
        }
        assertEquals(PlanItemOutcome.UNMARKED, planRepository.getItems(plan.id).single().outcome)
        assertNull(tasks[task.id]?.completedAt)
    }

    private fun useCase() = SetPlanItemOutcome(planRepository, taskRepository, clock)

    private suspend fun assertInvalidTransition(block: suspend () -> Unit) {
        try {
            block()
            fail("expected PlanException")
        } catch (e: PlanException) {
            assertEquals(PlanException.Code.INVALID_TRANSITION, e.code)
        }
    }

    private fun activePlanWithTask(): Pair<DailyPlan, Task> {
        val task = Task(
            id = UUID.randomUUID(),
            title = "Task",
            description = "",
            durationMinutes = 60,
            dueAt = null,
            scheduledDate = null,
            priority = Priority.MEDIUM,
            createdAt = now,
            updatedAt = now,
            completedAt = null,
        )
        tasks[task.id] = task
        val plan = DailyPlan(
            id = PlanId(UUID.randomUUID()),
            date = date,
            zoneId = zone,
            windowStart = Instant.parse("2026-12-07T05:00:00Z"),
            windowEnd = Instant.parse("2026-12-07T19:00:00Z"),
            version = 1,
            createdAt = now,
        )
        val item = PlanItem(
            planId = plan.id,
            taskId = task.id,
            start = plan.windowStart,
            end = plan.windowStart.plusSeconds(3600),
            manualPosition = null,
            pinned = false,
            outcome = PlanItemOutcome.UNMARKED,
            deferredToDate = null,
        )
        planRepository.seed(plan, listOf(item))
        return plan to task
    }

    private class FakeTaskRepository(
        private val tasks: MutableMap<UUID, Task>,
    ) : TaskRepository {
        override fun observeInbox(): Flow<List<Task>> = MutableStateFlow(tasks.values.toList())
        override suspend fun getById(id: UUID): Task? = tasks[id]
        override suspend fun getUncompleted(): List<Task> = tasks.values.filter { !it.isCompleted }
        override suspend fun save(task: Task) {
            tasks[task.id] = task
        }
        override suspend fun delete(id: UUID) {
            tasks.remove(id)
        }
    }

    private class FakePlanRepository(
        private val tasks: MutableMap<UUID, Task>,
        private val onVersionChanged: () -> Unit,
    ) : PlanRepository {
        private var plan: DailyPlan? = null
        private val items = mutableListOf<PlanItem>()
        var failNextOutcomeCheck = false

        fun seed(plan: DailyPlan, planItems: List<PlanItem>) {
            this.plan = plan
            items.clear()
            items += planItems
        }

        override fun observePlan(date: LocalDate): Flow<DailyPlan?> = MutableStateFlow(plan)
        override fun observeItems(planId: PlanId): Flow<List<PlanItem>> = MutableStateFlow(items)
        override fun observeDraft(date: LocalDate): Flow<PlanRevision?> = MutableStateFlow(null)
        override suspend fun getPlan(date: LocalDate): DailyPlan? = plan?.takeIf { it.date == date }
        override suspend fun getPlanById(id: PlanId): DailyPlan? = plan?.takeIf { it.id == id }
        override suspend fun getItems(planId: PlanId): List<PlanItem> = items.filter { it.planId == planId }
        override suspend fun getDraft(date: LocalDate): PlanRevision? = null
        override suspend fun getRevision(id: RevisionId): PlanRevision? = null
        override suspend fun activePlansOverlapping(start: Instant, end: Instant, excludeId: PlanId?): List<DailyPlan> =
            emptyList()
        override suspend fun activePlanAt(instant: Instant): DailyPlan? =
            plan?.takeIf {
                it.windowEnd > instant && instant.atZone(it.zoneId).toLocalDate() == it.date
            }

        override suspend fun inputVersion(): Long = 0
        override suspend fun settingsVersion(): Long = 0
        override suspend fun saveDraft(revision: PlanRevision): Boolean = true
        override suspend fun deleteDraft(id: RevisionId) = Unit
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
        ): AcceptResult = AcceptResult.Stale

        override suspend fun applyOutcome(
            planId: PlanId,
            taskId: UUID,
            expectedOutcome: PlanItemOutcome,
            updatedItem: PlanItem,
            updatedTask: Task,
        ): Boolean {
            val index = items.indexOfFirst { it.planId == planId && it.taskId == taskId }
            if (index < 0) return false
            if (failNextOutcomeCheck) {
                failNextOutcomeCheck = false
                return false
            }
            if (items[index].outcome != expectedOutcome) return false
            items[index] = updatedItem
            tasks[taskId] = updatedTask
            onVersionChanged()
            return true
        }
    }
}
