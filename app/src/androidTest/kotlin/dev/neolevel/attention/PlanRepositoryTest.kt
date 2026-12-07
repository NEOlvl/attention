package dev.neolevel.attention

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.neolevel.attention.data.AttentionDatabase
import dev.neolevel.attention.data.AttentionDatabaseCallback
import dev.neolevel.attention.data.RoomPlanRepository
import dev.neolevel.attention.data.RoomTaskRepository
import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.AcceptResult
import dev.neolevel.attention.domain.plan.DailyPlan
import dev.neolevel.attention.domain.plan.PlanId
import dev.neolevel.attention.domain.plan.PlanItem
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import dev.neolevel.attention.domain.plan.PlanRevision
import dev.neolevel.attention.domain.plan.RevisionId
import dev.neolevel.attention.domain.plan.RevisionState
import dev.neolevel.attention.domain.plan.RevisionTrigger
import dev.neolevel.attention.domain.planning.PlanningBlock
import dev.neolevel.attention.domain.planning.PlanningResult
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlanRepositoryTest {
    private lateinit var database: AttentionDatabase
    private lateinit var plans: RoomPlanRepository
    private lateinit var tasks: RoomTaskRepository
    private val zone = ZoneId.of("Europe/Moscow")
    private val date = LocalDate.parse("2026-12-07")
    private val now = Instant.parse("2026-12-07T05:00:00Z")
    private val windowStart = Instant.parse("2026-12-07T05:00:00Z")
    private val windowEnd = Instant.parse("2026-12-07T19:00:00Z")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AttentionDatabase::class.java)
            .addCallback(AttentionDatabaseCallback)
            .allowMainThreadQueries()
            .build()
        plans = RoomPlanRepository(database)
        tasks = RoomTaskRepository(
            database.taskDao(),
            object : dev.neolevel.attention.domain.Clock {
                override fun now(): Instant = now
            },
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun draftPersistsAndIsReplacedForSameDate() = runTest {
        val task = saveTask("Task")
        val first = revision(task)
        val second = revision(task).copy(id = RevisionId(UUID.randomUUID()))
        assertTrue(plans.saveDraft(first))
        assertTrue(plans.saveDraft(second))

        val draft = plans.getDraft(date)
        assertNotNull(draft)
        assertEquals(second.id, draft?.id)
        assertEquals(1, draft?.result?.blocks?.size)
    }

    @Test
    fun acceptIsAtomicAndIdempotent() = runTest {
        val first = saveTask("First")
        val second = saveTask("Second")
        val revision = revision(first, second)
        plans.saveDraft(revision)
        val plan = plan(revision)
        val items = items(revision, plan.id, first, second)
        val current = mapOf(first.id to first, second.id to second)

        val accepted = plans.acceptDraft(
            revision = revision,
            plan = plan,
            items = items,
            expectedInputVersion = revision.inputVersion,
            expectedSettingsVersion = revision.settingsVersion,
            expectedNow = now,
            currentTasks = current,
        )
        assertEquals(AcceptResult.Accepted, accepted)
        assertEquals(1L, plans.getPlan(date)?.version)
        assertEquals(2, plans.getItems(plan.id).size)
        assertNull(plans.getDraft(date))
        assertEquals(RevisionState.ACCEPTED, plans.getRevision(revision.id)?.state)

        val again = plans.acceptDraft(
            revision = revision,
            plan = plan,
            items = items,
            expectedInputVersion = revision.inputVersion,
            expectedSettingsVersion = revision.settingsVersion,
            expectedNow = now,
            currentTasks = current,
        )
        assertEquals(AcceptResult.AlreadyAccepted, again)
        assertEquals(2, plans.getItems(plan.id).size)
    }

    @Test
    fun acceptIsStaleAfterTaskUpdate() = runTest {
        val task = saveTask("Task")
        val revision = revision(task)
        plans.saveDraft(revision)
        tasks.save(task.copy(title = "Changed"))
        val plan = plan(revision)
        val result = plans.acceptDraft(
            revision = revision,
            plan = plan,
            items = items(revision, plan.id, task),
            expectedInputVersion = revision.inputVersion,
            expectedSettingsVersion = revision.settingsVersion,
            expectedNow = now,
            currentTasks = mapOf(task.id to task),
        )
        assertEquals(AcceptResult.Stale, result)
        assertNull(plans.getPlan(date))
        assertEquals(RevisionState.PENDING, plans.getRevision(revision.id)?.state)
    }

    @Test
    fun acceptRejectsPastNonPinnedBlock() = runTest {
        val task = saveTask("Task")
        val revision = revision(task)
        plans.saveDraft(revision)
        val plan = plan(revision)
        val result = plans.acceptDraft(
            revision = revision,
            plan = plan,
            items = items(revision, plan.id, task),
            expectedInputVersion = revision.inputVersion,
            expectedSettingsVersion = revision.settingsVersion,
            expectedNow = now.plusSeconds(3600),
            currentTasks = mapOf(task.id to task),
        )
        assertEquals(AcceptResult.InvalidPlan, result)
        assertNull(plans.getPlan(date))
    }

    @Test
    fun acceptedRevisionCannotBeReplacedByPendingDraft() = runTest {
        val task = saveTask("Task")
        val revision = revision(task)
        plans.saveDraft(revision)
        val plan = plan(revision)
        assertEquals(
            AcceptResult.Accepted,
            plans.acceptDraft(
                revision = revision,
                plan = plan,
                items = items(revision, plan.id, task),
                expectedInputVersion = revision.inputVersion,
                expectedSettingsVersion = revision.settingsVersion,
                expectedNow = now,
                currentTasks = mapOf(task.id to task),
            ),
        )

        val newDraft = revision.copy(
            id = RevisionId(UUID.randomUUID()),
            basePlanVersion = 1,
            planId = plan.id,
        )
        assertTrue(plans.saveDraft(newDraft))
        assertEquals(RevisionState.PENDING, plans.getRevision(newDraft.id)?.state)
        assertEquals(RevisionState.ACCEPTED, plans.getRevision(revision.id)?.state)

        val replaySameId = revision.copy(state = RevisionState.PENDING)
        assertTrue(!plans.saveDraft(replaySameId))
        assertEquals(RevisionState.ACCEPTED, plans.getRevision(revision.id)?.state)
        assertEquals(newDraft.id, plans.getDraft(date)?.id)
    }

    @Test
    fun applyOutcomeWritesItemAndTaskAtomicallyAndBumpsVersion() = runTest {
        val task = saveTask("Task")
        val revision = revision(task)
        plans.saveDraft(revision)
        val plan = plan(revision)
        assertEquals(
            AcceptResult.Accepted,
            plans.acceptDraft(
                revision = revision,
                plan = plan,
                items = items(revision, plan.id, task),
                expectedInputVersion = revision.inputVersion,
                expectedSettingsVersion = revision.settingsVersion,
                expectedNow = now,
                currentTasks = mapOf(task.id to task),
            ),
        )
        val versionBefore = plans.inputVersion()
        val item = plans.getItems(plan.id).single()
        val updatedItem = item.copy(outcome = PlanItemOutcome.COMPLETED)
        val updatedTask = task.copy(completedAt = now, updatedAt = now)

        val applied = plans.applyOutcome(
            planId = plan.id,
            taskId = task.id,
            expectedOutcome = PlanItemOutcome.UNMARKED,
            updatedItem = updatedItem,
            updatedTask = updatedTask,
        )

        assertTrue(applied)
        assertEquals(PlanItemOutcome.COMPLETED, plans.getItems(plan.id).single().outcome)
        assertEquals(now, tasks.getById(task.id)?.completedAt)
        assertTrue(plans.inputVersion() > versionBefore)

        val mismatched = plans.applyOutcome(
            planId = plan.id,
            taskId = task.id,
            expectedOutcome = PlanItemOutcome.UNMARKED,
            updatedItem = updatedItem,
            updatedTask = updatedTask,
        )
        assertTrue(!mismatched)
    }

    private suspend fun saveTask(title: String): Task {
        val task = Task(
            id = UUID.randomUUID(),
            title = title,
            description = "",
            durationMinutes = 60,
            dueAt = null,
            scheduledDate = null,
            priority = Priority.MEDIUM,
            createdAt = now,
            updatedAt = now,
            completedAt = null,
        )
        tasks.save(task)
        return task
    }

    private suspend fun revision(vararg tasks: Task): PlanRevision = PlanRevision(
        id = RevisionId(UUID.randomUUID()),
        planId = null,
        date = date,
        zoneId = zone,
        windowStart = windowStart,
        windowEnd = windowEnd,
        trigger = RevisionTrigger.INITIAL,
        basePlanVersion = plans.getPlan(date)?.version ?: 0L,
        inputVersion = plans.inputVersion(),
        settingsVersion = plans.settingsVersion(),
        result = PlanningResult(
            date = date,
            windowStart = windowStart,
            windowEnd = windowEnd,
            reserveMinutes = 0,
            blocks = tasks.mapIndexed { index, task ->
                PlanningBlock(
                    taskId = task.id,
                    start = windowStart.plusSeconds(index * 3600L),
                    end = windowStart.plusSeconds((index + 1) * 3600L),
                    pinned = false,
                )
            },
            withoutTime = emptyList(),
            proposedToMove = emptyList(),
            conflicts = emptyList(),
        ),
        state = RevisionState.PENDING,
        createdAt = now,
    )

    private fun plan(revision: PlanRevision): DailyPlan = DailyPlan(
        id = PlanId(UUID.randomUUID()),
        date = date,
        zoneId = zone,
        windowStart = windowStart,
        windowEnd = windowEnd,
        version = revision.basePlanVersion + 1,
        createdAt = now,
    )

    private fun items(
        revision: PlanRevision,
        planId: PlanId,
        vararg tasks: Task,
    ): List<PlanItem> = tasks.mapIndexed { index, task ->
        PlanItem(
            planId = planId,
            taskId = task.id,
            start = windowStart.plusSeconds(index * 3600L),
            end = windowStart.plusSeconds((index + 1) * 3600L),
            manualPosition = null,
            pinned = false,
            outcome = PlanItemOutcome.UNMARKED,
            deferredToDate = null,
        )
    }
}