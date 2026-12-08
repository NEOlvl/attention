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

    @Test
    fun `set day window stores selected window`() = runTest {
        val repository = FakeSettingsRepository()
        val window = DayWindow(9 * 60, 13 * 60 + 30)
        SetDayWindow(repository)(window)
        assertEquals(window, repository.windowFlow.value)
    }

    @Test
    fun `set time zone stores selected zone`() = runTest {
        val repository = FakeSettingsRepository()
        val zone = java.time.ZoneId.of("America/New_York")
        SetTimeZone(repository)(zone)
        assertEquals(zone, repository.zoneFlow.value)
    }

    @Test
    fun `complete onboarding stores zone window and completion together`() = runTest {
        val repository = FakeSettingsRepository()
        val zone = java.time.ZoneId.of("Europe/Berlin")
        val window = DayWindow(9 * 60, 18 * 60)

        CompleteOnboarding(repository)(zone, window)

        assertEquals(zone, repository.zoneFlow.value)
        assertEquals(window, repository.windowFlow.value)
        assertEquals(true, repository.onboardingFlow.value)
    }

    @Test
    fun `day window rejects invalid bounds`() {
        listOf(
            -1 to 60,
            0 to 1440,
            480 to 480,
            481 to 480,
        ).forEach { (start, end) ->
            org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
                DayWindow(start, end)
            }
        }
    }

    @Test
    fun `day window accepts minute precision within one day`() {
        val window = DayWindow(0, 1439)
        assertEquals(0, window.startMinuteOfDay)
        assertEquals(1439, window.endMinuteOfDay)
    }

    @Test
    fun `reset local data delegates to repository`() = runTest {
        val repository = FakeLocalDataResetRepository()

        ResetLocalData(repository)()

        assertEquals(1, repository.resetCalls)
    }

    private class FakeLocalDataResetRepository : LocalDataResetRepository {
        var resetCalls = 0

        override suspend fun resetAll() {
            resetCalls += 1
        }
    }

    private class FakeSettingsRepository : SettingsRepository {
        val flow = MutableStateFlow(ThemePreference.SYSTEM)
        val windowFlow = MutableStateFlow(DayWindow.DEFAULT)
        val zoneFlow = MutableStateFlow(java.time.ZoneId.systemDefault())
        val onboardingFlow = MutableStateFlow(false)
        override fun observeThemePreference(): Flow<ThemePreference> = flow
        override suspend fun setThemePreference(preference: ThemePreference) {
            flow.value = preference
        }
        override fun observeDayWindow(): Flow<DayWindow> = windowFlow
        override suspend fun setDayWindow(window: DayWindow) {
            windowFlow.value = window
        }
        override fun observeTimeZone(): Flow<java.time.ZoneId> = zoneFlow
        override suspend fun setTimeZone(zoneId: java.time.ZoneId) {
            zoneFlow.value = zoneId
        }
        override fun observeOnboardingCompleted(): Flow<Boolean> = onboardingFlow
        override suspend fun completeOnboarding(zoneId: java.time.ZoneId, window: DayWindow) {
            zoneFlow.value = zoneId
            windowFlow.value = window
            onboardingFlow.value = true
        }
    }
}
