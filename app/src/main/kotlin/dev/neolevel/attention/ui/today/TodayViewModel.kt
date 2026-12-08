package dev.neolevel.attention.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.AcceptResult
import dev.neolevel.attention.domain.plan.PlanDayState
import dev.neolevel.attention.domain.plan.PlanException
import dev.neolevel.attention.domain.plan.DraftEdits
import dev.neolevel.attention.domain.plan.PlanId
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import dev.neolevel.attention.domain.plan.PlanRevision
import dev.neolevel.attention.domain.plan.RevisionId
import dev.neolevel.attention.domain.plan.RevisionTrigger
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TodayUiState(
    val date: LocalDate,
    val day: PlanDayState? = null,
    val availableTasks: List<Task> = emptyList(),
    val tasksById: Map<UUID, Task> = emptyMap(),
    val selectedTaskIds: Set<UUID> = emptySet(),
    val manualOrder: Map<UUID, Int> = emptyMap(),
    val selectingAdditionalTasks: Boolean = false,
    val selectedAdditionalTaskIds: Set<UUID> = emptySet(),
    val message: Message? = null,
) {
    enum class Message {
        SELECT_TASKS,
        PLAN_ALREADY_ACTIVE,
        NO_DRAFT,
        STALE,
        EXPIRED,
        INVALID,
        ACCEPTED,
        ALREADY_ACCEPTED,
        CANCELLED,
        OUTCOME_APPLIED,
        OUTCOME_FAILED,
        CONFLICTS,
        WRITE_FAILED,
        NO_ACTIVE_PLAN,
        WINDOW_EXPIRED,
    }
}

class TodayViewModel(
    private val date: LocalDate,
    private val observePlanDay: (LocalDate) -> Flow<PlanDayState>,
    private val createPlanDraft: suspend (LocalDate, Set<UUID>, Map<UUID, Int>) -> PlanRevision,
    private val createAdaptationDraft: suspend (LocalDate, RevisionTrigger, Set<UUID>) -> PlanRevision,
    private val updateDraftEdits: suspend (LocalDate, DraftEdits) -> PlanRevision,
    private val cancelPlanDraft: suspend (RevisionId) -> Unit,
    private val acceptPlanDraft: suspend (RevisionId) -> AcceptResult,
    private val loadAvailableTasks: suspend () -> List<Task>,
    private val setPlanItemOutcome: suspend (PlanId, UUID, PlanItemOutcome, LocalDate?) -> Unit,
    private val loadTask: suspend (UUID) -> Task?,
) : ViewModel() {
    private val _state = MutableStateFlow(TodayUiState(date = date))
    val state: StateFlow<TodayUiState> = _state.asStateFlow()

    private val dayState: StateFlow<PlanDayState?> = observePlanDay(date).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = null,
    )

    init {
        viewModelScope.launch {
            dayState.collect { day ->
                val ids = buildSet {
                    day?.items?.forEach { add(it.taskId) }
                    day?.draft?.let { draft ->
                        draft.result.blocks.forEach { add(it.taskId) }
                        draft.result.withoutTime.forEach { add(it.taskId) }
                        draft.result.proposedToMove.forEach { add(it.taskId) }
                        draft.result.conflicts.forEach { addAll(it.taskIds) }
                        addAll(draft.edits.removedTaskIds)
                    }
                }
                val loaded = mutableMapOf<UUID, Task>()
                ids.forEach { id -> loadTask(id)?.let { loaded[id] = it } }
                _state.update { current ->
                    current.copy(
                        day = day,
                        tasksById = loaded,
                        manualOrder = day?.draft?.result?.blocks.orEmpty()
                            .mapIndexed { index, block -> block.taskId to index }
                            .toMap(),
                    )
                }
            }
        }
        refreshAvailable()
    }

    fun refreshAvailable() {
        viewModelScope.launch {
            val tasks = loadAvailableTasks()
            _state.update { it.copy(availableTasks = tasks) }
        }
    }

    fun toggleSelection(taskId: UUID) {
        _state.update { current ->
            val selected = if (taskId in current.selectedTaskIds) {
                current.selectedTaskIds - taskId
            } else {
                current.selectedTaskIds + taskId
            }
            current.copy(selectedTaskIds = selected)
        }
    }

    fun createDraft() {
        val selected = _state.value.selectedTaskIds
        if (selected.isEmpty()) {
            _state.update { it.copy(message = TodayUiState.Message.SELECT_TASKS) }
            return
        }
        _state.update { it.copy(message = null) }
        viewModelScope.launch {
            try {
                createPlanDraft(date, selected, _state.value.manualOrder)
                refreshAvailable()
            } catch (e: PlanException) {
                _state.update { it.copy(message = e.code.toMessage()) }
            } catch (_: IllegalStateException) {
                _state.update { it.copy(message = TodayUiState.Message.INVALID) }
            }
        }
    }

    fun beginManualRescheduleSelection() {
        _state.update {
            it.copy(
                selectingAdditionalTasks = true,
                selectedAdditionalTaskIds = emptySet(),
                message = null,
            )
        }
        refreshAvailable()
    }

    fun toggleAdditionalTaskSelection(taskId: UUID) {
        _state.update { current ->
            if (!current.selectingAdditionalTasks) return@update current
            val selected = if (taskId in current.selectedAdditionalTaskIds) {
                current.selectedAdditionalTaskIds - taskId
            } else {
                current.selectedAdditionalTaskIds + taskId
            }
            current.copy(selectedAdditionalTaskIds = selected)
        }
    }

    fun cancelAdditionalTaskSelection() {
        _state.update {
            it.copy(
                selectingAdditionalTasks = false,
                selectedAdditionalTaskIds = emptySet(),
            )
        }
    }

    fun confirmManualReschedule() {
        createAdaptationDraft(
            trigger = RevisionTrigger.MANUAL_RESCHEDULE,
            additionalTaskIds = _state.value.selectedAdditionalTaskIds,
        )
    }

    fun createAdaptationDraft(
        trigger: RevisionTrigger,
        additionalTaskIds: Set<UUID> = emptySet(),
    ) {
        _state.update { it.copy(message = null) }
        viewModelScope.launch {
            try {
                createAdaptationDraft(date, trigger, additionalTaskIds)
                _state.update {
                    it.copy(
                        selectingAdditionalTasks = false,
                        selectedAdditionalTaskIds = emptySet(),
                    )
                }
                refreshAvailable()
            } catch (e: PlanException) {
                _state.update { it.copy(message = e.code.toMessage()) }
            } catch (_: IllegalStateException) {
                _state.update { it.copy(message = TodayUiState.Message.INVALID) }
            }
        }
    }

    fun moveUp(taskId: UUID) = reorder(taskId, -1)

    fun moveDown(taskId: UUID) = reorder(taskId, 1)

    private fun reorder(taskId: UUID, direction: Int) {
        val draft = _state.value.day?.draft ?: return
        val order = draft.result.blocks.map { it.taskId }.toMutableList()
        val index = order.indexOf(taskId)
        val target = index + direction
        if (index < 0 || target !in order.indices) return
        order[index] = order[target].also { order[target] = order[index] }
        val manualOrder = order.mapIndexed { position, id -> id to (position + 1) }.toMap()
        applyEdits { it.copy(manualOrder = manualOrder) }
    }

    fun togglePin(taskId: UUID) {
        val draft = _state.value.day?.draft ?: return
        if (taskId in draft.edits.pins) {
            applyEdits { it.copy(pins = it.pins - taskId) }
        } else {
            val start = draft.result.blockFor(taskId)?.start ?: return
            applyEdits { it.copy(pins = it.pins + (taskId to start)) }
        }
    }

    fun setPinTime(taskId: UUID, time: java.time.LocalTime) {
        val draft = _state.value.day?.draft ?: return
        val start = draft.date.atTime(time).atZone(draft.zoneId).toInstant()
        applyEdits { it.copy(pins = it.pins + (taskId to start)) }
    }

    fun removeFromDraft(taskId: UUID) {
        applyEdits {
            it.copy(
                removedTaskIds = it.removedTaskIds + taskId,
                pins = it.pins - taskId,
                manualOrder = it.manualOrder - taskId,
            )
        }
    }

    fun restoreToDraft(taskId: UUID) {
        applyEdits { it.copy(removedTaskIds = it.removedTaskIds - taskId) }
    }

    fun setDraftDeferDate(taskId: UUID, deferDate: LocalDate?) {
        applyEdits {
            it.copy(
                deferDates = if (deferDate == null) {
                    it.deferDates - taskId
                } else {
                    it.deferDates + (taskId to deferDate)
                },
            )
        }
    }

    private fun applyEdits(transform: (DraftEdits) -> DraftEdits) {
        val draft = _state.value.day?.draft ?: return
        val edits = transform(draft.edits)
        viewModelScope.launch {
            try {
                updateDraftEdits(date, edits)
            } catch (_: PlanException) {
                _state.update { it.copy(message = TodayUiState.Message.STALE) }
            } catch (_: IllegalStateException) {
                _state.update { it.copy(message = TodayUiState.Message.STALE) }
            }
        }
    }

    fun cancelDraft() {
        val revision = _state.value.day?.draft ?: run {
            _state.update { it.copy(message = TodayUiState.Message.NO_DRAFT) }
            return
        }
        _state.update { it.copy(message = null) }
        viewModelScope.launch {
            try {
                cancelPlanDraft(revision.id)
                _state.update { it.copy(message = TodayUiState.Message.CANCELLED) }
            } catch (_: PlanException) {
                _state.update { it.copy(message = TodayUiState.Message.STALE) }
            }
        }
    }

    fun acceptDraft() {
        val revision = _state.value.day?.draft ?: run {
            _state.update { it.copy(message = TodayUiState.Message.NO_DRAFT) }
            return
        }
        viewModelScope.launch {
            try {
                val message = when (acceptPlanDraft(revision.id)) {
                    AcceptResult.Accepted -> TodayUiState.Message.ACCEPTED
                    AcceptResult.AlreadyAccepted -> TodayUiState.Message.ALREADY_ACCEPTED
                    AcceptResult.Stale -> TodayUiState.Message.STALE
                    AcceptResult.Expired -> TodayUiState.Message.EXPIRED
                    AcceptResult.InvalidPlan -> TodayUiState.Message.INVALID
                    AcceptResult.UnresolvedConflicts -> TodayUiState.Message.CONFLICTS
                }
                _state.update { it.copy(message = message) }
                refreshAvailable()
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                _state.update { it.copy(message = TodayUiState.Message.WRITE_FAILED) }
            }
        }
    }

    fun setOutcome(taskId: UUID, outcome: PlanItemOutcome, deferredToDate: LocalDate? = null) {
        val planId = _state.value.day?.plan?.id ?: return
        viewModelScope.launch {
            try {
                setPlanItemOutcome(planId, taskId, outcome, deferredToDate)
                _state.update { it.copy(message = TodayUiState.Message.OUTCOME_APPLIED) }
                refreshAvailable()
            } catch (e: PlanException) {
                _state.update { it.copy(message = e.code.toMessage()) }
            } catch (_: IllegalStateException) {
                _state.update { it.copy(message = TodayUiState.Message.OUTCOME_FAILED) }
            }
        }
    }
}

private fun PlanException.Code.toMessage(): TodayUiState.Message = when (this) {
    PlanException.Code.NO_TASKS_SELECTED -> TodayUiState.Message.SELECT_TASKS
    PlanException.Code.PLAN_ALREADY_ACTIVE -> TodayUiState.Message.PLAN_ALREADY_ACTIVE
    PlanException.Code.WINDOW_INVALID -> TodayUiState.Message.INVALID
    PlanException.Code.NO_ACTIVE_DRAFT -> TodayUiState.Message.NO_DRAFT
    PlanException.Code.NO_ACTIVE_PLAN -> TodayUiState.Message.NO_ACTIVE_PLAN
    PlanException.Code.WINDOW_EXPIRED -> TodayUiState.Message.WINDOW_EXPIRED
    PlanException.Code.STALE -> TodayUiState.Message.STALE
    PlanException.Code.ITEM_NOT_FOUND -> TodayUiState.Message.OUTCOME_FAILED
    PlanException.Code.INVALID_TRANSITION -> TodayUiState.Message.OUTCOME_FAILED
}