package dev.neolevel.attention.data

import androidx.room.withTransaction
import dev.neolevel.attention.domain.settings.DayWindow
import dev.neolevel.attention.domain.settings.SettingsRepository
import dev.neolevel.attention.domain.settings.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val THEME_PREFERENCE_KEY = "themePreference"
private const val DAY_WINDOW_START_KEY = "dayWindowStartMinute"
private const val DAY_WINDOW_END_KEY = "dayWindowEndMinute"

class RoomSettingsRepository(
    private val database: AttentionDatabase,
) : SettingsRepository {
    private val dao = database.planDao()
    suspend fun currentDayWindow(): DayWindow = database.withTransaction {
        readDayWindow()
    }
    override fun observeThemePreference(): Flow<ThemePreference> =
        dao.observeMeta(THEME_PREFERENCE_KEY).map(ThemePreference::fromStored)

    override suspend fun setThemePreference(preference: ThemePreference) {
        dao.upsertMeta(AppMetaEntity(THEME_PREFERENCE_KEY, preference.storedValue))
    }

    override fun observeDayWindow(): Flow<DayWindow> =
        kotlinx.coroutines.flow.combine(
            dao.observeMeta(DAY_WINDOW_START_KEY),
            dao.observeMeta(DAY_WINDOW_END_KEY),
        ) { start, end ->
            val s = minuteOrNull(start) ?: DayWindow.DEFAULT.startMinuteOfDay
            val e = minuteOrNull(end) ?: DayWindow.DEFAULT.endMinuteOfDay
            if (s < e) DayWindow(s, e) else DayWindow.DEFAULT
        }

    override suspend fun setDayWindow(window: DayWindow) = database.withTransaction {
        if (readDayWindow() == window) return@withTransaction
        dao.upsertMeta(AppMetaEntity(DAY_WINDOW_START_KEY, window.startMinuteOfDay.toLong()))
        dao.upsertMeta(AppMetaEntity(DAY_WINDOW_END_KEY, window.endMinuteOfDay.toLong()))
        dao.upsertMeta(AppMetaEntity(SETTINGS_VERSION_META_KEY, (dao.getMeta(SETTINGS_VERSION_META_KEY) ?: 0L) + 1))
    }

    private suspend fun readDayWindow(): DayWindow {
        val s = minuteOrNull(dao.getMeta(DAY_WINDOW_START_KEY)) ?: DayWindow.DEFAULT.startMinuteOfDay
        val e = minuteOrNull(dao.getMeta(DAY_WINDOW_END_KEY)) ?: DayWindow.DEFAULT.endMinuteOfDay
        return if (s < e) DayWindow(s, e) else DayWindow.DEFAULT
    }

    private fun minuteOrNull(value: Long?): Int? =
        value?.takeIf { it in 0..1439 }?.toInt()
}
