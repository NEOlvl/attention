package dev.neolevel.attention.ui.results

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.neolevel.attention.AppContainer
import dev.neolevel.attention.R
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.PlanItem
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import dev.neolevel.attention.ui.theme.AppCard
import dev.neolevel.attention.ui.theme.EmptyState
import dev.neolevel.attention.ui.theme.SecondaryPillButton
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultsRoute(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val effectiveDate by produceState<LocalDate?>(initialValue = null) {
        value = container.effectiveToday()
    }
    val date = effectiveDate ?: return
    val viewModel: ResultsViewModel = viewModel(
        key = "results-$date",
        factory = viewModelFactory {
            initializer {
                ResultsViewModel(
                    date = date,
                    observePlanDay = { container.observePlanDay(it) },
                    loadTask = { container.getTask(it) },
                    setOutcome = { planId, taskId, outcome, deferredToDate ->
                        container.setPlanItemOutcome(planId, taskId, outcome, deferredToDate)
                    },
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        viewModel.refreshTasks()
    }
    ResultsScreen(
        state = state,
        zoneId = state.plan?.zoneId ?: container.zoneId,
        onSelectDate = viewModel::selectDate,
        onApplyOutcome = viewModel::applyOutcome,
        onConsumeMessage = viewModel::consumeMessage,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultsScreen(
    state: ResultsUiState,
    zoneId: ZoneId,
    onSelectDate: (LocalDate) -> Unit,
    onApplyOutcome: (UUID, PlanItemOutcome, LocalDate?) -> Unit,
    onConsumeMessage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val outcomeAppliedText = stringResource(R.string.results_outcome_applied)
    val outcomeFailedText = stringResource(R.string.results_outcome_failed)
    LaunchedEffect(state.message) {
        when (state.message) {
            ResultsMessage.OUTCOME_APPLIED -> snackbarHostState.showSnackbar(outcomeAppliedText)
            ResultsMessage.OUTCOME_FAILED -> snackbarHostState.showSnackbar(outcomeFailedText)
            null -> Unit
        }
        if (state.message != null) onConsumeMessage()
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.nav_results),
                        modifier = Modifier.semantics { heading() },
                    )
                },
            )
        },
    ) { innerPadding ->
        when {
            !state.isLoaded -> Box(modifier = Modifier.fillMaxSize().padding(innerPadding))
            state.plan == null -> Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp),
            ) {
                ResultsDateSelector(
                    date = state.date,
                    onSelectDate = onSelectDate,
                )
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        title = stringResource(R.string.results_empty),
                        modifier = Modifier.testTag("results_empty"),
                    )
                }
            }
            else -> ResultsContent(
                state = state,
                zoneId = zoneId,
                onSelectDate = onSelectDate,
                onApplyOutcome = onApplyOutcome,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }
}

@Composable
private fun ResultsContent(
    state: ResultsUiState,
    zoneId: ZoneId,
    onSelectDate: (LocalDate) -> Unit,
    onApplyOutcome: (UUID, PlanItemOutcome, LocalDate?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
    var deferTaskId by remember { mutableStateOf<UUID?>(null) }
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(16.dp)
            .testTag("results_list"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "date_selector") {
            ResultsDateSelector(
                date = state.date,
                onSelectDate = onSelectDate,
            )
        }
        item(key = "date") {
            Text(
                text = stringResource(R.string.results_plan_date, state.date.format(dateFormatter)),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        if (state.sections.isEmpty()) {
            item(key = "no_items") {
                Text(
                    text = stringResource(R.string.results_no_items),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        state.sections.forEach { section ->
            item(key = "section_${section.outcome.name}") {
                Text(
                    text = stringResource(
                        R.string.results_section_count,
                        stringResource(section.outcome.titleRes()),
                        section.items.size,
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .semantics { heading() }
                        .testTag("results_section_${section.outcome.name}"),
                )
            }
            items(section.items, key = { it.taskId }) { item ->
                ResultItemCard(
                    item = item,
                    task = state.tasksById[item.taskId],
                    zoneId = zoneId,
                    onApplyOutcome = { outcome ->
                        onApplyOutcome(item.taskId, outcome, null)
                    },
                    onDefer = { deferTaskId = item.taskId },
                )
            }
        }
    }
    deferTaskId?.let { taskId ->
        ResultsDeferDialog(
            planDate = state.plan?.date ?: state.date,
            onConfirm = { deferredToDate ->
                onApplyOutcome(taskId, PlanItemOutcome.DEFERRED, deferredToDate)
                deferTaskId = null
            },
            onDismiss = { deferTaskId = null },
        )
    }
}

@Composable
private fun ResultsDateSelector(
    date: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val formatter = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)
    var dateInput by rememberSaveable(date) { mutableStateOf(date.format(formatter)) }
    var showError by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = dateInput,
                onValueChange = {
                    dateInput = it
                    showError = false
                },
                label = { Text(stringResource(R.string.results_date_label)) },
                isError = showError,
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("results_date_input"),
            )
            SecondaryPillButton(
                text = stringResource(R.string.results_show_date),
                onClick = {
                    val parsed = runCatching { LocalDate.parse(dateInput, formatter) }.getOrNull()
                    if (parsed == null) {
                        showError = true
                    } else {
                        onSelectDate(parsed)
                    }
                },
                modifier = Modifier.testTag("results_date_apply"),
            )
        }
        if (showError) {
            Text(
                text = stringResource(R.string.results_date_error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun ResultItemCard(
    item: PlanItem,
    task: Task?,
    zoneId: ZoneId,
    onApplyOutcome: (PlanItemOutcome) -> Unit,
    onDefer: () -> Unit,
) {
    val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    val dateFormatter = DateTimeFormatter.ofPattern("dd.MM.uuuu")
    val time = if (item.start != null && item.end != null) {
        val start = item.start.atZone(zoneId).format(timeFormatter)
        val end = item.end.atZone(zoneId).format(timeFormatter)
        "$start–$end"
    } else {
        stringResource(R.string.today_without_time_short)
    }
    val outcomeText = when (item.outcome) {
        PlanItemOutcome.COMPLETED -> stringResource(R.string.today_outcome_completed)
        PlanItemOutcome.SKIPPED -> stringResource(R.string.today_outcome_skipped)
        PlanItemOutcome.UNMARKED -> stringResource(R.string.results_unmarked)
        PlanItemOutcome.DEFERRED -> item.deferredToDate?.let {
            stringResource(R.string.today_outcome_deferred_to, it.format(dateFormatter))
        } ?: stringResource(R.string.today_outcome_deferred_inbox)
    }
    val title = task?.title ?: stringResource(R.string.today_task_unavailable)
    val completedDescription = stringResource(R.string.results_action_completed, title)
    val skippedDescription = stringResource(R.string.results_action_skipped, title)
    val deferDescription = stringResource(R.string.results_action_defer, title)
    AppCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("results_item_${item.taskId}"),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "$time · $title",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = outcomeText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.outcome == PlanItemOutcome.UNMARKED || item.outcome == PlanItemOutcome.SKIPPED) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (item.outcome == PlanItemOutcome.UNMARKED) {
                        TextButton(
                            onClick = { onApplyOutcome(PlanItemOutcome.COMPLETED) },
                            modifier = Modifier
                                .semantics {
                                    contentDescription = completedDescription
                                }
                                .testTag("results_complete_${item.taskId}"),
                        ) {
                            Text(stringResource(R.string.today_mark_completed))
                        }
                        TextButton(
                            onClick = { onApplyOutcome(PlanItemOutcome.SKIPPED) },
                            modifier = Modifier
                                .semantics {
                                    contentDescription = skippedDescription
                                }
                                .testTag("results_skip_${item.taskId}"),
                        ) {
                            Text(stringResource(R.string.today_mark_skipped))
                        }
                    }
                    TextButton(
                        onClick = onDefer,
                        modifier = Modifier
                            .semantics {
                                contentDescription = deferDescription
                            }
                            .testTag("results_defer_${item.taskId}"),
                    ) {
                        Text(stringResource(R.string.today_mark_defer))
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultsDeferDialog(
    planDate: LocalDate,
    onConfirm: (LocalDate?) -> Unit,
    onDismiss: () -> Unit,
) {
    var dateInput by rememberSaveable { mutableStateOf("") }
    var showError by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.results_defer_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.results_defer_message))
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
                        .testTag("results_defer_date_input"),
                )
                if (showError) {
                    Text(
                        text = stringResource(R.string.results_defer_date_error),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val parsed = parseResultsDeferDate(dateInput, planDate)
                    if (dateInput.isBlank() || parsed != null) {
                        onConfirm(parsed)
                    } else {
                        showError = true
                    }
                },
                modifier = Modifier.testTag("results_defer_confirm"),
            ) {
                Text(stringResource(R.string.results_defer_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}

private fun parseResultsDeferDate(input: String, planDate: LocalDate): LocalDate? {
    if (input.isBlank()) return null
    val formatter = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)
    val parsed = runCatching { LocalDate.parse(input, formatter) }.getOrNull() ?: return null
    return parsed.takeIf { it.isAfter(planDate) }
}

private fun PlanItemOutcome.titleRes(): Int = when (this) {
    PlanItemOutcome.COMPLETED -> R.string.today_outcome_completed
    PlanItemOutcome.SKIPPED -> R.string.today_outcome_skipped
    PlanItemOutcome.DEFERRED -> R.string.today_outcome_deferred
    PlanItemOutcome.UNMARKED -> R.string.results_unmarked
}
