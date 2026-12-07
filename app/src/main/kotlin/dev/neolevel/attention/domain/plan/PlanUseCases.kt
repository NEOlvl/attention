package dev.neolevel.attention.domain.plan

import dev.neolevel.attention.domain.Clock
import dev.neolevel.attention.domain.IdGenerator
import dev.neolevel.attention.domain.TaskRepository
import dev.neolevel.attention.domain.planning.DeterministicPlanner
import dev.neolevel.attention.domain.planning.FixedBlock
import dev.neolevel.attention.domain.planning.PlanningResult
import dev.neolevel.attention.domain.planning.PlanningSnapshot
import dev.neolevel.attention.domain.planning.PlanningTask
import dev.neolevel.attention.domain.planning.PlanningWindow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

class PlanException(val code: Code) : IllegalStateException() {
    enum class Code {
        NO_TASKS_SELECTED,
        PLAN_ALREADY_ACTIVE,
        WINDOW_INVALID,
        NO_ACTIVE_DRAFT,
        STALE,
        ITEM_NOT_FOUND,
        INVALID_TRANSITION,
    }
}

data class PlanDayState(
    val plan: DailyPlan?,
    val items: List<PlanItem>,
    val draft: PlanRevision?,
) {
    val hasPendingDraft: Boolean get() = draft != null
}

class ObservePlanDay(
    private val planRepository: PlanRepository,
) {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    operator fun invoke(date: LocalDate): Flow<PlanDayState> {
        val planFlow = planRepository.observePlan(date)
        val itemsFlow = planFlow.flatMapLatest { plan ->
            if (plan == null) flowOf(emptyList()) else planRepository.observeItems(plan.id)
        }
        return combine(
            planFlow,
            itemsFlow,
            planRepository.observeDraft(date),
        ) { plan, items, draft ->
            PlanDayState(plan = plan, items = items, draft = draft)
        }
    }
}

class CreatePlanDraft(
    private val planRepository: PlanRepository,
    private val taskRepository: TaskRepository,
    private val planner: DeterministicPlanner,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
    private val zoneId: ZoneId,
) {
    suspend operator fun invoke(
        date: LocalDate,
        selectedTaskIds: Set<UUID>,
        manualOrder: Map<UUID, Int> = emptyMap(),
    ): PlanRevision {
        if (selectedTaskIds.isEmpty()) throw PlanException(PlanException.Code.NO_TASKS_SELECTED)
        val now = clock.now()
        val existingPlan = planRepository.getPlan(date)
        if (existingPlan != null && existingPlan.windowEnd.isAfter(now)) {
            throw PlanException(PlanException.Code.PLAN_ALREADY_ACTIVE)
        }
        val window = PlanningWindow(date, LocalTime.of(8, 0), LocalTime.of(22, 0), zoneId)
        val windowStart = date.atTime(window.start).atZone(zoneId).toInstant()
        val windowEnd = date.atTime(window.end).atZone(zoneId).toInstant()
        if (!windowStart.isBefore(windowEnd)) throw PlanException(PlanException.Code.WINDOW_INVALID)
        val overlapping = planRepository.activePlansOverlapping(windowStart, windowEnd, existingPlan?.id)
            .filter { it.windowEnd.isAfter(now) }
        if (overlapping.isNotEmpty()) throw PlanException(PlanException.Code.PLAN_ALREADY_ACTIVE)

        val tasks = selectedTaskIds.mapNotNull { taskRepository.getById(it) }.filter { !it.isCompleted }
        if (tasks.isEmpty()) throw PlanException(PlanException.Code.NO_TASKS_SELECTED)
        val result = planner.plan(
            PlanningSnapshot(
                now = now,
                window = window,
                tasks = tasks.map { PlanningTask(it, manualOrder[it.id]) },
                fixedBlocks = emptyList(),
            ),
        )
        val revision = PlanRevision(
            id = RevisionId(idGenerator.newId()),
            planId = existingPlan?.id ?: PlanId(idGenerator.newId()),
            date = date,
            zoneId = zoneId,
            windowStart = windowStart,
            windowEnd = windowEnd,
            trigger = RevisionTrigger.INITIAL,
            basePlanVersion = existingPlan?.version ?: 0L,
            inputVersion = planRepository.inputVersion(),
            settingsVersion = planRepository.settingsVersion(),
            result = result,
            state = RevisionState.PENDING,
            createdAt = now,
        )
        if (!planRepository.saveDraft(revision)) throw PlanException(PlanException.Code.STALE)
        return revision
    }
}

class UpdateDraftEdits(
    private val planRepository: PlanRepository,
    private val taskRepository: TaskRepository,
    private val planner: DeterministicPlanner,
    private val clock: Clock,
) {
    suspend operator fun invoke(date: LocalDate, edits: DraftEdits): PlanRevision {
        val current = planRepository.getDraft(date) ?: throw PlanException(PlanException.Code.NO_ACTIVE_DRAFT)
        val allIds = current.result.allTaskIds() + current.edits.removedTaskIds
        val tasksById = allIds.mapNotNull { taskRepository.getById(it) }.associateBy { it.id }
        edits.pins.keys.forEach { id ->
            val task = tasksById[id] ?: throw PlanException(PlanException.Code.ITEM_NOT_FOUND)
            if (task.durationMinutes == null) throw PlanException(PlanException.Code.INVALID_TRANSITION)
        }
        val tasks = allIds.mapNotNull { tasksById[it] }
            .filter { !it.isCompleted && it.id !in edits.removedTaskIds }
        val fixedBlocks = edits.pins.mapNotNull { (id, start) ->
            val task = tasksById[id] ?: return@mapNotNull null
            if (id in edits.removedTaskIds) return@mapNotNull null
            val duration = task.durationMinutes ?: return@mapNotNull null
            FixedBlock(id, start, start.plusSeconds(duration * 60L))
        }
        val result = planner.plan(
            PlanningSnapshot(
                now = clock.now(),
                window = PlanningWindow(
                    date = date,
                    start = current.windowStart.atZone(current.zoneId).toLocalTime(),
                    end = current.windowEnd.atZone(current.zoneId).toLocalTime(),
                    zoneId = current.zoneId,
                ),
                tasks = tasks.map { PlanningTask(it, edits.manualOrder[it.id]) },
                fixedBlocks = fixedBlocks,
            ),
        )
        val updated = current.copy(result = result, edits = edits, createdAt = clock.now())
        if (!planRepository.saveDraft(updated)) throw PlanException(PlanException.Code.STALE)
        return updated
    }
}

class SetPlanItemOutcome(
    private val planRepository: PlanRepository,
    private val taskRepository: TaskRepository,
    private val clock: Clock,
) {
    suspend operator fun invoke(
        planId: PlanId,
        taskId: UUID,
        target: PlanItemOutcome,
        deferredToDate: LocalDate? = null,
    ): PlanItem {
        if (target != PlanItemOutcome.DEFERRED && deferredToDate != null) {
            throw PlanException(PlanException.Code.INVALID_TRANSITION)
        }
        val item = planRepository.getItems(planId).firstOrNull { it.taskId == taskId }
            ?: throw PlanException(PlanException.Code.ITEM_NOT_FOUND)
        val task = taskRepository.getById(taskId)
            ?: throw PlanException(PlanException.Code.ITEM_NOT_FOUND)
        if (target == PlanItemOutcome.DEFERRED && deferredToDate != null) {
            val plan = planRepository.getPlanById(planId)
                ?: throw PlanException(PlanException.Code.ITEM_NOT_FOUND)
            if (!deferredToDate.isAfter(plan.date)) throw PlanException(PlanException.Code.INVALID_TRANSITION)
        }
        if (item.outcome == target && target != PlanItemOutcome.DEFERRED) return item
        if (!isAllowed(item.outcome, target)) throw PlanException(PlanException.Code.INVALID_TRANSITION)

        val now = clock.now()
        val completedAt = when {
            target == PlanItemOutcome.COMPLETED -> now
            item.outcome == PlanItemOutcome.COMPLETED -> null
            else -> task.completedAt
        }
        val updatedTask = task.copy(
            completedAt = completedAt,
            scheduledDate = if (target == PlanItemOutcome.DEFERRED) deferredToDate else task.scheduledDate,
            updatedAt = now,
        )
        val updatedItem = item.copy(
            outcome = target,
            deferredToDate = if (target == PlanItemOutcome.DEFERRED) deferredToDate else null,
        )
        val applied = planRepository.applyOutcome(planId, taskId, item.outcome, updatedItem, updatedTask)
        if (!applied) throw PlanException(PlanException.Code.STALE)
        return updatedItem
    }

    private fun isAllowed(current: PlanItemOutcome, target: PlanItemOutcome): Boolean = when (current) {
        PlanItemOutcome.UNMARKED -> target != PlanItemOutcome.UNMARKED
        PlanItemOutcome.COMPLETED -> target == PlanItemOutcome.UNMARKED || target == PlanItemOutcome.SKIPPED
        PlanItemOutcome.SKIPPED -> target != PlanItemOutcome.SKIPPED
        PlanItemOutcome.DEFERRED -> false
    }
}

class CancelPlanDraft(
    private val planRepository: PlanRepository,
) {
    suspend operator fun invoke(revisionId: RevisionId) {
        val revision = planRepository.getRevision(revisionId)
            ?: throw PlanException(PlanException.Code.NO_ACTIVE_DRAFT)
        if (revision.state == RevisionState.PENDING) {
            planRepository.deleteDraft(revisionId)
        }
    }
}

class AcceptPlanDraft(
    private val planRepository: PlanRepository,
    private val taskRepository: TaskRepository,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
) {
    suspend operator fun invoke(revisionId: RevisionId): AcceptResult {
        val revision = planRepository.getRevision(revisionId) ?: return AcceptResult.Stale
        if (revision.state == RevisionState.ACCEPTED) return AcceptResult.AlreadyAccepted
        if (revision.state != RevisionState.PENDING) return AcceptResult.Stale
        if (revision.result.conflicts.isNotEmpty()) return AcceptResult.UnresolvedConflicts
        val now = clock.now()
        val plan = revision.toPlan()
        val items = revision.toItems(plan.id)
        val currentTasks = (revision.result.allTaskIds() + items.map { it.taskId })
            .mapNotNull { taskRepository.getById(it) }
            .associateBy { it.id }
        return planRepository.acceptDraft(
            revision = revision,
            plan = plan,
            items = items,
            expectedInputVersion = revision.inputVersion,
            expectedSettingsVersion = revision.settingsVersion,
            expectedNow = now,
            currentTasks = currentTasks,
        )
    }

    private fun PlanRevision.toPlan(): DailyPlan = DailyPlan(
        id = planId ?: PlanId(idGenerator.newId()),
        date = date,
        zoneId = zoneId,
        windowStart = windowStart,
        windowEnd = windowEnd,
        version = basePlanVersion + 1,
        createdAt = clock.now(),
    )

    private fun PlanRevision.toItems(planId: PlanId): List<PlanItem> = buildList {
        result.blocks.forEach { block ->
            add(
                PlanItem(
                    planId = planId,
                    taskId = block.taskId,
                    start = block.start,
                    end = block.end,
                    manualPosition = null,
                    pinned = block.pinned,
                    outcome = PlanItemOutcome.UNMARKED,
                    deferredToDate = null,
                ),
            )
        }
        result.withoutTime.forEach { placement ->
            add(
                PlanItem(
                    planId = planId,
                    taskId = placement.taskId,
                    start = null,
                    end = null,
                    manualPosition = null,
                    pinned = false,
                    outcome = PlanItemOutcome.UNMARKED,
                    deferredToDate = null,
                ),
            )
        }
    }
}

private fun PlanningResult.allTaskIds(): Set<UUID> = buildSet {
    blocks.forEach { add(it.taskId) }
    withoutTime.forEach { add(it.taskId) }
    proposedToMove.forEach { add(it.taskId) }
    conflicts.forEach { addAll(it.taskIds) }
}