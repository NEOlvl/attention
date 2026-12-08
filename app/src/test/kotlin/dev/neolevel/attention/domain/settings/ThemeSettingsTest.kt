package dev.neolevel.attention.domain.settings

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeSettingsTest {
    @Test
    fun `unknown or missing stored theme falls back to system`() {
        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromStored(null))
        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromStored(99))
    }

    @Test
    fun `set theme preference stores selected value`() = runTest {
        val repository = FakeSettingsRepository()
        SetThemePreference(repository)(ThemePreference.DARK)
        assertEquals(ThemePreference.DARK, repository.flow.value)
    }

    private class FakeSettingsRepository : SettingsRepository {
        val flow = MutableStateFlow(ThemePreference.SYSTEM)
        override fun observeThemePreference(): Flow<ThemePreference> = flow
        override suspend fun setThemePreference(preference: ThemePreference) {
            flow.value = preference
        }
    }
}
