package dev.neolevel.attention.ui.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.DailyPlan
import dev.neolevel.attention.domain.plan.PlanDayState
import dev.neolevel.attention.domain.plan.PlanException
import dev.neolevel.attention.domain.plan.PlanId
import dev.neolevel.attention.domain.plan.PlanItem
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ResultsSectionUi(
    val outcome: PlanItemOutcome,
    val items: List<PlanItem>,
)

enum class ResultsMessage {
    OUTCOME_APPLIED,
    OUTCOME_FAILED,
}

data class ResultsUiState(
    val date: LocalDate,
    val isLoaded: Boolean = false,
    val plan: DailyPlan? = null,
    val sections: List<ResultsSectionUi> = emptyList(),
    val tasksById: Map<UUID, Task> = emptyMap(),
    val message: ResultsMessage? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class ResultsViewModel(
    date: LocalDate,
    private val observePlanDay: (LocalDate) -> Flow<PlanDayState>,
    private val loadTask: suspend (UUID) -> Task?,
    private val setOutcome: suspend (PlanId, UUID, PlanItemOutcome, LocalDate?) -> Unit,
) : ViewModel() {
    private val selectedDate = MutableStateFlow(date)
    private val _state = MutableStateFlow(ResultsUiState(date = date))
    val state: StateFlow<ResultsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            selectedDate.flatMapLatest { date ->
                observePlanDay(date).map { day -> date to day }
            }.collect { (date, day) ->
                val items = day?.items.orEmpty()
                val sections = groupItemsForResults(items)
                val tasksById = loadTasks(items.map { item -> item.taskId })
                _state.update {
                    it.copy(
                        date = date,
                        isLoaded = true,
                        plan = day?.plan,
                        sections = sections,
                        tasksById = tasksById,
                    )
                }
            }
        }
    }

    fun selectDate(date: LocalDate) {
        if (date == selectedDate.value) return
        _state.update {
            it.copy(
                date = date,
                isLoaded = false,
                plan = null,
                sections = emptyList(),
                tasksById = emptyMap(),
            )
        }
        selectedDate.value = date
    }

    fun refreshTasks() {
        val ids = _state.value.sections.flatMap { section -> section.items.map { it.taskId } }
        viewModelScope.launch {
            val loaded = loadTasks(ids)
            _state.update { it.copy(tasksById = loaded) }
        }
    }

    fun applyOutcome(
        taskId: UUID,
        outcome: PlanItemOutcome,
        deferredToDate: LocalDate? = null,
    ) {
        val planId = _state.value.plan?.id ?: return
        viewModelScope.launch {
            try {
                setOutcome(planId, taskId, outcome, deferredToDate)
                _state.update { it.copy(message = ResultsMessage.OUTCOME_APPLIED) }
            } catch (_: PlanException) {
                _state.update { it.copy(message = ResultsMessage.OUTCOME_FAILED) }
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    private suspend fun loadTasks(ids: List<UUID>): Map<UUID, Task> {
        val loaded = mutableMapOf<UUID, Task>()
        ids.distinct().forEach { taskId ->
            loadTask(taskId)?.let { loaded[taskId] = it }
        }
        return loaded
    }
}

internal fun groupItemsForResults(items: List<PlanItem>): List<ResultsSectionUi> {
    val outcomeOrder = listOf(
        PlanItemOutcome.COMPLETED,
        PlanItemOutcome.SKIPPED,
        PlanItemOutcome.DEFERRED,
        PlanItemOutcome.UNMARKED,
    )
    return outcomeOrder.mapNotNull { outcome ->
        val grouped = items.filter { it.outcome == outcome }
        if (grouped.isEmpty()) null else ResultsSectionUi(outcome = outcome, items = grouped)
    }
}
