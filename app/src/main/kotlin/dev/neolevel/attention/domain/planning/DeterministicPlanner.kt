package dev.neolevel.attention.domain.planning

import dev.neolevel.attention.domain.model.Priority
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

class DeterministicPlanner {
    fun plan(snapshot: PlanningSnapshot): PlanningResult {
        val windowStart = snapshot.window.date.atTime(snapshot.window.start)
            .atZone(snapshot.window.zoneId).toInstant()
        val windowEnd = snapshot.window.date.atTime(snapshot.window.end)
            .atZone(snapshot.window.zoneId).toInstant()
        val lowerBound = maxOf(windowStart, roundUpToMinute(snapshot.now))
        val windowIsOpen = windowStart.isBefore(windowEnd)

        val fixed = resolveFixedBlocks(
            fixedBlocks = snapshot.fixedBlocks,
            windowStart = windowStart,
            windowEnd = windowEnd,
            lowerBound = lowerBound,
            windowIsOpen = windowIsOpen,
        )
        val fixedTaskIds = snapshot.fixedBlocks.map { it.taskId }.toSet()
        val rankable = snapshot.tasks
            .filter { !it.task.isCompleted && it.task.id !in fixedTaskIds }

        val freeIntervals = if (windowIsOpen) {
            subtractIntervals(
                start = lowerBound,
                end = windowEnd,
                occupied = fixed.occupancy,
            ).toMutableList()
        } else {
            mutableListOf()
        }
        val freeMinutes = freeIntervals.sumOf { it.durationMinutes() }
        val reserveMinutes = reserveFor(freeMinutes)
        val schedulableMinutes = freeMinutes - reserveMinutes

        val scheduled = mutableListOf<PlanningBlock>()
        val withoutTime = mutableListOf<PlanningTaskPlacement>()
        val proposedToMove = mutableListOf<PlanningTaskPlacement>()
        var usedMinutes = 0L

        for (planningTask in orderTasks(rankable, windowEnd)) {
            val task = planningTask.task
            val duration = task.durationMinutes
            if (duration == null) {
                withoutTime += PlanningTaskPlacement(task.id, PlanningReason.NO_DURATION)
                continue
            }
            if (usedMinutes + duration > schedulableMinutes) {
                proposedToMove += PlanningTaskPlacement(task.id, PlanningReason.NO_CAPACITY)
                continue
            }
            val placement = findPlacement(
                freeIntervals = freeIntervals,
                durationMinutes = duration,
                dueAt = task.dueAt,
                now = snapshot.now,
            )
            if (placement == null) {
                proposedToMove += PlanningTaskPlacement(task.id, PlanningReason.NO_CAPACITY)
                continue
            }
            val warnings = if (task.dueAt != null && placement.end.isAfter(task.dueAt)) {
                listOf(PlanningReason.DUE_MISSED)
            } else {
                emptyList()
            }
            scheduled += PlanningBlock(
                taskId = task.id,
                start = placement.start,
                end = placement.end,
                pinned = false,
                warnings = warnings,
            )
            val interval = freeIntervals[placement.index]
            val remaining = mutableListOf<Interval>()
            if (interval.start.isBefore(placement.start)) {
                remaining += Interval(interval.start, placement.start)
            }
            if (placement.end.isBefore(interval.end)) {
                remaining += Interval(placement.end, interval.end)
            }
            freeIntervals.removeAt(placement.index)
            freeIntervals.addAll(placement.index, remaining)
            usedMinutes += duration
        }

        return PlanningResult(
            date = snapshot.window.date,
            windowStart = windowStart,
            windowEnd = windowEnd,
            reserveMinutes = reserveMinutes,
            blocks = (fixed.blocks + scheduled).sortedWith(
                compareBy<PlanningBlock> { it.start }.thenBy { it.taskId },
            ),
            withoutTime = withoutTime,
            proposedToMove = proposedToMove,
            conflicts = fixed.conflicts.distinct(),
        )
    }

    private fun resolveFixedBlocks(
        fixedBlocks: List<FixedBlock>,
        windowStart: Instant,
        windowEnd: Instant,
        lowerBound: Instant,
        windowIsOpen: Boolean,
    ): FixedResolution {
        val blocks = mutableListOf<PlanningBlock>()
        val occupancy = mutableListOf<Interval>()
        val conflicts = mutableListOf<PlanningConflict>()
        val conflictedTaskIds = mutableSetOf<UUID>()

        fixedBlocks.groupBy { it.taskId }.forEach { (taskId, taskBlocks) ->
            if (taskBlocks.size > 1) {
                conflicts += PlanningConflict(setOf(taskId), PlanningReason.PIN_NEEDS_REVIEW)
                conflictedTaskIds += taskId
            }
        }

        val valid = fixedBlocks.filter { block ->
            val invalid =
                !windowIsOpen ||
                    !block.start.isBefore(block.end) ||
                    block.start.isBefore(windowStart) ||
                    block.end.isAfter(windowEnd) ||
                    !block.end.isAfter(lowerBound)
            if (invalid) {
                conflicts += PlanningConflict(setOf(block.taskId), PlanningReason.PIN_NEEDS_REVIEW)
                conflictedTaskIds += block.taskId
                false
            } else {
                true
            }
        }

        for (i in valid.indices) {
            for (j in i + 1 until valid.size) {
                val first = valid[i]
                val second = valid[j]
                if (first.start.isBefore(second.end) && second.start.isBefore(first.end)) {
                    conflicts += PlanningConflict(
                        taskIds = setOf(first.taskId, second.taskId),
                        reason = PlanningReason.PIN_OVERLAP,
                    )
                    conflictedTaskIds += first.taskId
                    conflictedTaskIds += second.taskId
                }
            }
        }

        valid.forEach { block ->
            val remainingStart = maxOf(block.start, lowerBound)
            occupancy += Interval(remainingStart, block.end)
            if (block.taskId !in conflictedTaskIds) {
                blocks += PlanningBlock(
                    taskId = block.taskId,
                    start = block.start,
                    end = block.end,
                    pinned = true,
                )
            }
        }

        return FixedResolution(blocks, occupancy, conflicts)
    }

    private fun orderTasks(tasks: List<PlanningTask>, windowEnd: Instant): List<PlanningTask> {
        val manualOrder = tasks.any { it.manualPosition != null }
        return tasks.sortedWith(
            Comparator { first, second ->
                if (manualOrder) {
                    val byManual = nullableIntCompare(first.manualPosition, second.manualPosition)
                    if (byManual != 0) return@Comparator byManual
                }
                val byRank = rank(first, windowEnd).compareTo(rank(second, windowEnd))
                if (byRank != 0) return@Comparator byRank
                val byDue = compareDue(first.task.dueAt, second.task.dueAt)
                if (byDue != 0) return@Comparator byDue
                val byPosition = nullableIntCompare(first.manualPosition, second.manualPosition)
                if (byPosition != 0) return@Comparator byPosition
                val byCreated = first.task.createdAt.compareTo(second.task.createdAt)
                if (byCreated != 0) return@Comparator byCreated
                first.task.id.compareTo(second.task.id)
            },
        )
    }

    private fun rank(planningTask: PlanningTask, windowEnd: Instant): Int {
        val task = planningTask.task
        val dueIsNear = task.dueAt != null && !task.dueAt.isAfter(windowEnd)
        return when (task.priority) {
            Priority.HIGH -> if (dueIsNear) 0 else 1
            Priority.MEDIUM -> if (dueIsNear) 2 else 3
            Priority.LOW -> 4
        }
    }

    private fun findPlacement(
        freeIntervals: List<Interval>,
        durationMinutes: Int,
        dueAt: Instant?,
        now: Instant,
    ): Placement? {
        val duration = Duration.ofMinutes(durationMinutes.toLong())
        var firstFit: Placement? = null
        for (index in freeIntervals.indices) {
            val interval = freeIntervals[index]
            val end = interval.start.plus(duration)
            if (end.isAfter(interval.end)) continue
            if (firstFit == null) {
                firstFit = Placement(index, interval.start, end)
            }
            if (dueAt == null || !dueAt.isAfter(now) || !end.isAfter(dueAt)) {
                return Placement(index, interval.start, end)
            }
        }
        return firstFit
    }

    private fun subtractIntervals(
        start: Instant,
        end: Instant,
        occupied: List<Interval>,
    ): List<Interval> {
        if (!start.isBefore(end)) return emptyList()
        val result = mutableListOf<Interval>()
        var cursor = start
        occupied.map { Interval(maxOf(it.start, start), minOf(it.end, end)) }
            .filter { it.start.isBefore(it.end) }
            .sortedBy { it.start }
            .forEach { interval ->
                if (cursor.isBefore(interval.start)) {
                    result += Interval(cursor, minOf(interval.start, end))
                }
                if (cursor.isBefore(interval.end)) {
                    cursor = interval.end
                }
            }
        if (cursor.isBefore(end)) result += Interval(cursor, end)
        return result
    }

    private fun reserveFor(freeMinutes: Long): Long {
        if (freeMinutes <= 0) return 0
        val proportional = (freeMinutes * 15 + 99) / 100
        return minOf(freeMinutes, maxOf(30L, proportional))
    }

    private fun roundUpToMinute(instant: Instant): Instant {
        val truncated = instant.truncatedTo(ChronoUnit.MINUTES)
        return if (truncated == instant) instant else truncated.plus(1, ChronoUnit.MINUTES)
    }

    private fun compareDue(first: Instant?, second: Instant?): Int = when {
        first == null && second == null -> 0
        first == null -> 1
        second == null -> -1
        else -> first.compareTo(second)
    }

    private fun nullableIntCompare(first: Int?, second: Int?): Int = when {
        first == null && second == null -> 0
        first == null -> 1
        second == null -> -1
        else -> first.compareTo(second)
    }

    private fun minOf(first: Instant, second: Instant): Instant =
        if (first.isBefore(second)) first else second

    private fun maxOf(first: Instant, second: Instant): Instant =
        if (first.isAfter(second)) first else second

    private data class Interval(val start: Instant, val end: Instant) {
        fun durationMinutes(): Long = Duration.between(start, end).toMinutes()
    }

    private data class Placement(val index: Int, val start: Instant, val end: Instant)

    private data class FixedResolution(
        val blocks: List<PlanningBlock>,
        val occupancy: List<Interval>,
        val conflicts: List<PlanningConflict>,
    )
}