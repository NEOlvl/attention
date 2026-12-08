package dev.neolevel.attention.domain.plan

import dev.neolevel.attention.domain.Clock
import dev.neolevel.attention.domain.IdGenerator
import dev.neolevel.attention.domain.TaskRepository
import dev.neolevel.attention.domain.planning.DeterministicPlanner
import dev.neolevel.attention.domain.settings.DayWindow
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
        NO_ACTIVE_PLAN,
        WINDOW_EXPIRED,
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

class ResolveEffectiveToday(
    private val planRepository: PlanRepository,
    private val clock: Clock,
    private val timeZone: suspend () -> ZoneId,
) {
    suspend operator fun invoke(): LocalDate {
        val instant = clock.now()
        return planRepository.activePlanAt(instant)?.date
            ?: instant.atZone(timeZone()).toLocalDate()
    }
}

class CreatePlanDraft(
    private val planRepository: PlanRepository,
    private val taskRepository: TaskRepository,
    private val planner: DeterministicPlanner,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
    private val zoneId: ZoneId,
    private val timeZone: suspend () -> ZoneId = { zoneId },
    private val dayWindow: suspend () -> DayWindow = { DayWindow.DEFAULT },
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
        val inputVersion = planRepository.inputVersion()
        val settingsVersion = planRepository.settingsVersion()
        val configuredZone = timeZone()
        val configured = dayWindow()
        val start = LocalTime.of(configured.startMinuteOfDay / 60, configured.startMinuteOfDay % 60)
        val end = LocalTime.of(configured.endMinuteOfDay / 60, configured.endMinuteOfDay % 60)
        val window = PlanningWindow(date, start, end, configuredZone)
        val windowStart = date.atTime(window.start).atZone(configuredZone).toInstant()
        val windowEnd = date.atTime(window.end).atZone(configuredZone).toInstant()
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
            zoneId = configuredZone,
            windowStart = windowStart,
            windowEnd = windowEnd,
            trigger = RevisionTrigger.INITIAL,
            basePlanVersion = existingPlan?.version ?: 0L,
            inputVersion = inputVersion,
            settingsVersion = settingsVersion,
            result = result,
            state = RevisionState.PENDING,
            createdAt = now,
        )
        if (!planRepository.saveDraft(revision)) throw PlanException(PlanException.Code.STALE)
        return revision
    }
}

class CreateAdaptationDraft(
    private val planRepository: PlanRepository,
    private val taskRepository: TaskRepository,
    private val planner: DeterministicPlanner,
    private val clock: Clock,
    private val idGenerator: IdGenerator,
) {
    suspend operator fun invoke(
        date: LocalDate,
        trigger: RevisionTrigger,
        additionalTaskIds: Set<UUID> = emptySet(),
    ): PlanRevision {
        if (trigger != RevisionTrigger.LATE_WAKEUP && trigger != RevisionTrigger.MANUAL_RESCHEDULE) {
            throw PlanException(PlanException.Code.INVALID_TRANSITION)
        }
        val now = clock.now()
        val inputVersion = planRepository.inputVersion()
        val settingsVersion = planRepository.settingsVersion()
        val plan = planRepository.getPlan(date) ?: throw PlanException(PlanException.Code.NO_ACTIVE_PLAN)
        if (!now.isBefore(plan.windowEnd)) throw PlanException(PlanException.Code.WINDOW_EXPIRED)
        val activeItems = planRepository.getItems(plan.id)
            .filter { it.outcome == PlanItemOutcome.UNMARKED }
        if (activeItems.isEmpty()) throw PlanException(PlanException.Code.NO_TASKS_SELECTED)
        val tasks = activeItems.map { item ->
            taskRepository.getById(item.taskId) ?: throw PlanException(PlanException.Code.ITEM_NOT_FOUND)
        }.filter { !it.isCompleted }
        val additional = (additionalTaskIds - activeItems.map { it.taskId }.toSet())
            .map { taskRepository.getById(it) ?: throw PlanException(PlanException.Code.ITEM_NOT_FOUND) }
            .filter { !it.isCompleted }
        val allTasks = tasks + additional
        if (allTasks.isEmpty()) throw PlanException(PlanException.Code.NO_TASKS_SELECTED)
        val tasksById = allTasks.associateBy { it.id }
        val pins = activeItems.mapNotNull { item ->
            val start = item.start ?: return@mapNotNull null
            if (!item.pinned) return@mapNotNull null
            item.taskId to start
        }.toMap()
        val fixedBlocks = activeItems.mapNotNull { item ->
            val task = tasksById[item.taskId] ?: return@mapNotNull null
            val start = item.start ?: return@mapNotNull null
            val end = item.end ?: return@mapNotNull null
            if (!item.pinned) return@mapNotNull null
            FixedBlock(task.id, start, end)
        }
        val manualOrder = activeItems.mapNotNull { item ->
            item.manualPosition?.let { position -> item.taskId to position }
        }.toMap()
        val result = planner.plan(
            PlanningSnapshot(
                now = now,
                window = PlanningWindow(
                    date = date,
                    start = plan.windowStart.atZone(plan.zoneId).toLocalTime(),
                    end = plan.windowEnd.atZone(plan.zoneId).toLocalTime(),
                    zoneId = plan.zoneId,
                ),
                tasks = allTasks.map { PlanningTask(it, manualOrder[it.id]) },
                fixedBlocks = fixedBlocks,
            ),
        )
        val revision = PlanRevision(
            id = RevisionId(idGenerator.newId()),
            planId = plan.id,
            date = date,
            zoneId = plan.zoneId,
            windowStart = plan.windowStart,
            windowEnd = plan.windowEnd,
            trigger = trigger,
            basePlanVersion = plan.version,
            inputVersion = inputVersion,
            settingsVersion = settingsVersion,
            result = result,
            state = RevisionState.PENDING,
            createdAt = now,
            edits = DraftEdits(manualOrder = manualOrder, pins = pins),
            additionalTaskIds = additional.map { it.id }.toSet(),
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
        edits.deferDates.forEach { (id, deferDate) ->
            if (!tasksById.containsKey(id)) throw PlanException(PlanException.Code.ITEM_NOT_FOUND)
            if (!deferDate.isAfter(current.date)) throw PlanException(PlanException.Code.INVALID_TRANSITION)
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
        val proposedIds = result.proposedToMove.map { it.taskId }.toSet()
        val normalizedEdits = edits.copy(
            deferDates = edits.deferDates.filterKeys { it in proposedIds },
        )
        val updated = current.copy(result = result, edits = normalizedEdits, createdAt = clock.now())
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
        if (planRepository.inputVersion() != revision.inputVersion ||
            planRepository.settingsVersion() != revision.settingsVersion
        ) {
            return AcceptResult.Stale
        }
        val now = clock.now()
        val isAdaptation = revision.trigger == RevisionTrigger.LATE_WAKEUP ||
            revision.trigger == RevisionTrigger.MANUAL_RESCHEDULE
        val existingItems = if (isAdaptation) {
            val planId = revision.planId ?: return AcceptResult.Stale
            planRepository.getItems(planId)
        } else {
            emptyList()
        }
        val terminalItems = existingItems.filter { it.outcome != PlanItemOutcome.UNMARKED }
        val existingUnmarked = existingItems
            .filter { it.outcome == PlanItemOutcome.UNMARKED }
            .associateBy { it.taskId }
        if (isAdaptation) {
            val expectedInputIds = (existingUnmarked.keys + revision.additionalTaskIds) - revision.edits.removedTaskIds
            if (revision.result.allTaskIds() != expectedInputIds) return AcceptResult.InvalidPlan
        }
        val plan = revision.toPlan()
        val items = revision.toItems(plan.id, terminalItems, existingUnmarked)
        val neededTaskIds = revision.result.allTaskIds() +
            items.map { it.taskId } +
            existingUnmarked.keys +
            revision.edits.removedTaskIds
        val currentTasks = neededTaskIds
            .mapNotNull { taskRepository.getById(it) }
            .associateBy { it.id }
        if (currentTasks.size != neededTaskIds.size) return AcceptResult.InvalidPlan
        val proposedIds = revision.result.proposedToMove.map { it.taskId }.toSet()
        if (!revision.edits.deferDates.keys.all { it in proposedIds }) return AcceptResult.InvalidPlan
        val updatedTasks = revision.result.proposedToMove.associate { placement ->
            val task = currentTasks[placement.taskId] ?: return AcceptResult.InvalidPlan
            val deferDate = revision.edits.deferDates[placement.taskId]
            if (deferDate != null && !deferDate.isAfter(revision.date)) return AcceptResult.InvalidPlan
            placement.taskId to task.copy(scheduledDate = deferDate, updatedAt = now)
        }
        val removedItemTaskIds = if (isAdaptation) {
            revision.edits.removedTaskIds.intersect(existingUnmarked.keys)
        } else {
            emptySet()
        }
        return planRepository.acceptDraft(
            revision = revision,
            plan = plan,
            items = items,
            expectedInputVersion = revision.inputVersion,
            expectedSettingsVersion = revision.settingsVersion,
            expectedNow = now,
            currentTasks = currentTasks,
            updatedTasks = updatedTasks,
            removedItemTaskIds = removedItemTaskIds,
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

    private fun PlanRevision.toItems(
        planId: PlanId,
        terminalItems: List<PlanItem>,
        existingUnmarked: Map<UUID, PlanItem>,
    ): List<PlanItem> = buildList {
        addAll(terminalItems)
        result.blocks.forEach { block ->
            val previous = existingUnmarked[block.taskId]
            add(
                PlanItem(
                    planId = planId,
                    taskId = block.taskId,
                    start = block.start,
                    end = block.end,
                    manualPosition = edits.manualOrder[block.taskId] ?: previous?.manualPosition,
                    pinned = block.pinned,
                    outcome = PlanItemOutcome.UNMARKED,
                    deferredToDate = null,
                ),
            )
        }
        result.withoutTime.forEach { placement ->
            val previous = existingUnmarked[placement.taskId]
            add(
                PlanItem(
                    planId = planId,
                    taskId = placement.taskId,
                    start = null,
                    end = null,
                    manualPosition = edits.manualOrder[placement.taskId] ?: previous?.manualPosition,
                    pinned = false,
                    outcome = PlanItemOutcome.UNMARKED,
                    deferredToDate = null,
                ),
            )
        }
        result.proposedToMove.forEach { placement ->
            val previous = existingUnmarked[placement.taskId] ?: return@forEach
            add(
                PlanItem(
                    planId = planId,
                    taskId = placement.taskId,
                    start = previous.start,
                    end = previous.end,
                    manualPosition = previous.manualPosition,
                    pinned = previous.pinned,
                    outcome = PlanItemOutcome.DEFERRED,
                    deferredToDate = edits.deferDates[placement.taskId],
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