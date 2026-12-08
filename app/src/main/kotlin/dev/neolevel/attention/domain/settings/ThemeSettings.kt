package dev.neolevel.attention.domain.settings

import java.time.ZoneId
import kotlinx.coroutines.flow.Flow

enum class ThemePreference(val storedValue: Long) {
    SYSTEM(0),
    LIGHT(1),
    DARK(2),
    ;

    companion object {
        fun fromStored(value: Long?): ThemePreference = entries.firstOrNull { it.storedValue == value } ?: SYSTEM
    }
}

data class DayWindow(val startMinuteOfDay: Int, val endMinuteOfDay: Int) {
    init {
        require(startMinuteOfDay in 0..1439 && endMinuteOfDay in 0..1439 && startMinuteOfDay < endMinuteOfDay)
    }

    companion object {
        val DEFAULT = DayWindow(8 * 60, 22 * 60)
    }
}

interface SettingsRepository {
    fun observeThemePreference(): Flow<ThemePreference>
    suspend fun setThemePreference(preference: ThemePreference)
    fun observeDayWindow(): Flow<DayWindow>
    suspend fun setDayWindow(window: DayWindow)
    fun observeTimeZone(): Flow<ZoneId>
    suspend fun setTimeZone(zoneId: ZoneId)
    fun observeOnboardingCompleted(): Flow<Boolean>
    suspend fun completeOnboarding(zoneId: ZoneId, window: DayWindow)
}

class SetThemePreference(
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(preference: ThemePreference) {
        settingsRepository.setThemePreference(preference)
    }
}

class SetDayWindow(
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(window: DayWindow) {
        settingsRepository.setDayWindow(window)
    }
}

class SetTimeZone(
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(zoneId: ZoneId) {
        settingsRepository.setTimeZone(zoneId)
    }
}


interface LocalDataResetRepository {
    suspend fun resetAll()
}

class ResetLocalData(
    private val repository: LocalDataResetRepository,
) {
    suspend operator fun invoke() = repository.resetAll()
}

class CompleteOnboarding(
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(zoneId: ZoneId, window: DayWindow) {
        settingsRepository.completeOnboarding(zoneId, window)
    }
}
