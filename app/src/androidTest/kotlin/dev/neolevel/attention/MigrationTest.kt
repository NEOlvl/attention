package dev.neolevel.attention

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.neolevel.attention.data.AttentionDatabase
import dev.neolevel.attention.data.MIGRATION_1_2
import dev.neolevel.attention.data.MIGRATION_2_3
import dev.neolevel.attention.data.MIGRATION_3_4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val dbName = "migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AttentionDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun migrate1To4PreservesTasksAndCreatesPlanTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(dbName)
        val v1 = context.openOrCreateDatabase(dbName, Context.MODE_PRIVATE, null)
        v1.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `tasks` (
                `id` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `description` TEXT NOT NULL,
                `durationMinutes` INTEGER,
                `dueAtEpochMillis` INTEGER,
                `scheduledDate` TEXT,
                `priority` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                `updatedAtEpochMillis` INTEGER NOT NULL,
                `completedAtEpochMillis` INTEGER,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        v1.execSQL(
            """
            INSERT INTO tasks (
                id, title, description, durationMinutes, dueAtEpochMillis,
                scheduledDate, priority, createdAtEpochMillis,
                updatedAtEpochMillis, completedAtEpochMillis
            ) VALUES (
                'task-1', 'Сохранённая задача', '', 30, NULL,
                NULL, 'MEDIUM', 1, 1, NULL
            )
            """.trimIndent(),
        )
        v1.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        v1.execSQL(
            "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '661877264dd20530dcadc2a5472ec98b')",
        )
        v1.version = 1
        v1.close()

        val migrated = Room.databaseBuilder(context, AttentionDatabase::class.java, dbName)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()
        try {
            migrated.openHelper.writableDatabase
            val cursor = migrated.openHelper.readableDatabase.query(
                "SELECT title FROM tasks WHERE id = 'task-1'",
                emptyArray(),
            )
            cursor.use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Сохранённая задача", c.getString(0))
            }
            listOf("daily_plans", "plan_items", "plan_revisions", "app_meta", "app_settings").forEach { table ->
                val tables = migrated.openHelper.readableDatabase.query(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='$table'",
                    emptyArray(),
                )
                tables.use { t -> assertTrue("missing $table", t.moveToFirst()) }
            }
            val meta = migrated.openHelper.readableDatabase.query(
                "SELECT value FROM app_meta WHERE key='input_version'",
                emptyArray(),
            )
            meta.use { m ->
                assertTrue(m.moveToFirst())
                assertEquals(0L, m.getLong(0))
            }
            val edits = migrated.openHelper.readableDatabase.query(
                "SELECT editsJson FROM plan_revisions LIMIT 0",
                emptyArray(),
            )
            edits.use { assertEquals(1, it.columnCount) }
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }
}