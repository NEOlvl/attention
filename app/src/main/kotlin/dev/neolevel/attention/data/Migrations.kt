package dev.neolevel.attention.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `daily_plans` (
                `id` TEXT NOT NULL,
                `date` TEXT NOT NULL,
                `zoneId` TEXT NOT NULL,
                `windowStartEpochMillis` INTEGER NOT NULL,
                `windowEndEpochMillis` INTEGER NOT NULL,
                `version` INTEGER NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_plans_date` ON `daily_plans` (`date`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `plan_items` (
                `planId` TEXT NOT NULL,
                `taskId` TEXT NOT NULL,
                `startEpochMillis` INTEGER,
                `endEpochMillis` INTEGER,
                `manualPosition` INTEGER,
                `pinned` INTEGER NOT NULL,
                `outcome` TEXT NOT NULL,
                `deferredToLocalDate` TEXT,
                PRIMARY KEY(`planId`, `taskId`),
                FOREIGN KEY(`planId`) REFERENCES `daily_plans`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(`taskId`) REFERENCES `tasks`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_plan_items_taskId` ON `plan_items` (`taskId`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `plan_revisions` (
                `id` TEXT NOT NULL,
                `planId` TEXT,
                `date` TEXT NOT NULL,
                `zoneId` TEXT NOT NULL,
                `windowStartEpochMillis` INTEGER NOT NULL,
                `windowEndEpochMillis` INTEGER NOT NULL,
                `trigger` TEXT NOT NULL,
                `basePlanVersion` INTEGER NOT NULL,
                `inputVersion` INTEGER NOT NULL,
                `settingsVersion` INTEGER NOT NULL,
                `state` TEXT NOT NULL,
                `resultJson` TEXT NOT NULL,
                `createdAtEpochMillis` INTEGER NOT NULL,
                PRIMARY KEY(`id`)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `app_meta` (
                `key` TEXT NOT NULL,
                `value` INTEGER NOT NULL,
                PRIMARY KEY(`key`)
            )
            """.trimIndent(),
        )
        db.execSQL("INSERT OR IGNORE INTO `app_meta` (`key`, `value`) VALUES ('input_version', 0)")
        db.execSQL("INSERT OR IGNORE INTO `app_meta` (`key`, `value`) VALUES ('settings_version', 0)")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `plan_revisions` ADD COLUMN `editsJson` TEXT NOT NULL DEFAULT '{}'")
    }
}
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `app_settings` (
                `key` TEXT NOT NULL,
                `value` TEXT NOT NULL,
                PRIMARY KEY(`key`)
            )
            """.trimIndent(),
        )
    }
}
