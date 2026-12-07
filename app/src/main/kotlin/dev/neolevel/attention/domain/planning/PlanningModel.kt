package dev.neolevel.attention.domain.planning

import dev.neolevel.attention.domain.model.Task
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

data class PlanningWindow(
    val date: LocalDate,
    val start: LocalTime,
    val end: LocalTime,
    val zoneId: ZoneId,
)

data class PlanningTask(
    val task: Task,
    val manualPosition: Int? = null,
)

data class FixedBlock(
    val taskId: UUID,
    val start: Instant,
    val end: Instant,
)

enum class PlanningReason {
    NO_DURATION,
    NO_CAPACITY,
    DUE_MISSED,
    PIN_NEEDS_REVIEW,
    PIN_OVERLAP,
}

data class PlanningBlock(
    val taskId: UUID,
    val start: Instant,
    val end: Instant,
    val pinned: Boolean,
    val warnings: List<PlanningReason> = emptyList(),
)

data class PlanningTaskPlacement(
    val taskId: UUID,
    val reason: PlanningReason,
)

data class PlanningConflict(
    val taskIds: Set<UUID>,
    val reason: PlanningReason,
)

data class PlanningResult(
    val date: LocalDate,
    val windowStart: Instant,
    val windowEnd: Instant,
    val reserveMinutes: Long,
    val blocks: List<PlanningBlock>,
    val withoutTime: List<PlanningTaskPlacement>,
    val proposedToMove: List<PlanningTaskPlacement>,
    val conflicts: List<PlanningConflict>,
) {
    fun blockFor(taskId: UUID): PlanningBlock? = blocks.firstOrNull { it.taskId == taskId }
}

data class PlanningSnapshot(
    val now: Instant,
    val window: PlanningWindow,
    val tasks: List<PlanningTask>,
    val fixedBlocks: List<FixedBlock> = emptyList(),
)