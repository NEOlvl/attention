package dev.neolevel.attention.data

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase

object AttentionDatabaseCallback : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        insertMeta(db)
    }

    override fun onOpen(db: SupportSQLiteDatabase) {
        insertMeta(db)
    }

    private fun insertMeta(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT OR IGNORE INTO `app_meta` (`key`, `value`) VALUES ('input_version', 0)")
        db.execSQL("INSERT OR IGNORE INTO `app_meta` (`key`, `value`) VALUES ('settings_version', 0)")
    }
}