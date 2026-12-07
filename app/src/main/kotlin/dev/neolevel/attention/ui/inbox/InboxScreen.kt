package dev.neolevel.attention.ui.inbox

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.neolevel.attention.R
import dev.neolevel.attention.domain.model.Priority
import dev.neolevel.attention.domain.model.Task
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

private sealed interface Screen {
    data object Today : Screen
    data object Inbox : Screen
    data class Editor(val taskId: UUID?) : Screen
}

@Composable
fun AttentionApp(
    container: dev.neolevel.attention.AppContainer,
    modifier: Modifier = Modifier,
) {
    var screenName by rememberSaveable { mutableStateOf("today") }
    var editorTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    val screen: Screen = when (screenName) {
        "editor" -> Screen.Editor(editorTaskId?.let(UUID::fromString))
        "inbox" -> Screen.Inbox
        else -> Screen.Today
    }
    val navigate: (Screen) -> Unit = { next ->
        when (next) {
            Screen.Today -> screenName = "today"
            Screen.Inbox -> screenName = "inbox"
            is Screen.Editor -> {
                editorTaskId = next.taskId?.toString()
                screenName = "editor"
            }
        }
    }
    var restorationChecked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!restorationChecked) {
            restorationChecked = true
            if (screenName == "editor") {
                screenName = "inbox"
            }
        }
    }

    when (val current = screen) {
        Screen.Today -> dev.neolevel.attention.ui.today.TodayRoute(
            container = container,
            onOpenInbox = { navigate(Screen.Inbox) },
        )
        Screen.Inbox -> InboxRoute(
            container = container,
            onOpenInbox = { navigate(Screen.Today) },
            onAdd = { navigate(Screen.Editor(null)) },
            onEdit = { navigate(Screen.Editor(it)) },
        )
        is Screen.Editor -> TaskEditorRoute(
            container = container,
            taskId = current.taskId,
            onClose = { navigate(Screen.Inbox) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxRoute(
    container: dev.neolevel.attention.AppContainer,
    onOpenInbox: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (UUID) -> Unit,
) {
    val viewModel: InboxViewModel = viewModel(factory = inboxFactory(container))
    val tasks by viewModel.tasks.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<Task?>(null) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.inbox_title)) },
                actions = {
                    TextButton(
                        onClick = onOpenInbox,
                        modifier = Modifier.testTag("open_today"),
                    ) {
                        Text(stringResource(R.string.today_title))
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAdd,
                modifier = Modifier.testTag("add_task_fab"),
            ) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.task_add))
            }
        },
    ) { innerPadding ->
        if (tasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.inbox_empty),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(tasks, key = { it.id }) { task ->
                    TaskCard(
                        task = task,
                        zoneId = container.zoneId,
                        onEdit = { onEdit(task.id) },
                        onDelete = { pendingDelete = task },
                    )
                }
            }
        }
    }

    pendingDelete?.let { task ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.task_delete_title)) },
            text = { Text(stringResource(R.string.task_delete_message, task.title)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(task.id)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.task_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun TaskCard(
    task: Task,
    zoneId: ZoneId,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(text = task.title, style = MaterialTheme.typography.titleMedium)
            if (task.description.isNotBlank()) {
                Text(text = task.description, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                text = buildTaskDetails(task, zoneId),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onEdit) {
                    Text(stringResource(R.string.task_edit))
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Default.Delete,
                        contentDescription = stringResource(R.string.task_delete),
                    )
                }
            }
        }
    }
}

@Composable
private fun buildTaskDetails(task: Task, zoneId: ZoneId): String {
    val priority = when (task.priority) {
        Priority.LOW -> stringResource(R.string.priority_low)
        Priority.MEDIUM -> stringResource(R.string.priority_medium)
        Priority.HIGH -> stringResource(R.string.priority_high)
    }
    val parts = mutableListOf(priority)
    task.durationMinutes?.let { parts += stringResource(R.string.task_duration_value, it) }
    task.dueAt?.let {
        val formatted = it.atZone(zoneId).format(detailsFormatter)
        parts += stringResource(R.string.task_due_value, formatted)
    }
    task.scheduledDate?.let { parts += stringResource(R.string.task_scheduled_value, it.format(dateOutputFormatter)) }
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskEditorRoute(
    container: dev.neolevel.attention.AppContainer,
    taskId: UUID?,
    onClose: () -> Unit,
) {
    val viewModel: TaskEditorViewModel = viewModel(
        key = "editor-${taskId ?: "new"}",
        factory = editorFactory(container, taskId),
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.saved) {
        if (state.saved) onClose()
    }
    BackHandler(onBack = onClose)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            if (state.isEditing) R.string.task_edit_title else R.string.task_new_title,
                        ),
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = state.title,
                onValueChange = viewModel::onTitleChange,
                label = { Text(stringResource(R.string.task_title_label)) },
                isError = state.titleError != null,
                supportingText = state.titleError?.let {
                    { Text(stringResource(R.string.task_title_error)) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.description,
                onValueChange = viewModel::onDescriptionChange,
                label = { Text(stringResource(R.string.task_description_label)) },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.duration,
                onValueChange = viewModel::onDurationChange,
                label = { Text(stringResource(R.string.task_duration_label)) },
                isError = state.durationError != null,
                supportingText = state.durationError?.let {
                    { Text(stringResource(R.string.task_duration_error)) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(stringResource(R.string.task_priority_label))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Priority.entries.forEach { priority ->
                    FilterChip(
                        selected = state.priority == priority,
                        onClick = { viewModel.onPriorityChange(priority) },
                        label = {
                            Text(
                                when (priority) {
                                    Priority.LOW -> stringResource(R.string.priority_low)
                                    Priority.MEDIUM -> stringResource(R.string.priority_medium)
                                    Priority.HIGH -> stringResource(R.string.priority_high)
                                },
                            )
                        },
                    )
                }
            }
            Text(
                text = stringResource(R.string.task_due_label, container.zoneId.id),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = state.dueDate,
                    onValueChange = viewModel::onDueDateChange,
                    label = { Text(stringResource(R.string.task_due_date_hint)) },
                    isError = state.dueError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = state.dueTime,
                    onValueChange = viewModel::onDueTimeChange,
                    label = { Text(stringResource(R.string.task_due_time_hint)) },
                    isError = state.dueError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
            }
            if (state.dueError) {
                Text(
                    text = stringResource(R.string.task_due_error),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (state.dueDate.isNotEmpty() || state.dueTime.isNotEmpty()) {
                OutlinedButton(onClick = viewModel::clearDue) {
                    Text(stringResource(R.string.task_due_clear))
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = viewModel::save,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.task_save))
            }
        }
    }
}

private val dateOutputFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
private val detailsFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm")

private fun inboxFactory(container: dev.neolevel.attention.AppContainer) = viewModelFactory {
    initializer {
        InboxViewModel(container.observeInbox, container.deleteTask)
    }
}

private fun editorFactory(container: dev.neolevel.attention.AppContainer, taskId: UUID?) =
    viewModelFactory {
        initializer {
            TaskEditorViewModel(
                taskId = taskId,
                createTask = container.createTask,
                updateTask = container.updateTask,
                zoneId = container.zoneId,
                loadTask = { taskId?.let { container.getTask(it) } },
            )
        }
    }