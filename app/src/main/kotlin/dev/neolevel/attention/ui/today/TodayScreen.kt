package dev.neolevel.attention.ui.today

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.neolevel.attention.AppContainer
import dev.neolevel.attention.R
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.PlanDayState
import dev.neolevel.attention.domain.plan.PlanItem
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import dev.neolevel.attention.domain.plan.PlanRevision
import dev.neolevel.attention.domain.plan.RevisionTrigger
import dev.neolevel.attention.domain.planning.PlanningReason
import dev.neolevel.attention.domain.planning.PlanningResult
import dev.neolevel.attention.ui.theme.AppCard
import dev.neolevel.attention.ui.theme.PrimaryPillButton
import dev.neolevel.attention.ui.theme.SecondaryPillButton
import dev.neolevel.attention.ui.today.TodayUiState.Message
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayRoute(
    container: AppContainer,
) {
    val effectiveDate by produceState<LocalDate?>(initialValue = null) {
        value = container.effectiveToday()
    }
    val date = effectiveDate ?: return
    val viewModel: TodayViewModel = viewModel(
        key = "today-$date",
        factory = viewModelFactory {
            initializer {
                TodayViewModel(
                    date = date,
                    observePlanDay = { container.observePlanDay(it) },
                    createPlanDraft = { d, selected, order ->
                        container.createPlanDraft(d, selected, order)
                    },
                    createAdaptationDraft = { d, trigger, additional ->
                        container.createAdaptationDraft(d, trigger, additional)
                    },
                    updateDraftEdits = { d, edits ->
                        container.updateDraftEdits(d, edits)
                    },
                    cancelPlanDraft = { container.cancelPlanDraft(it) },
                    acceptPlanDraft = { container.acceptPlanDraft(it) },
                    loadAvailableTasks = { container.availableTasksForPlan() },
                    setPlanItemOutcome = { planId, taskId, outcome, deferredToDate ->
                        container.setPlanItemOutcome(planId, taskId, outcome, deferredToDate)
                    },
                    loadTask = { container.getTask(it) },
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshAvailable()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.nav_plan),
                        modifier = Modifier.semantics { heading() },
                    )
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.message?.let { message ->
                Text(
                    text = message.asText(),
                    color = if (message in errorMessages) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val day = state.day
            when {
                day?.draft != null -> DraftContent(
                    draft = day.draft,
                    currentItems = day.items,
                    tasks = state.tasksById,
                    zoneId = day.draft?.zoneId ?: container.zoneId,
                    onMoveUp = viewModel::moveUp,
                    onMoveDown = viewModel::moveDown,
                    onAccept = viewModel::acceptDraft,
                    onCancel = viewModel::cancelDraft,
                    onTogglePin = viewModel::togglePin,
                    onEditTime = viewModel::setPinTime,
                    onRemove = viewModel::removeFromDraft,
                    onRestore = viewModel::restoreToDraft,
                    onEditDeferDate = viewModel::setDraftDeferDate,
                )
                day?.plan != null -> PlanContent(
                    day = day,
                    tasks = state.tasksById,
                    additionalTasks = state.availableTasks.filter { task ->
                        day.items.none { it.taskId == task.id }
                    },
                    selectingAdditionalTasks = state.selectingAdditionalTasks,
                    selectedAdditionalTaskIds = state.selectedAdditionalTaskIds,
                    zoneId = day.plan?.zoneId ?: container.zoneId,
                    planDate = day.plan.date,
                    onOutcome = viewModel::setOutcome,
                    onLateWakeup = { viewModel.createAdaptationDraft(RevisionTrigger.LATE_WAKEUP) },
                    onBeginManualReschedule = viewModel::beginManualRescheduleSelection,
                    onToggleAdditionalTask = viewModel::toggleAdditionalTaskSelection,
                    onConfirmManualReschedule = viewModel::confirmManualReschedule,
                    onCancelAdditionalSelection = viewModel::cancelAdditionalTaskSelection,
                )
                else -> SelectionContent(
                    tasks = state.availableTasks,
                    selected = state.selectedTaskIds,
                    onToggle = viewModel::toggleSelection,
                    onCreate = viewModel::createDraft,
                )
            }
        }
    }
}

@Composable
private fun SelectionContent(
    tasks: List<Task>,
    selected: Set<UUID>,
    onToggle: (UUID) -> Unit,
    onCreate: () -> Unit,
) {
    Text(stringResource(R.string.today_select_hint), style = MaterialTheme.typography.bodyLarge)
    if (tasks.isEmpty()) {
        Text(stringResource(R.string.today_no_tasks), style = MaterialTheme.typography.bodyMedium)
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 320.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(tasks, key = { it.id }) { task ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(task.id) }
                    .testTag("select_${task.id}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = task.id in selected,
                    onCheckedChange = { onToggle(task.id) },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(task.title, style = MaterialTheme.typography.titleMedium)
                    Text(task.selectionDetails(), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    Button(
        onClick = onCreate,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("create_plan_button"),
    ) {
        Text(stringResource(R.string.today_create_plan))
    }
}

@Composable
private fun DraftContent(
    draft: PlanRevision,
    currentItems: List<PlanItem>,
    tasks: Map<UUID, Task>,
    zoneId: ZoneId,
    onMoveUp: (UUID) -> Unit,
    onMoveDown: (UUID) -> Unit,
    onAccept: () -> Unit,
    onCancel: () -> Unit,
    onTogglePin: (UUID) -> Unit,
    onEditTime: (UUID, java.time.LocalTime) -> Unit,
    onRemove: (UUID) -> Unit,
    onRestore: (UUID) -> Unit,
    onEditDeferDate: (UUID, LocalDate?) -> Unit,
) {
    var timeEditTarget by remember { mutableStateOf<UUID?>(null) }
    var deferEditTarget by remember { mutableStateOf<UUID?>(null) }
    val isAdaptation = draft.trigger != RevisionTrigger.INITIAL
    Text(
        text = stringResource(
            if (isAdaptation) R.string.today_adaptation_preview_title else R.string.today_preview_title,
        ),
        style = MaterialTheme.typography.titleLarge,
    )
    if (isAdaptation) {
        val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        val time = draft.createdAt.atZone(zoneId).format(timeFormatter)
        Text(
            text = stringResource(
                if (draft.trigger == RevisionTrigger.LATE_WAKEUP) {
                    R.string.today_late_wakeup_explanation
                } else {
                    R.string.today_manual_reschedule_explanation
                },
                time,
                draft.result.reserveMinutes,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
        fun formatRange(start: java.time.Instant, end: java.time.Instant): String =
            start.atZone(zoneId).format(timeFormatter) + "–" + end.atZone(zoneId).format(timeFormatter)
        val shifted = draft.result.blocks.mapNotNull { block ->
            val previous = currentItems.firstOrNull { it.taskId == block.taskId }
            val previousStart = previous?.start
            val previousEnd = previous?.end
            if (previousStart != null && previousEnd != null &&
                (previousStart != block.start || previousEnd != block.end)
            ) {
                Triple(block.taskId, formatRange(previousStart, previousEnd), formatRange(block.start, block.end))
            } else {
                null
            }
        }
        if (shifted.isNotEmpty()) {
            Text(stringResource(R.string.today_shifted_title), style = MaterialTheme.typography.titleSmall)
            shifted.forEach { (taskId, before, after) ->
                Text(
                    text = stringResource(
                        R.string.today_shifted_item,
                        tasks[taskId]?.title ?: stringResource(R.string.today_task_unavailable),
                        before,
                        after,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    PlanResultContent(
        result = draft.result,
        tasks = tasks,
        zoneId = zoneId,
        editable = true,
        onMoveUp = onMoveUp,
        onMoveDown = onMoveDown,
        pins = draft.edits.pins.keys,
        onTogglePin = onTogglePin,
        onEditTime = { timeEditTarget = it },
        onRemove = onRemove,
        deferDates = draft.edits.deferDates,
        onEditDeferDate = { deferEditTarget = it },
    )
    if (draft.edits.removedTaskIds.isNotEmpty()) {
        Text(stringResource(R.string.today_removed_title), style = MaterialTheme.typography.titleSmall)
        draft.edits.removedTaskIds.forEach { id ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tasks[id]?.title ?: stringResource(R.string.today_task_unavailable),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { onRestore(id) }) {
                    Text(stringResource(R.string.today_restore_task))
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onAccept) { Text(stringResource(R.string.today_accept)) }
        OutlinedButton(onClick = onCancel) { Text(stringResource(R.string.today_cancel)) }
    }

    timeEditTarget?.let { target ->
        PinTimeDialog(
            windowStart = draft.windowStart.atZone(zoneId).toLocalTime(),
            windowEnd = draft.windowEnd.atZone(zoneId).toLocalTime(),
            onConfirm = { time ->
                onEditTime(target, time)
                timeEditTarget = null
            },
            onDismiss = { timeEditTarget = null },
        )
    }
    deferEditTarget?.let { target ->
        DraftDeferDateDialog(
            planDate = draft.date,
            initialDate = draft.edits.deferDates[target],
            onConfirm = { deferDate ->
                onEditDeferDate(target, deferDate)
                deferEditTarget = null
            },
            onDismiss = { deferEditTarget = null },
        )
    }
}

@Composable
private fun PinTimeDialog(
    windowStart: java.time.LocalTime,
    windowEnd: java.time.LocalTime,
    onConfirm: (java.time.LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.today_time_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it.filter(Char::isDigit).take(4)
                        error = false
                    },
                    label = { Text(stringResource(R.string.today_time_hint)) },
                    isError = error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.testTag("pin_time_input"),
                )
                if (error) {
                    Text(
                        text = stringResource(R.string.today_time_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = runCatching {
                    java.time.LocalTime.of(text.take(2).toInt(), text.drop(2).toInt())
                }.getOrNull()
                if (text.length == 4 && parsed != null && !parsed.isBefore(windowStart) && parsed.isBefore(windowEnd)) {
                    onConfirm(parsed)
                } else {
                    error = true
                }
            }) { Text(stringResource(R.string.today_time_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.today_cancel)) }
        },
    )
}

@Composable
private fun ColumnScope.AdditionalTaskSelectionContent(
    tasks: List<Task>,
    selected: Set<UUID>,
    onToggle: (UUID) -> Unit,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    Text(
        text = stringResource(R.string.today_additional_title),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() },
    )
    Text(
        text = stringResource(R.string.today_additional_message),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
    ) {
        if (tasks.isEmpty()) {
            Text(
                text = stringResource(R.string.today_additional_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(tasks, key = { it.id }) { task ->
                    val checked = task.id in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(
                                value = checked,
                                role = Role.Checkbox,
                                onValueChange = { onToggle(task.id) },
                            )
                            .testTag("additional_${task.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(task.title, style = MaterialTheme.typography.titleMedium)
                            val details = task.selectionDetails()
                            if (details.isNotEmpty()) {
                                Text(details, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
    PrimaryPillButton(
        text = stringResource(R.string.today_reschedule_confirm),
        onClick = onConfirm,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("confirm_manual_reschedule"),
    )
    SecondaryPillButton(
        text = stringResource(R.string.today_additional_back),
        onClick = onCancel,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("cancel_additional_selection"),
    )
}

@Composable
private fun ColumnScope.PlanContent(
    day: PlanDayState,
    tasks: Map<UUID, Task>,
    additionalTasks: List<Task>,
    selectingAdditionalTasks: Boolean,
    selectedAdditionalTaskIds: Set<UUID>,
    zoneId: ZoneId,
    planDate: LocalDate,
    onOutcome: (UUID, PlanItemOutcome, LocalDate?) -> Unit,
    onLateWakeup: () -> Unit,
    onBeginManualReschedule: () -> Unit,
    onToggleAdditionalTask: (UUID) -> Unit,
    onConfirmManualReschedule: () -> Unit,
    onCancelAdditionalSelection: () -> Unit,
) {
    if (selectingAdditionalTasks) {
        AdditionalTaskSelectionContent(
            tasks = additionalTasks,
            selected = selectedAdditionalTaskIds,
            onToggle = onToggleAdditionalTask,
            onConfirm = onConfirmManualReschedule,
            onCancel = onCancelAdditionalSelection,
        )
        return
    }
    Text(stringResource(R.string.today_plan_title), style = MaterialTheme.typography.titleLarge)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SecondaryPillButton(
            text = stringResource(R.string.today_late_wakeup),
            onClick = onLateWakeup,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("late_wakeup"),
        )
        SecondaryPillButton(
            text = stringResource(R.string.today_manual_reschedule),
            onClick = onBeginManualReschedule,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("manual_reschedule"),
        )
    }
    val formatter = DateTimeFormatter.ofPattern("HH:mm")
    var pendingDefer by remember { mutableStateOf<UUID?>(null) }
    val (executable, history) = day.items.partition { it.outcome == PlanItemOutcome.UNMARKED }
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(executable, key = { it.taskId }) { item ->
            PlanItemCard(
                item = item,
                tasks = tasks,
                zoneId = zoneId,
                formatter = formatter,
                onOutcome = onOutcome,
                onDefer = { pendingDefer = item.taskId },
            )
        }
        if (history.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.today_history_title),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            items(history, key = { "history_${it.taskId}" }) { item ->
                PlanItemCard(
                    item = item,
                    tasks = tasks,
                    zoneId = zoneId,
                    formatter = formatter,
                    onOutcome = onOutcome,
                    onDefer = { pendingDefer = item.taskId },
                )
            }
        }
    }

    pendingDefer?.let { taskId ->
        DeferDialog(
            planDate = planDate,
            onConfirm = { date ->
                onOutcome(taskId, PlanItemOutcome.DEFERRED, date)
                pendingDefer = null
            },
            onDismiss = { pendingDefer = null },
        )
    }
}

@Composable
private fun PlanItemCard(
    item: dev.neolevel.attention.domain.plan.PlanItem,
    tasks: Map<UUID, Task>,
    zoneId: ZoneId,
    formatter: DateTimeFormatter,
    onOutcome: (UUID, PlanItemOutcome, LocalDate?) -> Unit,
    onDefer: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            val time = item.start?.atZone(zoneId)?.format(formatter)?.let { start ->
                "$start–${item.end?.atZone(zoneId)?.format(formatter)}"
            } ?: stringResource(R.string.today_without_time_short)
            val title = tasks[item.taskId]?.title ?: stringResource(R.string.today_task_unavailable)
            Text(
                text = "$time · $title",
                style = MaterialTheme.typography.titleMedium,
            )
            OutcomeLabel(item)
            OutcomeActions(
                item = item,
                onOutcome = onOutcome,
                onDefer = onDefer,
            )
        }
    }
}

@Composable
private fun OutcomeLabel(item: dev.neolevel.attention.domain.plan.PlanItem) {
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
    val text = when (item.outcome) {
        PlanItemOutcome.UNMARKED -> null
        PlanItemOutcome.COMPLETED -> stringResource(R.string.today_outcome_completed)
        PlanItemOutcome.SKIPPED -> stringResource(R.string.today_outcome_skipped)
        PlanItemOutcome.DEFERRED -> item.deferredToDate?.let {
            stringResource(R.string.today_outcome_deferred_to, it.format(dateFormatter))
        } ?: stringResource(R.string.today_outcome_deferred_inbox)
    }
    if (text != null) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun OutcomeActions(
    item: dev.neolevel.attention.domain.plan.PlanItem,
    onOutcome: (UUID, PlanItemOutcome, LocalDate?) -> Unit,
    onDefer: () -> Unit,
) {
    when (item.outcome) {
        PlanItemOutcome.UNMARKED -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(
                onClick = { onOutcome(item.taskId, PlanItemOutcome.COMPLETED, null) },
                modifier = Modifier.testTag("complete_${item.taskId}"),
            ) {
                Text(stringResource(R.string.today_mark_completed))
            }
            TextButton(onClick = { onOutcome(item.taskId, PlanItemOutcome.SKIPPED, null) }) {
                Text(stringResource(R.string.today_mark_skipped))
            }
            TextButton(onClick = onDefer) {
                Text(stringResource(R.string.today_mark_defer))
            }
        }
        PlanItemOutcome.COMPLETED, PlanItemOutcome.SKIPPED -> {
            TextButton(onClick = { onOutcome(item.taskId, PlanItemOutcome.UNMARKED, null) }) {
                Text(stringResource(R.string.today_unmark))
            }
        }
        PlanItemOutcome.DEFERRED -> Unit
    }
}

@Composable
private fun DeferDialog(
    planDate: LocalDate,
    onConfirm: (LocalDate?) -> Unit,
    onDismiss: () -> Unit,
) {
    var dateInput by rememberSaveable { mutableStateOf("") }
    var showError by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.today_defer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.today_defer_message))
                OutlinedTextField(
                    value = dateInput,
                    onValueChange = {
                        dateInput = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.task_due_date_hint)) },
                    isError = showError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("defer_date_input"),
                )
                if (showError) {
                    Text(
                        text = stringResource(R.string.today_defer_date_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = parseDeferDate(dateInput, planDate)
                    if (dateInput.isBlank() || parsed != null) {
                        onConfirm(parsed)
                    } else {
                        showError = true
                    }
                },
                modifier = Modifier.testTag("defer_confirm"),
            ) {
                Text(stringResource(R.string.today_defer_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

@Composable
private fun DraftDeferDateDialog(
    planDate: LocalDate,
    initialDate: LocalDate?,
    onConfirm: (LocalDate?) -> Unit,
    onDismiss: () -> Unit,
) {
    val formatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
    var dateInput by rememberSaveable { mutableStateOf(initialDate?.format(formatter).orEmpty()) }
    var showError by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.today_draft_defer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.today_draft_defer_message))
                OutlinedTextField(
                    value = dateInput,
                    onValueChange = {
                        dateInput = it
                        showError = false
                    },
                    label = { Text(stringResource(R.string.task_due_date_hint)) },
                    isError = showError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("draft_defer_date_input"),
                )
                if (showError) {
                    Text(
                        text = stringResource(R.string.today_defer_date_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = parseDeferDate(dateInput, planDate)
                    if (dateInput.isBlank() || parsed != null) {
                        onConfirm(parsed)
                    } else {
                        showError = true
                    }
                },
                modifier = Modifier.testTag("draft_defer_confirm"),
            ) {
                Text(stringResource(R.string.today_draft_defer_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

private fun parseDeferDate(input: String, planDate: LocalDate): LocalDate? {
    if (input.isBlank()) return null
    val parsed = runCatching {
        LocalDate.parse(input.trim(), DateTimeFormatter.ofPattern("dd.MM.uuuu"))
    }.getOrNull() ?: return null
    return parsed.takeIf { it.isAfter(planDate) }
}

@Composable
private fun PlanResultContent(
    result: PlanningResult,
    tasks: Map<UUID, Task>,
    zoneId: ZoneId,
    editable: Boolean,
    onMoveUp: (UUID) -> Unit,
    onMoveDown: (UUID) -> Unit,
    pins: Set<UUID> = emptySet(),
    onTogglePin: ((UUID) -> Unit)? = null,
    onEditTime: ((UUID) -> Unit)? = null,
    onRemove: ((UUID) -> Unit)? = null,
    deferDates: Map<UUID, LocalDate> = emptyMap(),
    onEditDeferDate: ((UUID) -> Unit)? = null,
) {
    val formatter = DateTimeFormatter.ofPattern("HH:mm")
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("plan_result_list"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (result.blocks.isEmpty()) {
            item {
                Text(stringResource(R.string.today_no_blocks), style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(result.blocks, key = { it.taskId }) { block ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        val start = block.start.atZone(zoneId).format(formatter)
                        val end = block.end.atZone(zoneId).format(formatter)
                        val warningText = block.warnings.map { stringResource(it.textRes()) }
                            .joinToString()
                        Text(
                            "$start–$end · " +
                                (tasks[block.taskId]?.title
                                    ?: stringResource(R.string.today_task_unavailable)),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (warningText.isNotEmpty()) {
                            Text(
                                text = warningText,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    if (editable) {
                        Column(horizontalAlignment = Alignment.End) {
                            if (!block.pinned) {
                                Row {
                                    TextButton(onClick = { onMoveUp(block.taskId) }) {
                                        Text("↑", style = MaterialTheme.typography.titleLarge)
                                    }
                                    TextButton(onClick = { onMoveDown(block.taskId) }) {
                                        Text("↓", style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                            }
                            Row {
                                onTogglePin?.let { toggle ->
                                    TextButton(
                                        onClick = { toggle(block.taskId) },
                                        modifier = Modifier.testTag("pin_${block.taskId}"),
                                    ) {
                                        Text(
                                            stringResource(
                                                if (block.taskId in pins) R.string.today_unpin else R.string.today_pin,
                                            ),
                                        )
                                    }
                                }
                                onEditTime?.let { editTime ->
                                    TextButton(
                                        onClick = { editTime(block.taskId) },
                                        modifier = Modifier.testTag("time_${block.taskId}"),
                                    ) {
                                        Text(stringResource(R.string.today_edit_time))
                                    }
                                }
                                onRemove?.let { remove ->
                                    TextButton(
                                        onClick = { remove(block.taskId) },
                                        modifier = Modifier.testTag("remove_${block.taskId}"),
                                    ) {
                                        Text(stringResource(R.string.today_remove_task))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (result.withoutTime.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.today_without_time, result.withoutTime.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (result.proposedToMove.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.today_move_proposed, result.proposedToMove.size),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            items(result.proposedToMove, key = { "move_${it.taskId}" }) { placement ->
                val title = tasks[placement.taskId]?.title
                    ?: stringResource(R.string.today_task_unavailable)
                val reason = stringResource(placement.reason.textRes())
                val deferDate = deferDates[placement.taskId]
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = if (deferDate == null) {
                                    stringResource(R.string.today_move_destination_inbox, reason)
                                } else {
                                    stringResource(
                                        R.string.today_move_destination_date,
                                        reason,
                                        deferDate.format(dateFormatter),
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        onEditDeferDate?.let { editDate ->
                            val chooseDateDescription = stringResource(
                                R.string.today_move_choose_date_for,
                                title,
                            )
                            TextButton(
                                onClick = { editDate(placement.taskId) },
                                modifier = Modifier
                                    .semantics { contentDescription = chooseDateDescription }
                                    .testTag("draft_defer_date_${placement.taskId}"),
                            ) {
                                Text(stringResource(R.string.today_move_choose_date))
                            }
                        }
                    }
                }
            }
        }
        if (result.conflicts.isNotEmpty()) {
            item {
                val conflictText = result.conflicts.map { stringResource(it.reason.textRes()) }
                    .joinToString()
                Text(
                    text = conflictText,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun Task.selectionDetails(): String {
    val parts = mutableListOf<String>()
    durationMinutes?.let { parts += stringResource(R.string.task_duration_value, it) }
    dueAt?.let {
        parts += stringResource(
            R.string.task_due_value,
            it.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm")),
        )
    }
    scheduledDate?.let {
        parts += stringResource(R.string.task_scheduled_value, it.format(DateTimeFormatter.ofPattern("dd.MM.uuuu")))
    }
    return parts.joinToString(" · ")
}

@Composable
private fun Message.asText(): String = when (this) {
    Message.SELECT_TASKS -> stringResource(R.string.today_message_select)
    Message.PLAN_ALREADY_ACTIVE -> stringResource(R.string.today_message_active)
    Message.NO_DRAFT -> stringResource(R.string.today_message_no_draft)
    Message.STALE -> stringResource(R.string.today_message_stale)
    Message.EXPIRED -> stringResource(R.string.today_message_expired)
    Message.INVALID -> stringResource(R.string.today_message_invalid)
    Message.ACCEPTED -> stringResource(R.string.today_message_accepted)
    Message.ALREADY_ACCEPTED -> stringResource(R.string.today_message_already)
    Message.CANCELLED -> stringResource(R.string.today_message_cancelled)
    Message.OUTCOME_APPLIED -> stringResource(R.string.today_message_outcome)
    Message.OUTCOME_FAILED -> stringResource(R.string.today_message_outcome_failed)
    Message.CONFLICTS -> stringResource(R.string.today_message_conflicts)
    Message.WRITE_FAILED -> stringResource(R.string.today_message_write_failed)
    Message.NO_ACTIVE_PLAN -> stringResource(R.string.today_message_no_active_plan)
    Message.WINDOW_EXPIRED -> stringResource(R.string.today_message_window_expired)
}

private fun PlanningReason.textRes(): Int = when (this) {
    PlanningReason.NO_DURATION -> R.string.today_reason_no_duration
    PlanningReason.NO_CAPACITY -> R.string.today_reason_no_capacity
    PlanningReason.DUE_MISSED -> R.string.today_reason_due_missed
    PlanningReason.PIN_NEEDS_REVIEW -> R.string.today_reason_pin_review
    PlanningReason.PIN_OVERLAP -> R.string.today_reason_pin_overlap
}

private val errorMessages = setOf(
    Message.PLAN_ALREADY_ACTIVE,
    Message.NO_DRAFT,
    Message.STALE,
    Message.EXPIRED,
    Message.INVALID,
    Message.OUTCOME_FAILED,
    Message.CONFLICTS,
    Message.WRITE_FAILED,
    Message.NO_ACTIVE_PLAN,
    Message.WINDOW_EXPIRED,
)