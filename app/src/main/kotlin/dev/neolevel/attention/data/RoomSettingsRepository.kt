package dev.neolevel.attention.data

import androidx.room.withTransaction
import dev.neolevel.attention.domain.settings.DayWindow
import dev.neolevel.attention.domain.settings.SettingsRepository
import dev.neolevel.attention.domain.settings.ThemePreference
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val THEME_PREFERENCE_KEY = "themePreference"
private const val DAY_WINDOW_START_KEY = "dayWindowStartMinute"
private const val DAY_WINDOW_END_KEY = "dayWindowEndMinute"
private const val TIME_ZONE_KEY = "timeZoneId"
private const val ONBOARDING_COMPLETED_KEY = "onboarding_completed"

class RoomSettingsRepository(
    private val database: AttentionDatabase,
) : SettingsRepository {
    private val dao = database.planDao()
    suspend fun currentDayWindow(): DayWindow = database.withTransaction {
        readDayWindow()
    }

    suspend fun currentTimeZone(): ZoneId = database.withTransaction {
        readTimeZone()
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
        bumpSettingsVersion()
    }

    override fun observeTimeZone(): Flow<ZoneId> =
        dao.observeSetting(TIME_ZONE_KEY).map { stored -> parseZone(stored) ?: ZoneId.systemDefault() }

    override suspend fun setTimeZone(zoneId: ZoneId) = database.withTransaction {
        val stored = dao.getSetting(TIME_ZONE_KEY)?.let(::parseZone)
        if (stored == zoneId) return@withTransaction
        dao.upsertSetting(AppSettingEntity(TIME_ZONE_KEY, zoneId.id))
        bumpSettingsVersion()
    }

    override fun observeOnboardingCompleted(): Flow<Boolean> =
        dao.observeMeta(ONBOARDING_COMPLETED_KEY).map { it == 1L }

    override suspend fun completeOnboarding(zoneId: ZoneId, window: DayWindow) = database.withTransaction {
        val storedZone = dao.getSetting(TIME_ZONE_KEY)?.let(::parseZone)
        val storedWindow = readDayWindow()
        val startStored = minuteOrNull(dao.getMeta(DAY_WINDOW_START_KEY))
        val endStored = minuteOrNull(dao.getMeta(DAY_WINDOW_END_KEY))
        val windowPersisted = startStored != null && endStored != null && startStored < endStored
        val zonePersisted = storedZone != null
        val settingsChanged = storedZone != zoneId || storedWindow != window || !zonePersisted || !windowPersisted
        if (storedZone != zoneId || !zonePersisted) {
            dao.upsertSetting(AppSettingEntity(TIME_ZONE_KEY, zoneId.id))
        }
        if (storedWindow != window || !windowPersisted) {
            dao.upsertMeta(AppMetaEntity(DAY_WINDOW_START_KEY, window.startMinuteOfDay.toLong()))
            dao.upsertMeta(AppMetaEntity(DAY_WINDOW_END_KEY, window.endMinuteOfDay.toLong()))
        }
        if (settingsChanged) bumpSettingsVersion()
        dao.upsertMeta(AppMetaEntity(ONBOARDING_COMPLETED_KEY, 1L))
    }

    private suspend fun readDayWindow(): DayWindow {
        val s = minuteOrNull(dao.getMeta(DAY_WINDOW_START_KEY)) ?: DayWindow.DEFAULT.startMinuteOfDay
        val e = minuteOrNull(dao.getMeta(DAY_WINDOW_END_KEY)) ?: DayWindow.DEFAULT.endMinuteOfDay
        return if (s < e) DayWindow(s, e) else DayWindow.DEFAULT
    }

    private suspend fun readTimeZone(): ZoneId =
        dao.getSetting(TIME_ZONE_KEY)?.let(::parseZone) ?: ZoneId.systemDefault()

    private suspend fun bumpSettingsVersion() {
        if (dao.incrementMeta(SETTINGS_VERSION_META_KEY) == 0) {
            dao.upsertMeta(AppMetaEntity(SETTINGS_VERSION_META_KEY, 1L))
        }
    }

    private fun parseZone(value: String?): ZoneId? =
        value?.let { runCatching { ZoneId.of(it) }.getOrNull() }

    private fun minuteOrNull(value: Long?): Int? =
        value?.takeIf { it in 0..1439 }?.toInt()
}
