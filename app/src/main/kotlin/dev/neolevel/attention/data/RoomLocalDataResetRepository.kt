package dev.neolevel.attention.data

import androidx.room.withTransaction
import dev.neolevel.attention.domain.settings.LocalDataResetRepository

class RoomLocalDataResetRepository(
    private val database: AttentionDatabase,
) : LocalDataResetRepository {
    override suspend fun resetAll() = database.withTransaction {
        val dao = database.planDao()
        dao.deleteAllRevisions()
        dao.deleteAllPlanItems()
        dao.deleteAllPlans()
        dao.deleteAllTasks()
        dao.deleteAllSettings()
        dao.deleteAllMeta()
        dao.upsertMeta(AppMetaEntity(INPUT_VERSION_META_KEY, 0L))
        dao.upsertMeta(AppMetaEntity(SETTINGS_VERSION_META_KEY, 0L))
    }
}
