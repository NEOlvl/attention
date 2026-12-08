package dev.neolevel.attention.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        TaskEntity::class,
        DailyPlanEntity::class,
        PlanItemEntity::class,
        PlanRevisionEntity::class,
        AppMetaEntity::class,
        AppSettingEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
abstract class AttentionDatabase : RoomDatabase() {
    abstract fun taskDao(): TaskDao
    abstract fun planDao(): PlanDao
}