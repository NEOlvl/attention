package dev.neolevel.attention.data

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PlanDao {
    @Query("SELECT * FROM daily_plans WHERE date = :date")
    fun observePlan(date: String): Flow<DailyPlanEntity?>

    @Query("SELECT * FROM daily_plans WHERE date = :date")
    suspend fun getPlan(date: String): DailyPlanEntity?

    @Query("SELECT * FROM daily_plans WHERE id = :id")
    suspend fun getPlanById(id: String): DailyPlanEntity?

    @Query("SELECT * FROM plan_items WHERE planId = :planId ORDER BY startEpochMillis IS NULL, startEpochMillis, taskId")
    fun observeItems(planId: String): Flow<List<PlanItemEntity>>

    @Query("SELECT * FROM plan_items WHERE planId = :planId")
    suspend fun getItems(planId: String): List<PlanItemEntity>

    @Query("SELECT * FROM plan_items WHERE planId = :planId AND taskId = :taskId")
    suspend fun getItem(planId: String, taskId: String): PlanItemEntity?

    @Query("SELECT * FROM plan_revisions WHERE date = :date AND state = 'PENDING' ORDER BY createdAtEpochMillis DESC LIMIT 1")
    fun observeDraft(date: String): Flow<PlanRevisionEntity?>

    @Query("SELECT * FROM plan_revisions WHERE date = :date AND state = 'PENDING' ORDER BY createdAtEpochMillis DESC LIMIT 1")
    suspend fun getDraft(date: String): PlanRevisionEntity?

    @Query("SELECT * FROM plan_revisions WHERE id = :id")
    suspend fun getRevision(id: String): PlanRevisionEntity?

    @Query("SELECT * FROM daily_plans WHERE windowStartEpochMillis < :end AND windowEndEpochMillis > :start")
    suspend fun getPlansOverlapping(start: Long, end: Long): List<DailyPlanEntity>

    @Query("SELECT * FROM daily_plans WHERE windowEndEpochMillis > :instant ORDER BY windowStartEpochMillis")
    suspend fun getPlansNotEnded(instant: Long): List<DailyPlanEntity>

    @Query("SELECT value FROM app_meta WHERE key = :key")
    suspend fun getMeta(key: String): Long?

    @Query("SELECT value FROM app_meta WHERE key = :key")
    fun observeMeta(key: String): Flow<Long?>

    @Query("SELECT value FROM app_settings WHERE key = :key")
    suspend fun getSetting(key: String): String?

    @Query("SELECT value FROM app_settings WHERE key = :key")
    fun observeSetting(key: String): Flow<String?>

    @Upsert
    suspend fun upsertPlan(plan: DailyPlanEntity)

    @Upsert
    suspend fun upsertItems(items: List<PlanItemEntity>)

    @Query("DELETE FROM plan_items WHERE planId = :planId AND taskId = :taskId")
    suspend fun deleteItem(planId: String, taskId: String)

    @Upsert
    suspend fun upsertRevision(revision: PlanRevisionEntity)

    @Query("DELETE FROM plan_revisions WHERE id = :id")
    suspend fun deleteRevision(id: String)

    @Query("DELETE FROM plan_revisions WHERE date = :date AND state = 'PENDING'")
    suspend fun deletePendingForDate(date: String)

    @Upsert
    suspend fun upsertMeta(meta: AppMetaEntity)

    @Query("UPDATE app_meta SET value = value + 1 WHERE `key` = :key")
    suspend fun incrementMeta(key: String): Int

    @Upsert
    suspend fun upsertSetting(setting: AppSettingEntity)

    @Query("DELETE FROM plan_revisions")
    suspend fun deleteAllRevisions()

    @Query("DELETE FROM plan_items")
    suspend fun deleteAllPlanItems()

    @Query("DELETE FROM daily_plans")
    suspend fun deleteAllPlans()

    @Query("DELETE FROM tasks")
    suspend fun deleteAllTasks()

    @Query("DELETE FROM app_meta")
    suspend fun deleteAllMeta()

    @Query("DELETE FROM app_settings")
    suspend fun deleteAllSettings()
}
