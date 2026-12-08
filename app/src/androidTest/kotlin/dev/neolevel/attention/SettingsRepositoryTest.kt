package dev.neolevel.attention

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.neolevel.attention.data.AttentionDatabase
import dev.neolevel.attention.data.RoomSettingsRepository
import dev.neolevel.attention.domain.settings.DayWindow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsRepositoryTest {
    private lateinit var database: AttentionDatabase
    private lateinit var settings: RoomSettingsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AttentionDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = RoomSettingsRepository(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun dayWindowDefaultsPersistsAndBumpsPlannerSettingsVersion() = runTest {
        assertEquals(DayWindow.DEFAULT, settings.currentDayWindow())
        assertEquals(DayWindow.DEFAULT, settings.observeDayWindow().first())
        assertEquals(0L, database.planDao().getMeta("settings_version") ?: 0L)

        val first = DayWindow(9 * 60 + 15, 13 * 60 + 45)
        settings.setDayWindow(first)

        assertEquals(first, settings.currentDayWindow())
        assertEquals(first, settings.observeDayWindow().first())
        assertEquals(1L, database.planDao().getMeta("settings_version"))
    }

    @Test
    fun timeZonePersistsAndBumpsPlannerSettingsVersion() = runTest {
        val zone = java.time.ZoneId.of("America/New_York")
        val before = database.planDao().getMeta("settings_version") ?: 0L

        settings.setTimeZone(zone)

        assertEquals(zone, settings.currentTimeZone())
        assertEquals(zone, settings.observeTimeZone().first())
        assertEquals(before + 1, database.planDao().getMeta("settings_version"))
    }

    @Test
    fun unchangedTimeZoneDoesNotBumpPlannerSettingsVersion() = runTest {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        settings.setTimeZone(zone)
        val version = database.planDao().getMeta("settings_version")

        settings.setTimeZone(zone)

        assertEquals(version, database.planDao().getMeta("settings_version"))
        assertEquals(zone, settings.currentTimeZone())
    }

    @Test
    fun unchangedDayWindowDoesNotBumpPlannerSettingsVersion() = runTest {
        val window = DayWindow(10 * 60, 18 * 60)
        settings.setDayWindow(window)
        val version = database.planDao().getMeta("settings_version")

        settings.setDayWindow(window)

        assertEquals(version, database.planDao().getMeta("settings_version"))
        assertEquals(window, settings.currentDayWindow())
    }
}
