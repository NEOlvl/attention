package dev.neolevel.attention.domain.plan

import dev.neolevel.attention.domain.planning.PlanningResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

@JvmInline
value class PlanId(val value: UUID)

@JvmInline
value class RevisionId(val value: UUID)

enum class PlanItemOutcome {
    UNMARKED,
    COMPLETED,
    SKIPPED,
    DEFERRED,
}

enum class RevisionTrigger {
    INITIAL,
    LATE_WAKEUP,
    MANUAL_RESCHEDULE,
}

enum class RevisionState {
    PENDING,
    ACCEPTED,
}

data class DailyPlan(
    val id: PlanId,
    val date: LocalDate,
    val zoneId: ZoneId,
    val windowStart: Instant,
    val windowEnd: Instant,
    val version: Long,
    val createdAt: Instant,
)

data class PlanItem(
    val planId: PlanId,
    val taskId: UUID,
    val start: Instant?,
    val end: Instant?,
    val manualPosition: Int?,
    val pinned: Boolean,
    val outcome: PlanItemOutcome,
    val deferredToDate: LocalDate?,
)

data class DraftEdits(
    val manualOrder: Map<UUID, Int> = emptyMap(),
    val pins: Map<UUID, Instant> = emptyMap(),
    val removedTaskIds: Set<UUID> = emptySet(),
    val deferDates: Map<UUID, LocalDate> = emptyMap(),
)

data class PlanRevision(
    val id: RevisionId,
    val planId: PlanId?,
    val date: LocalDate,
    val zoneId: ZoneId,
    val windowStart: Instant,
    val windowEnd: Instant,
    val trigger: RevisionTrigger,
    val basePlanVersion: Long,
    val inputVersion: Long,
    val settingsVersion: Long,
    val result: PlanningResult,
    val state: RevisionState,
    val createdAt: Instant,
    val edits: DraftEdits = DraftEdits(),
    val additionalTaskIds: Set<UUID> = emptySet(),
)

data class PlanDraft(
    val revision: PlanRevision,
    val plan: DailyPlan?,
    val items: List<PlanItem>,
)

fun DailyPlan.isActiveAt(now: Instant): Boolean = !windowEnd.isBefore(now)

fun RevisionId.toUuid(): UUID = value
fun PlanId.toUuid(): UUID = value
fun UUID.asPlanId(): PlanId = PlanId(this)
fun UUID.asRevisionId(): RevisionId = RevisionId(this)