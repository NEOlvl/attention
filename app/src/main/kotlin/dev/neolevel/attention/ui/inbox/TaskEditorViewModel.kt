package dev.neolevel.attention.ui.inbox

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.neolevel.attention.domain.CreateTask
import dev.neolevel.attention.domain.DeleteTask
import dev.neolevel.attention.domain.ObserveInbox
import dev.neolevel.attention.domain.TaskException
import dev.neolevel.attention.domain.UpdateTask
import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.model.TaskInput
import dev.neolevel.attention.domain.model.TaskValidationError
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TaskEditorState(
    val id: UUID? = null,
    val title: String = "",
    val description: String = "",
    val duration: String = "",
    val priority: Priority = Priority.MEDIUM,
    val dueDate: String = "",
    val dueTime: String = "",
    val titleError: TaskValidationError? = null,
    val durationError: TaskValidationError? = null,
    val dueError: Boolean = false,
    val saved: Boolean = false,
) {
    val isEditing: Boolean get() = id != null
}

class TaskEditorViewModel(
    private val taskId: UUID?,
    private val createTask: CreateTask,
    private val updateTask: UpdateTask,
    private val zoneId: ZoneId,
    loadTask: suspend () -> Task?,
) : ViewModel() {
    private val _state = MutableStateFlow(TaskEditorState())
    private var edited = false
    val state: StateFlow<TaskEditorState> = _state.asStateFlow()

    init {
        if (taskId != null) {
            viewModelScope.launch {
                val task = loadTask()
                if (task != null && !edited) {
                    _state.value = task.toEditorState(zoneId)
                }
            }
        }
    }

    fun onTitleChange(value: String) {
        edited = true
        _state.update { it.copy(title = value, titleError = null) }
    }

    fun onDescriptionChange(value: String) {
        edited = true
        _state.update { it.copy(description = value) }
    }

    fun onDurationChange(value: String) {
        edited = true
        _state.update {
            it.copy(duration = value.filter(Char::isDigit), durationError = null)
        }
    }

    fun onPriorityChange(value: Priority) {
        edited = true
        _state.update { it.copy(priority = value) }
    }

    fun onDueDateChange(value: String) {
        edited = true
        _state.update { it.copy(dueDate = value, dueError = false) }
    }

    fun onDueTimeChange(value: String) {
        edited = true
        _state.update { it.copy(dueTime = value, dueError = false) }
    }

    fun clearDue() {
        edited = true
        _state.update { it.copy(dueDate = "", dueTime = "", dueError = false) }
    }

    fun save() {
        val current = _state.value
        val dueAt = parseDue(current.dueDate, current.dueTime, zoneId)
        val duration = current.duration.toIntOrNull()
        if ((current.dueDate.isBlank()) != (current.dueTime.isBlank()) ||
            (current.dueDate.isNotBlank() && dueAt == null)
        ) {
            _state.update { it.copy(dueError = true) }
            return
        }
        viewModelScope.launch {
            try {
                val input = TaskInput(
                    title = current.title,
                    description = current.description,
                    durationMinutes = duration,
                    dueAt = dueAt,
                    priority = current.priority,
                )
                if (taskId == null) {
                    createTask(input)
                } else {
                    updateTask(taskId, input)
                }
                _state.update { it.copy(saved = true, titleError = null, durationError = null, dueError = false) }
            } catch (e: TaskException) {
                _state.update {
                    it.copy(
                        titleError = e.errors.firstOrNull { error -> error == TaskValidationError.TITLE_BLANK },
                        durationError = e.errors.firstOrNull {
                            error -> error == TaskValidationError.DURATION_NOT_POSITIVE
                        },
                    )
                }
            }
        }
    }
}

class InboxViewModel(
    observeInbox: ObserveInbox,
    private val deleteTask: DeleteTask,
) : ViewModel() {
    val tasks: StateFlow<List<Task>> = observeInbox().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList(),
    )

    fun delete(id: UUID) {
        viewModelScope.launch { deleteTask(id) }
    }
}

private val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
    .withResolverStyle(ResolverStyle.STRICT)
private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    .withResolverStyle(ResolverStyle.STRICT)

fun parseDue(date: String, time: String, zoneId: ZoneId): Instant? = try {
    val localDate = LocalDate.parse(date, dateFormatter)
    val localTime = LocalTime.parse(time, timeFormatter)
    localDate.atTime(localTime).atZone(zoneId).toInstant()
} catch (_: DateTimeParseException) {
    null
}

private fun Task.toEditorState(zoneId: ZoneId): TaskEditorState {
    val due = dueAt?.atZone(zoneId)
    return TaskEditorState(
        id = id,
        title = title,
        description = description,
        duration = durationMinutes?.toString().orEmpty(),
        priority = priority,
        dueDate = due?.format(dateFormatter).orEmpty(),
        dueTime = due?.format(timeFormatter).orEmpty(),
    )
}