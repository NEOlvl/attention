package dev.neolevel.attention.domain.settings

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

interface SettingsRepository {
    fun observeThemePreference(): Flow<ThemePreference>
    suspend fun setThemePreference(preference: ThemePreference)
}

class SetThemePreference(
    private val settingsRepository: SettingsRepository,
) {
    suspend operator fun invoke(preference: ThemePreference) {
        settingsRepository.setThemePreference(preference)
    }
}
