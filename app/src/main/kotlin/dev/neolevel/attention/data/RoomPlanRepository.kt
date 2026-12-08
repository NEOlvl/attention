package dev.neolevel.attention.data

import androidx.room.withTransaction
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.AcceptResult
import dev.neolevel.attention.domain.plan.DailyPlan
import dev.neolevel.attention.domain.plan.PlanId
import dev.neolevel.attention.domain.plan.PlanItem
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import dev.neolevel.attention.domain.plan.PlanRepository
import dev.neolevel.attention.domain.plan.PlanRevision
import dev.neolevel.attention.domain.plan.RevisionId
import dev.neolevel.attention.domain.plan.RevisionState
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal const val SETTINGS_VERSION_META_KEY = "settings_version"

class RoomPlanRepository(
    private val database: AttentionDatabase,
) : PlanRepository {
    private val dao: PlanDao = database.planDao()

    override fun observePlan(date: LocalDate): Flow<DailyPlan?> =
        dao.observePlan(date.toString()).map { it?.toDomain() }

    override fun observeItems(planId: PlanId): Flow<List<PlanItem>> =
        dao.observeItems(planId.value.toString()).map { items -> items.map(PlanItemEntity::toDomain) }

    override fun observeDraft(date: LocalDate): Flow<PlanRevision?> =
        dao.observeDraft(date.toString()).map { it?.toDomain() }

    override suspend fun getPlan(date: LocalDate): DailyPlan? = dao.getPlan(date.toString())?.toDomain()

    override suspend fun getPlanById(id: PlanId): DailyPlan? = dao.getPlanById(id.value.toString())?.toDomain()

    override suspend fun getItems(planId: PlanId): List<PlanItem> =
        dao.getItems(planId.value.toString()).map(PlanItemEntity::toDomain)

    override suspend fun getDraft(date: LocalDate): PlanRevision? =
        dao.getDraft(date.toString())?.toDomain()

    override suspend fun getRevision(id: RevisionId): PlanRevision? =
        dao.getRevision(id.value.toString())?.toDomain()

    override suspend fun activePlansOverlapping(
        start: Instant,
        end: Instant,
        excludeId: PlanId?,
    ): List<DailyPlan> =
        dao.getPlansOverlapping(start.toEpochMilli(), end.toEpochMilli())
            .filter { it.id != excludeId?.value?.toString() }
            .map(DailyPlanEntity::toDomain)
            .filter { it.windowEnd.isAfter(start) }

    override suspend fun activePlanAt(instant: Instant): DailyPlan? =
        dao.getPlansNotEnded(instant.toEpochMilli())
            .map(DailyPlanEntity::toDomain)
            .firstOrNull { plan -> instant.atZone(plan.zoneId).toLocalDate() == plan.date }

    override suspend fun inputVersion(): Long = dao.getMeta(INPUT_VERSION) ?: 0L

    override suspend fun settingsVersion(): Long = dao.getMeta(SETTINGS_VERSION_META_KEY) ?: 0L

    override suspend fun saveDraft(revision: PlanRevision): Boolean = database.withTransaction {
        if (revision.state != RevisionState.PENDING) return@withTransaction false
        val existing = dao.getRevision(revision.id.value.toString())
        if (existing != null && existing.state == RevisionState.ACCEPTED.name) {
            return@withTransaction false
        }
        dao.deletePendingForDate(revision.date.toString())
        dao.upsertRevision(revision.toEntity())
        true
    }

    override suspend fun deleteDraft(id: RevisionId) {
        dao.deleteRevision(id.value.toString())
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
    ): AcceptResult = database.withTransaction {
        val stored = dao.getRevision(revision.id.value.toString())?.toDomain()
            ?: return@withTransaction AcceptResult.Stale
        if (stored.state == RevisionState.ACCEPTED) return@withTransaction AcceptResult.AlreadyAccepted
        if (stored.state != RevisionState.PENDING) return@withTransaction AcceptResult.Stale
        if (stored.id != revision.id || stored.date != revision.date) return@withTransaction AcceptResult.Stale
        if (stored.inputVersion != expectedInputVersion) return@withTransaction AcceptResult.Stale
        if (stored.settingsVersion != expectedSettingsVersion) return@withTransaction AcceptResult.Stale
        if ((dao.getMeta(INPUT_VERSION) ?: 0L) != stored.inputVersion) return@withTransaction AcceptResult.Stale
        if ((dao.getMeta(SETTINGS_VERSION_META_KEY) ?: 0L) != stored.settingsVersion) {
            return@withTransaction AcceptResult.Stale
        }
        if (!plan.windowStart.isBefore(plan.windowEnd)) return@withTransaction AcceptResult.InvalidPlan
        if (!expectedNow.isBefore(plan.windowEnd)) return@withTransaction AcceptResult.Expired

        val currentPlan = dao.getPlan(plan.date.toString())?.toDomain()
        val baseVersion = currentPlan?.version ?: 0L
        if (baseVersion != stored.basePlanVersion) return@withTransaction AcceptResult.Stale
        if (currentPlan != null && currentPlan.id != plan.id) return@withTransaction AcceptResult.Stale
        if (stored.planId != null && stored.planId != plan.id) return@withTransaction AcceptResult.Stale
        if (plan.version != baseVersion + 1) return@withTransaction AcceptResult.Stale

        val overlaps = dao.getPlansOverlapping(
            plan.windowStart.toEpochMilli(),
            plan.windowEnd.toEpochMilli(),
        ).filter { it.id != plan.id.value.toString() && it.windowEndEpochMillis > expectedNow.toEpochMilli() }
        if (overlaps.isNotEmpty()) return@withTransaction AcceptResult.InvalidPlan

        val validation = validateItems(items, plan, expectedNow, currentTasks)
        if (!validation) return@withTransaction AcceptResult.InvalidPlan
        if (updatedTasks.keys.any { it !in currentTasks }) return@withTransaction AcceptResult.InvalidPlan
        if (removedItemTaskIds.any { removedId -> items.any { it.taskId == removedId } }) {
            return@withTransaction AcceptResult.InvalidPlan
        }
        val proposedIds = revision.result.proposedToMove.map { it.taskId }.toSet()
        if (!revision.edits.deferDates.keys.all { it in proposedIds }) {
            return@withTransaction AcceptResult.InvalidPlan
        }
        if (updatedTasks.keys.any { it !in proposedIds }) return@withTransaction AcceptResult.InvalidPlan
        proposedIds.forEach { taskId ->
            val expectedDate = revision.edits.deferDates[taskId]
            if (expectedDate != null && !expectedDate.isAfter(plan.date)) {
                return@withTransaction AcceptResult.InvalidPlan
            }
            val updatedTask = updatedTasks[taskId] ?: return@withTransaction AcceptResult.InvalidPlan
            if (updatedTask.scheduledDate != expectedDate) return@withTransaction AcceptResult.InvalidPlan
            items.firstOrNull { it.taskId == taskId }?.let { item ->
                if (item.outcome != PlanItemOutcome.DEFERRED || item.deferredToDate != expectedDate) {
                    return@withTransaction AcceptResult.InvalidPlan
                }
            }
        }
        if (items.any {
                it.outcome == PlanItemOutcome.DEFERRED &&
                    it.deferredToDate != null &&
                    !requireNotNull(it.deferredToDate).isAfter(plan.date)
            }
        ) {
            return@withTransaction AcceptResult.InvalidPlan
        }

        dao.upsertPlan(plan.toEntity())
        removedItemTaskIds.forEach { taskId ->
            dao.deleteItem(plan.id.value.toString(), taskId.toString())
        }
        dao.upsertItems(items.map(PlanItem::toEntity))
        if (updatedTasks.isNotEmpty()) {
            updatedTasks.values.forEach { database.taskDao().upsert(it.toEntity()) }
            database.taskDao().bumpInputVersion()
        }
        dao.deletePendingForDate(plan.date.toString())
        dao.upsertRevision(stored.copy(state = RevisionState.ACCEPTED).toEntity())
        AcceptResult.Accepted
    }

    override suspend fun applyOutcome(
        planId: PlanId,
        taskId: UUID,
        expectedOutcome: PlanItemOutcome,
        updatedItem: PlanItem,
        updatedTask: Task,
    ): Boolean = database.withTransaction {
        val stored = dao.getItem(planId.value.toString(), taskId.toString())
            ?: return@withTransaction false
        if (stored.outcome != expectedOutcome.name) return@withTransaction false
        dao.upsertItems(listOf(updatedItem.toEntity()))
        database.taskDao().upsert(updatedTask.toEntity())
        database.taskDao().bumpInputVersion()
        true
    }

    private fun validateItems(
        items: List<PlanItem>,
        plan: DailyPlan,
        now: Instant,
        currentTasks: Map<UUID, Task>,
    ): Boolean {
        if (items.map { it.taskId }.toSet().size != items.size) return false
        if (items.any { it.planId != plan.id }) return false
        if (items.any { it.outcome != PlanItemOutcome.DEFERRED && it.deferredToDate != null }) return false
        val lowerBound = maxOf(plan.windowStart, roundUpToMinute(now))
        val timedItems = items.filter { it.start != null || it.end != null }
        if (timedItems.any { it.start == null || it.end == null || !it.start.isBefore(it.end) }) return false
        timedItems.forEach { item ->
            val start = requireNotNull(item.start)
            val end = requireNotNull(item.end)
            if (start.isBefore(plan.windowStart) || end.isAfter(plan.windowEnd)) return false
            val task = currentTasks[item.taskId] ?: return false
            if (item.outcome == PlanItemOutcome.UNMARKED) {
                if (!item.pinned && start.isBefore(lowerBound)) return false
                if (task.completedAt != null) return false
            }
        }
        val executableBlocks = timedItems
            .filter { it.outcome == PlanItemOutcome.UNMARKED }
            .sortedBy { it.start }
        executableBlocks.zipWithNext { first, second ->
            if (requireNotNull(first.end).isAfter(requireNotNull(second.start))) return false
        }
        items.filter { it.start == null && it.end == null }.forEach { item ->
            val task = currentTasks[item.taskId] ?: return false
            if (item.outcome == PlanItemOutcome.UNMARKED && task.completedAt != null) return false
        }
        return true
    }

    private fun roundUpToMinute(instant: Instant): Instant {
        val truncated = instant.truncatedTo(ChronoUnit.MINUTES)
        return if (truncated == instant) instant else truncated.plus(1, ChronoUnit.MINUTES)
    }

    private fun maxOf(first: Instant, second: Instant): Instant =
        if (first.isAfter(second)) first else second

    private companion object {
        const val INPUT_VERSION = "input_version"
    }
}