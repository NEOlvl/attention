package dev.neolevel.attention

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.mutableStateOf
import androidx.room.Room
import dev.neolevel.attention.data.AttentionDatabase
import dev.neolevel.attention.data.AttentionDatabaseCallback
import dev.neolevel.attention.data.MIGRATION_1_2
import dev.neolevel.attention.data.MIGRATION_3_4
import dev.neolevel.attention.data.RoomLocalDataResetRepository
import dev.neolevel.attention.data.RoomPlanRepository
import dev.neolevel.attention.data.RoomSettingsRepository
import dev.neolevel.attention.data.RoomTaskRepository
import dev.neolevel.attention.domain.Clock
import dev.neolevel.attention.domain.CreateTask
import dev.neolevel.attention.domain.DeleteTask
import dev.neolevel.attention.domain.IdGenerator
import dev.neolevel.attention.domain.ObserveInbox
import dev.neolevel.attention.domain.ObserveToday
import dev.neolevel.attention.domain.TaskRepository
import dev.neolevel.attention.domain.UpdateTask
import dev.neolevel.attention.domain.UuidGenerator
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.AcceptPlanDraft
import dev.neolevel.attention.domain.plan.CancelPlanDraft
import dev.neolevel.attention.domain.plan.CreateAdaptationDraft
import dev.neolevel.attention.domain.plan.CreatePlanDraft
import dev.neolevel.attention.domain.plan.ObservePlanDay
import dev.neolevel.attention.domain.plan.PlanRepository
import dev.neolevel.attention.domain.plan.ResolveEffectiveToday
import dev.neolevel.attention.domain.planning.DeterministicPlanner
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(
    context: Context,
) {
    private val database: AttentionDatabase = Room.databaseBuilder(
        context.applicationContext,
        AttentionDatabase::class.java,
        "attention.db",
    ).addMigrations(MIGRATION_1_2, dev.neolevel.attention.data.MIGRATION_2_3, MIGRATION_3_4)
        .addCallback(AttentionDatabaseCallback)
        .build()

    private var testClock: Clock? = null
    private val clock: Clock = object : Clock {
        override fun now(): java.time.Instant = testClock?.now() ?: java.time.Instant.now()
    }
    private val taskRepository: TaskRepository = RoomTaskRepository(database.taskDao(), clock)
    private val idGenerator: IdGenerator = UuidGenerator()
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val timeZoneState = mutableStateOf(ZoneId.systemDefault())
    val zoneId: ZoneId get() = timeZoneState.value

    val observeInbox = ObserveInbox(taskRepository)
    val planRepository: PlanRepository = RoomPlanRepository(database)
    private val planner = DeterministicPlanner()
    private val settingsRepository = RoomSettingsRepository(database)
    private val resolveEffectiveToday = ResolveEffectiveToday(planRepository, clock) { settingsRepository.currentTimeZone() }

    init {
        applicationScope.launch {
            settingsRepository.observeTimeZone().collect { timeZoneState.value = it }
        }
    }

    val observePlanDay = ObservePlanDay(planRepository)
    val createPlanDraft = CreatePlanDraft(planRepository, taskRepository, planner, clock, idGenerator, zoneId, { settingsRepository.currentTimeZone() }) { settingsRepository.currentDayWindow() }
    val createAdaptationDraft = CreateAdaptationDraft(planRepository, taskRepository, planner, clock, idGenerator)
    val updateDraftEdits = dev.neolevel.attention.domain.plan.UpdateDraftEdits(planRepository, taskRepository, planner, clock)
    val cancelPlanDraft = CancelPlanDraft(planRepository)
    val acceptPlanDraft = AcceptPlanDraft(planRepository, taskRepository, clock, idGenerator)
    val setPlanItemOutcome = dev.neolevel.attention.domain.plan.SetPlanItemOutcome(planRepository, taskRepository, clock)

    val observeThemePreference = settingsRepository::observeThemePreference
    val setThemePreference = dev.neolevel.attention.domain.settings.SetThemePreference(settingsRepository)
    val observeDayWindow = settingsRepository::observeDayWindow
    val setDayWindow = dev.neolevel.attention.domain.settings.SetDayWindow(settingsRepository)
    val observeTimeZone = settingsRepository::observeTimeZone
    val setTimeZone = dev.neolevel.attention.domain.settings.SetTimeZone(settingsRepository)
    val observeOnboardingCompleted = settingsRepository::observeOnboardingCompleted
    val completeOnboarding = dev.neolevel.attention.domain.settings.CompleteOnboarding(settingsRepository)
    val resetLocalData = dev.neolevel.attention.domain.settings.ResetLocalData(RoomLocalDataResetRepository(database))

    suspend fun getTask(id: java.util.UUID) = taskRepository.getById(id)

    suspend fun availableTasksForPlan(): List<Task> = taskRepository.getUncompleted()

    val today: LocalDate get() = LocalDate.now(zoneId)

    suspend fun effectiveToday(): LocalDate = resolveEffectiveToday()

    fun now(): java.time.Instant = clock.now()
    val observeToday: ObserveToday get() = ObserveToday(taskRepository, clock, zoneId)
    val createTask = CreateTask(taskRepository, clock, idGenerator)
    val updateTask = UpdateTask(taskRepository, clock)
    val deleteTask = DeleteTask(taskRepository)

    @VisibleForTesting
    fun clearAllTablesForTests() {
        database.clearAllTables()
        AttentionDatabaseCallback.onOpen(database.openHelper.writableDatabase)
    }

    @VisibleForTesting
    fun overrideClockForTests(clock: Clock?) {
        testClock = clock
    }
}
