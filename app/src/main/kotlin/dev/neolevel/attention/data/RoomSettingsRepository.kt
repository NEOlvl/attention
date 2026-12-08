package dev.neolevel.attention.data

import dev.neolevel.attention.domain.settings.SettingsRepository
import dev.neolevel.attention.domain.settings.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val THEME_PREFERENCE_KEY = "themePreference"

class RoomSettingsRepository(
    private val dao: PlanDao,
) : SettingsRepository {
    override fun observeThemePreference(): Flow<ThemePreference> =
        dao.observeMeta(THEME_PREFERENCE_KEY).map(ThemePreference::fromStored)

    override suspend fun setThemePreference(preference: ThemePreference) {
        dao.upsertMeta(AppMetaEntity(THEME_PREFERENCE_KEY, preference.storedValue))
    }
}
