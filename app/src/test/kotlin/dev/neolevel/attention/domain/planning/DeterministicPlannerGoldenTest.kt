package dev.neolevel.attention.domain.planning

import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeterministicPlannerGoldenTest {
    private val planner = DeterministicPlanner()
    private val moscow = ZoneId.of("Europe/Moscow")
    private val date = LocalDate.parse("2026-12-07")
    private val dayStart = date.atTime(8, 0).atZone(moscow).toInstant()

    @Test
    fun `empty window has no reserve and no blocks`() {
        val result = plan(
            now = "2026-12-07T19:30:00Z",
            tasks = listOf(task("Task", duration = 30)),
        )

        assertTrue(result.blocks.isEmpty())
        assertEquals(0, result.reserveMinutes)
        assertEquals(listOf("Task"), result.proposedToMove.map { titleOf(it.taskId) })
        assertEquals(PlanningReason.NO_CAPACITY, result.proposedToMove.single().reason)
    }

    @Test
    fun `unknown duration stays visible without time`() {
        val result = plan(
            now = "2026-12-07T08:00:00Z",
            tasks = listOf(task("No duration", duration = null)),
        )

        assertEquals(
            listOf(PlanningTaskPlacement(taskId("No duration"), PlanningReason.NO_DURATION)),
            result.withoutTime,
        )
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.proposedToMove.isEmpty())
    }

    @Test
    fun `priority ranking puts high near due before high then medium then low`() {
        val tasks = listOf(
            task("Low", priority = Priority.LOW, duration = 60),
            task("Medium", priority = Priority.MEDIUM, duration = 60),
            task("High", priority = Priority.HIGH, duration = 60),
            task(
                "High near due",
                priority = Priority.HIGH,
                duration = 60,
                dueAt = dayStart.plusSeconds(3 * 3600),
            ),
        )
        val result = plan(now = "2026-12-07T08:00:00Z", tasks = tasks)

        assertEquals(
            listOf("High near due", "High", "Medium", "Low"),
            result.blocks.map { titleOf(it.taskId) },
        )
        assertEquals(
            listOf("2026-12-07T08:00:00Z", "2026-12-07T09:00:00Z", "2026-12-07T10:00:00Z", "2026-12-07T11:00:00Z"),
            result.blocks.map { it.start.toString() },
        )
    }

    @Test
    fun `due missed still schedules after due with warning`() {
        val due = dayStart.plusSeconds(60 * 60)
        val result = plan(
            now = "2026-12-07T08:00:00Z",
            tasks = listOf(
                task("Earlier task", priority = Priority.HIGH, duration = 60),
                task("Due 09:00", priority = Priority.HIGH, duration = 60, dueAt = due),
            ),
        )

        val block = result.blockFor(taskId("Due 09:00"))
        requireNotNull(block)
        assertTrue(block.end.isAfter(due))
        assertEquals(listOf(PlanningReason.DUE_MISSED), block.warnings)
    }

    @Test
    fun `late wakeup uses now rounded up to minute`() {
        val result = plan(
            now = "2026-12-07T10:15:30Z",
            tasks = listOf(task("Task", duration = 60)),
        )

        val block = result.blocks.single()
        assertEquals(Instant.parse("2026-12-07T10:16:00Z"), block.start)
        assertEquals(Instant.parse("2026-12-07T11:16:00Z"), block.end)
        assertEquals(79, result.reserveMinutes)
    }

    @Test
    fun `reserve is proportional after fixed blocks`() {
        val fixed = FixedBlock(
            taskId = taskId("Fixed"),
            start = dayStart.plusSeconds(2 * 3600),
            end = dayStart.plusSeconds(3 * 3600),
        )
        val tasks = listOf(
            task("Fixed", duration = 60),
            task("Movable", duration = 30),
        )
        val result = plan(now = "2026-12-07T05:00:00Z", tasks = tasks, fixedBlocks = listOf(fixed))

        assertEquals(117, result.reserveMinutes)
        val movable = result.blockFor(taskId("Movable"))
        requireNotNull(movable)
        assertEquals(dayStart, movable.start)
        assertEquals(dayStart.plusSeconds(1800), movable.end)
    }

    @Test
    fun `pinned block keeps historical interval but only remaining occupies capacity`() {
        val fixed = FixedBlock(
            taskId = taskId("Fixed"),
            start = dayStart.plusSeconds(3600),
            end = dayStart.plusSeconds(2 * 3600),
        )
        val result = plan(
            now = "2026-12-07T06:30:00Z",
            tasks = listOf(
                task("Fixed", duration = 60),
                task("Movable", duration = 25),
            ),
            fixedBlocks = listOf(fixed),
        )

        val fixedBlock = result.blockFor(taskId("Fixed"))
        requireNotNull(fixedBlock)
        assertTrue(fixedBlock.pinned)
        assertEquals(dayStart.plusSeconds(3600), fixedBlock.start)
        assertEquals(dayStart.plusSeconds(7200), fixedBlock.end)
        val movable = result.blockFor(taskId("Movable"))
        requireNotNull(movable)
        assertFalse(movable.start.isBefore(Instant.parse("2026-12-07T07:00:00Z")))
        assertEquals(Instant.parse("2026-12-07T07:00:00Z"), movable.start)
    }

    @Test
    fun `past pinned block needs review and does not occupy time`() {
        val fixed = FixedBlock(
            taskId = taskId("Past fixed"),
            start = dayStart,
            end = dayStart.plusSeconds(3600),
        )
        val result = plan(
            now = "2026-12-07T10:15:00Z",
            tasks = listOf(task("Past fixed", duration = 60)),
            fixedBlocks = listOf(fixed),
        )

        assertTrue(result.blocks.isEmpty())
        assertEquals(
            listOf(PlanningConflict(setOf(taskId("Past fixed")), PlanningReason.PIN_NEEDS_REVIEW)),
            result.conflicts,
        )
    }

    @Test
    fun `manual order overrides ranking`() {
        val tasks = listOf(
            task("High", priority = Priority.HIGH, duration = 60, manualPosition = 2),
            task("Low", priority = Priority.LOW, duration = 60, manualPosition = 1),
        )
        val result = plan(now = "2026-12-07T08:00:00Z", tasks = tasks)

        assertEquals(listOf("Low", "High"), result.blocks.map { titleOf(it.taskId) })
    }

    @Test
    fun `no capacity proposes move without dropping task`() {
        val tasks = listOf(
            task("Too long", duration = 800),
        )
        val result = plan(now = "2026-12-07T08:00:00Z", tasks = tasks)

        assertEquals(
            listOf(PlanningTaskPlacement(taskId("Too long"), PlanningReason.NO_CAPACITY)),
            result.proposedToMove,
        )
        assertTrue(result.blocks.isEmpty())
        assertTrue(result.withoutTime.isEmpty())
    }

    @Test
    fun `same snapshot same now and same manual order are deterministic`() {
        val tasks = listOf(
            task("A", duration = 30),
            task("B", duration = 45),
            task("C", duration = null),
        )
        val first = plan(now = "2026-12-07T08:00:00Z", tasks = tasks)
        val second = plan(now = "2026-12-07T08:00:00Z", tasks = tasks.reversed())

        assertEquals(first, second)
    }

    @Test
    fun `due before now is ranked as near and not split`() {
        val result = plan(
            now = "2026-12-07T12:00:00Z",
            tasks = listOf(
                task("Overdue", priority = Priority.HIGH, duration = 120,
                    dueAt = Instant.parse("2026-12-07T07:00:00Z")),
            ),
        )

        val block = result.blocks.single()
        assertEquals(Instant.parse("2026-12-07T12:00:00Z"), block.start)
        assertEquals(Instant.parse("2026-12-07T14:00:00Z"), block.end)
        assertEquals(listOf(PlanningReason.DUE_MISSED), block.warnings)
    }

    @Test
    fun `fixed blocks occupying whole window leave no capacity or reserve`() {
        val fixed = FixedBlock(
            taskId = taskId("Fixed"),
            start = dayStart,
            end = dayStart.plusSeconds(14 * 3600),
        )
        val result = plan(
            now = "2026-12-07T08:00:00Z",
            tasks = listOf(
                task("Fixed", duration = 60),
                task("Movable", duration = 30),
            ),
            fixedBlocks = listOf(fixed),
        )

        assertEquals(0, result.reserveMinutes)
        assertEquals(listOf(taskId("Fixed")), result.blocks.map { it.taskId })
        assertEquals(
            listOf(PlanningTaskPlacement(taskId("Movable"), PlanningReason.NO_CAPACITY)),
            result.proposedToMove,
        )
    }

    @Test
    fun `overlapping fixed blocks produce conflict`() {
        val first = FixedBlock(
            taskId = taskId("Fixed"),
            start = dayStart.plusSeconds(3600),
            end = dayStart.plusSeconds(3 * 3600),
        )
        val second = FixedBlock(
            taskId = taskId("Movable"),
            start = dayStart.plusSeconds(2 * 3600),
            end = dayStart.plusSeconds(4 * 3600),
        )
        val result = plan(
            now = "2026-12-07T05:00:00Z",
            tasks = listOf(
                task("Fixed", duration = 60),
                task("Movable", duration = 60),
            ),
            fixedBlocks = listOf(first, second),
        )

        assertEquals(
            listOf(
                PlanningConflict(
                    taskIds = setOf(taskId("Fixed"), taskId("Movable")),
                    reason = PlanningReason.PIN_OVERLAP,
                ),
            ),
            result.conflicts,
        )
    }

    @Test
    fun `dst spring gap shifts nonexistent time forward`() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.parse("2026-03-29")
        val result = planner.plan(
            PlanningSnapshot(
                now = Instant.parse("2026-03-29T00:00:00Z"),
                window = PlanningWindow(
                    date = date,
                    start = LocalTime.of(2, 30),
                    end = LocalTime.of(4, 0),
                    zoneId = zone,
                ),
                tasks = listOf(task("Task", duration = 30)),
            ),
        )

        assertEquals(Instant.parse("2026-03-29T01:30:00Z"), result.windowStart)
        assertEquals(Instant.parse("2026-03-29T02:00:00Z"), result.windowEnd)
        assertEquals(30, result.reserveMinutes)
        assertTrue(result.blocks.isEmpty())
        assertEquals(
            listOf(PlanningTaskPlacement(taskId("Task"), PlanningReason.NO_CAPACITY)),
            result.proposedToMove,
        )
    }

    @Test
    fun `every selected task lands in exactly one bucket`() {
        val fixed = FixedBlock(
            taskId = taskId("Fixed"),
            start = dayStart.plusSeconds(3600),
            end = dayStart.plusSeconds(2 * 3600),
        )
        val result = plan(
            now = "2026-12-07T05:00:00Z",
            tasks = listOf(
                task("Fixed", duration = 60),
                task("No duration", duration = null),
                task("Movable", duration = 30),
                task("Too long", duration = 800),
            ),
            fixedBlocks = listOf(fixed),
        )

        val buckets = result.blocks.map { it.taskId } +
            result.withoutTime.map { it.taskId } +
            result.proposedToMove.map { it.taskId } +
            result.conflicts.flatMap { it.taskIds }
        val selected = setOf("Fixed", "No duration", "Movable", "Too long").map(::taskId).toSet()
        assertEquals(selected, buckets.toSet())
        assertEquals(selected.size, buckets.size)
    }

    @Test
    fun `blocks do not overlap and stay inside window`() {
        val fixed = FixedBlock(
            taskId = taskId("Fixed"),
            start = dayStart.plusSeconds(2 * 3600),
            end = dayStart.plusSeconds(3 * 3600),
        )
        val result = plan(
            now = "2026-12-07T05:00:00Z",
            tasks = listOf(
                task("Fixed", duration = 60),
                task("High", priority = Priority.HIGH, duration = 45),
                task("Medium", duration = 30),
                task("Low", priority = Priority.LOW, duration = 50),
                task("No duration", duration = null),
            ),
            fixedBlocks = listOf(fixed),
        )

        val ordered = result.blocks.sortedBy { it.start }
        assertEquals(result.blocks, ordered)
        ordered.zipWithNext { first, second ->
            assertFalse("${first.taskId} overlaps ${second.taskId}", first.end.isAfter(second.start))
        }
        ordered.forEach { block ->
            assertFalse(block.start.isBefore(result.windowStart))
            assertFalse(block.end.isAfter(result.windowEnd))
            assertTrue(block.start.isBefore(block.end))
        }
    }

    @Test
    fun `dst fall ambiguity uses earlier instant`() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.parse("2026-10-25")
        val result = planner.plan(
            PlanningSnapshot(
                now = Instant.parse("2026-10-24T23:00:00Z"),
                window = PlanningWindow(
                    date = date,
                    start = LocalTime.of(2, 30),
                    end = LocalTime.of(3, 30),
                    zoneId = zone,
                ),
                tasks = listOf(task("Task", duration = 30)),
            ),
        )

        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), result.windowStart)
        assertEquals(Instant.parse("2026-10-25T02:30:00Z"), result.windowEnd)
        assertEquals(Instant.parse("2026-10-25T00:30:00Z"), result.blocks.single().start)
        assertEquals(Instant.parse("2026-10-25T01:00:00Z"), result.blocks.single().end)
        assertEquals(30, result.reserveMinutes)
    }

    private fun plan(
        now: String,
        tasks: List<PlanningTask>,
        fixedBlocks: List<FixedBlock> = emptyList(),
    ): PlanningResult = planner.plan(
        PlanningSnapshot(
            now = Instant.parse(now),
            window = PlanningWindow(date, LocalTime.of(8, 0), LocalTime.of(22, 0), moscow),
            tasks = tasks,
            fixedBlocks = fixedBlocks,
        ),
    )

    private fun task(
        title: String,
        priority: Priority = Priority.MEDIUM,
        duration: Int?,
        dueAt: Instant? = null,
        manualPosition: Int? = null,
    ): PlanningTask = PlanningTask(
        task = Task(
            id = taskId(title),
            title = title,
            description = "",
            durationMinutes = duration,
            dueAt = dueAt,
            scheduledDate = null,
            priority = priority,
            createdAt = Instant.parse("2026-12-07T04:00:00Z"),
            updatedAt = Instant.parse("2026-12-07T04:00:00Z"),
            completedAt = null,
        ),
        manualPosition = manualPosition,
    )

    private fun taskId(title: String): UUID =
        UUID.nameUUIDFromBytes(title.toByteArray())

    private fun titleOf(id: UUID): String = knownTitles.getValue(id)

    private val knownTitles: Map<UUID, String>
        get() = titles.associateBy(::taskId)

    private val titles = listOf(
        "Task", "No duration", "Low", "Medium", "High", "High near due",
        "Earlier task", "Due 09:00", "Fixed", "Movable", "Past fixed",
        "Too long", "A", "B", "C", "Overdue",
    )
}