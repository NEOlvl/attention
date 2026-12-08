package dev.neolevel.attention.domain.plan

import dev.neolevel.attention.domain.planning.PlanningResult
import dev.neolevel.attention.domain.model.Task
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

interface PlanRepository {
    fun observePlan(date: LocalDate): Flow<DailyPlan?>
    fun observeItems(planId: PlanId): Flow<List<PlanItem>>
    fun observeDraft(date: LocalDate): Flow<PlanRevision?>
    suspend fun getPlan(date: LocalDate): DailyPlan?
    suspend fun getPlanById(id: PlanId): DailyPlan?
    suspend fun getItems(planId: PlanId): List<PlanItem>
    suspend fun getDraft(date: LocalDate): PlanRevision?
    suspend fun getRevision(id: RevisionId): PlanRevision?
    suspend fun activePlansOverlapping(start: Instant, end: Instant, excludeId: PlanId?): List<DailyPlan>
    suspend fun activePlanAt(instant: Instant): DailyPlan?
    suspend fun inputVersion(): Long
    suspend fun settingsVersion(): Long
    suspend fun saveDraft(revision: PlanRevision): Boolean
    suspend fun deleteDraft(id: RevisionId)
    suspend fun acceptDraft(
        revision: PlanRevision,
        plan: DailyPlan,
        items: List<PlanItem>,
        expectedInputVersion: Long,
        expectedSettingsVersion: Long,
        expectedNow: Instant,
        currentTasks: Map<java.util.UUID, Task>,
        updatedTasks: Map<java.util.UUID, Task> = emptyMap(),
        removedItemTaskIds: Set<java.util.UUID> = emptySet(),
    ): AcceptResult

    suspend fun applyOutcome(
        planId: PlanId,
        taskId: java.util.UUID,
        expectedOutcome: PlanItemOutcome,
        updatedItem: PlanItem,
        updatedTask: Task,
    ): Boolean
}

sealed interface AcceptResult {
    data object Accepted : AcceptResult
    data object AlreadyAccepted : AcceptResult
    data object Stale : AcceptResult
    data object Expired : AcceptResult
    data object InvalidPlan : AcceptResult
    data object UnresolvedConflicts : AcceptResult
}