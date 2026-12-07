package dev.neolevel.attention.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface TaskDao {
    @Query(
        """
        SELECT * FROM tasks
        WHERE completedAtEpochMillis IS NULL
        AND NOT EXISTS (
            SELECT 1 FROM plan_items
            INNER JOIN daily_plans ON daily_plans.id = plan_items.planId
            WHERE plan_items.taskId = tasks.id
            AND plan_items.outcome = 'UNMARKED'
            AND daily_plans.windowEndEpochMillis > :nowEpochMillis
        )
        ORDER BY createdAtEpochMillis DESC, id ASC
        """,
    )
    fun observeInbox(nowEpochMillis: Long): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun getById(id: String): TaskEntity?

    @Upsert
    suspend fun upsert(task: TaskEntity)

    @Query("DELETE FROM tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun findAnyById(id: String): TaskEntity?

    @Query(
        """
        SELECT * FROM tasks
        WHERE completedAtEpochMillis IS NULL
        AND NOT EXISTS (
            SELECT 1 FROM plan_items
            INNER JOIN daily_plans ON daily_plans.id = plan_items.planId
            WHERE plan_items.taskId = tasks.id
            AND plan_items.outcome = 'UNMARKED'
            AND daily_plans.windowEndEpochMillis > :nowEpochMillis
        )
        ORDER BY createdAtEpochMillis DESC, id ASC
        """,
    )
    suspend fun getUncompleted(nowEpochMillis: Long): List<TaskEntity>

    @Query("UPDATE app_meta SET value = value + 1 WHERE key = 'input_version'")
    suspend fun bumpInputVersion()

    @Query("SELECT value FROM app_meta WHERE key = :key")
    suspend fun getMeta(key: String): Long?

    @androidx.room.Transaction
    suspend fun upsertAndBump(task: TaskEntity) {
        upsert(task)
        bumpInputVersion()
    }

    @androidx.room.Transaction
    suspend fun deleteAndBump(id: String) {
        deleteById(id)
        bumpInputVersion()
    }
}