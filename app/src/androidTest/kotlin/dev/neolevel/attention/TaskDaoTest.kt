package dev.neolevel.attention

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.neolevel.attention.data.AttentionDatabase
import dev.neolevel.attention.data.AttentionDatabaseCallback
import dev.neolevel.attention.data.TaskEntity
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskDaoTest {
    private lateinit var database: AttentionDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            AttentionDatabase::class.java,
        ).addCallback(AttentionDatabaseCallback).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun crudAndInboxPersistence() = runTest {
        val dao = database.taskDao()
        val active = task("Active")
        val completed = task("Done").copy(completedAtEpochMillis = 10L)
        dao.upsert(active)
        dao.upsert(completed)

        assertEquals(active, dao.getById(active.id))
        assertEquals(listOf(active), dao.observeInbox(Long.MAX_VALUE).first())

        val changed = active.copy(title = "Changed", updatedAtEpochMillis = 20L)
        dao.upsertAndBump(changed)
        assertEquals("Changed", dao.getById(active.id)?.title)
        val bumped = dao.getMeta("input_version")
        assertNotNull(bumped)
        assertEquals(1L, bumped)

        dao.deleteAndBump(active.id)
        assertNull(dao.getById(active.id))
        assertNotNull(dao.findAnyById(completed.id))
        assertEquals(emptyList<TaskEntity>(), dao.observeInbox(Long.MAX_VALUE).first())
        assertEquals(2L, dao.getMeta("input_version"))
    }

    @Test
    fun inboxHidesUnmarkedItemsOfActivePlanButNotSkippedOrExpired() = runTest {
        val dao = database.taskDao()
        val planDao = database.planDao()
        val planned = task("Planned")
        val skipped = task("Skipped")
        val expired = task("Expired")
        val free = task("Free")
        listOf(planned, skipped, expired, free).forEach { dao.upsert(it) }
        val now = 1_000L
        val activePlan = dev.neolevel.attention.data.DailyPlanEntity(
            id = UUID.randomUUID().toString(),
            date = "2026-12-07",
            zoneId = "Europe/Moscow",
            windowStartEpochMillis = 0L,
            windowEndEpochMillis = now + 10_000L,
            version = 1,
            createdAtEpochMillis = 0L,
        )
        val expiredPlan = activePlan.copy(
            id = UUID.randomUUID().toString(),
            date = "2026-12-06",
            windowEndEpochMillis = now - 1L,
        )
        planDao.upsertPlan(activePlan)
        planDao.upsertPlan(expiredPlan)
        fun item(planId: String, taskId: String, outcome: String) = dev.neolevel.attention.data.PlanItemEntity(
            planId = planId,
            taskId = taskId,
            startEpochMillis = 0L,
            endEpochMillis = 1L,
            manualPosition = null,
            pinned = false,
            outcome = outcome,
            deferredToLocalDate = null,
        )
        planDao.upsertItems(
            listOf(
                item(activePlan.id, planned.id, "UNMARKED"),
                item(activePlan.id, skipped.id, "SKIPPED"),
                item(expiredPlan.id, expired.id, "UNMARKED"),
            ),
        )

        val inbox = dao.observeInbox(now).first().map { it.id }
        val uncompleted = dao.getUncompleted(now).map { it.id }

        assertEquals(setOf(skipped.id, expired.id, free.id), inbox.toSet())
        assertEquals(setOf(skipped.id, expired.id, free.id), uncompleted.toSet())
    }

    @Test
    fun taskSurvivesDatabaseRecreation() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "task-persistence-test.db"
        context.deleteDatabase(dbName)
        val task = task("Persisted")
        val first = Room.databaseBuilder(context, AttentionDatabase::class.java, dbName)
            .addCallback(AttentionDatabaseCallback)
            .allowMainThreadQueries()
            .build()
        var second: AttentionDatabase? = null
        try {
            first.taskDao().upsert(task)
            first.close()
            second = Room.databaseBuilder(context, AttentionDatabase::class.java, dbName)
                .addCallback(AttentionDatabaseCallback)
                .allowMainThreadQueries()
                .build()
            assertEquals(task, second.taskDao().getById(task.id))
        } finally {
            if (first.isOpen) first.close()
            second?.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun task(title: String) = TaskEntity(
        id = UUID.randomUUID().toString(),
        title = title,
        description = "",
        durationMinutes = 30,
        dueAtEpochMillis = null,
        scheduledDate = "2026-12-07",
        priority = "MEDIUM",
        createdAtEpochMillis = 1L,
        updatedAtEpochMillis = 1L,
        completedAtEpochMillis = null,
    )
}