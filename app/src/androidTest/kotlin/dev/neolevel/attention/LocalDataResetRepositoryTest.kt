package dev.neolevel.attention

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.neolevel.attention.data.AppMetaEntity
import dev.neolevel.attention.data.AppSettingEntity
import dev.neolevel.attention.data.AttentionDatabase
import dev.neolevel.attention.data.DailyPlanEntity
import dev.neolevel.attention.data.PlanItemEntity
import dev.neolevel.attention.data.PlanRevisionEntity
import dev.neolevel.attention.data.RoomLocalDataResetRepository
import dev.neolevel.attention.data.TaskEntity
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalDataResetRepositoryTest {
    private lateinit var database: AttentionDatabase
    private lateinit var reset: RoomLocalDataResetRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AttentionDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        reset = RoomLocalDataResetRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun failedResetRollsBackAllDeletesAndSuccessfulResetClearsEverything() = runTest {
        seedData()
        database.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_app_settings_delete
            BEFORE DELETE ON app_settings
            BEGIN
                SELECT RAISE(ABORT, 'forced reset failure');
            END
            """.trimIndent(),
        )

        var failed = false
        try {
            reset.resetAll()
        } catch (expected: Exception) {
            failed = true
        }

        assertTrue("reset should fail from injected trigger", failed)
        assertEquals(1L, countRows("tasks"))
        assertEquals(1L, countRows("daily_plans"))
        assertEquals(1L, countRows("plan_items"))
        assertEquals(1L, countRows("plan_revisions"))
        assertEquals(1L, countRows("app_settings"))
        assertEquals(7L, database.planDao().getMeta("input_version"))
        assertEquals(3L, database.planDao().getMeta("settings_version"))

        database.openHelper.writableDatabase.execSQL("DROP TRIGGER fail_app_settings_delete")
        reset.resetAll()

        assertEquals(0L, countRows("tasks"))
        assertEquals(0L, countRows("daily_plans"))
        assertEquals(0L, countRows("plan_items"))
        assertEquals(0L, countRows("plan_revisions"))
        assertEquals(0L, countRows("app_settings"))
        assertEquals(0L, database.planDao().getMeta("input_version"))
        assertEquals(0L, database.planDao().getMeta("settings_version"))
    }

    private suspend fun seedData() {
        val dao = database.planDao()
        val taskId = UUID.randomUUID().toString()
        val planId = UUID.randomUUID().toString()
        val revisionId = UUID.randomUUID().toString()
        database.taskDao().upsert(
            TaskEntity(
                id = taskId,
                title = "Задача",
                description = "",
                durationMinutes = 30,
                dueAtEpochMillis = null,
                scheduledDate = null,
                priority = "MEDIUM",
                createdAtEpochMillis = 1L,
                updatedAtEpochMillis = 1L,
                completedAtEpochMillis = null,
            ),
        )
        dao.upsertPlan(
            DailyPlanEntity(
                id = planId,
                date = "2026-01-02",
                zoneId = "Europe/Berlin",
                windowStartEpochMillis = 1_000L,
                windowEndEpochMillis = 2_000L,
                version = 1L,
                createdAtEpochMillis = 1L,
            ),
        )
        dao.upsertItems(
            listOf(
                PlanItemEntity(
                    planId = planId,
                    taskId = taskId,
                    startEpochMillis = 1_000L,
                    endEpochMillis = 1_500L,
                    manualPosition = null,
                    pinned = false,
                    outcome = "UNMARKED",
                    deferredToLocalDate = null,
                ),
            ),
        )
        dao.upsertRevision(
            PlanRevisionEntity(
                id = revisionId,
                planId = planId,
                date = "2026-01-02",
                zoneId = "Europe/Berlin",
                windowStartEpochMillis = 1_000L,
                windowEndEpochMillis = 2_000L,
                trigger = "INITIAL",
                basePlanVersion = 0L,
                inputVersion = 7L,
                settingsVersion = 3L,
                state = "ACCEPTED",
                resultJson = """
                    {
                      "date":"2026-01-02",
                      "windowStart":1000,
                      "windowEnd":2000,
                      "reserveMinutes":0,
                      "blocks":[],
                      "withoutTime":[],
                      "proposedToMove":[],
                      "conflicts":[]
                    }
                """.trimIndent(),
                createdAtEpochMillis = 1L,
            ),
        )
        dao.upsertMeta(AppMetaEntity("input_version", 7L))
        dao.upsertMeta(AppMetaEntity("settings_version", 3L))
        dao.upsertSetting(AppSettingEntity("timeZoneId", "Europe/Berlin"))
    }

    private fun countRows(table: String): Long =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }
}
