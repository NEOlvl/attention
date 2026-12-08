package dev.neolevel.attention.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.neolevel.attention.AppContainer
import dev.neolevel.attention.R
import dev.neolevel.attention.domain.model.Task
import dev.neolevel.attention.domain.plan.ObservePlanDay
import dev.neolevel.attention.domain.plan.PlanItemOutcome
import dev.neolevel.attention.ui.theme.AppCard
import dev.neolevel.attention.ui.theme.EmptyState
import dev.neolevel.attention.ui.theme.PrimaryPillButton
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

data class NextBlock(
    val title: String,
    val startText: String,
    val endText: String,
)

data class DashboardState(
    val loading: Boolean = true,
    val hasPlan: Boolean = false,
    val draftPending: Boolean = false,
    val unmarkedCount: Int = 0,
    val nextBlock: NextBlock? = null,
)

class DashboardViewModel(
    date: LocalDate,
    observePlanDay: ObservePlanDay,
    private val loadTask: suspend (UUID) -> Task?,
    private val now: () -> Instant,
    private val zoneId: ZoneId,
) : ViewModel() {
    private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    val state: StateFlow<DashboardState> = observePlanDay(date)
        .map { day ->
            val unmarked = day.items.filter { it.outcome == PlanItemOutcome.UNMARKED }
            val upcoming = unmarked
                .filter { it.start != null && it.end != null }
                .sortedBy { it.start }
                .firstOrNull { it.end!!.isAfter(now()) }
            val displayZone = day.plan?.zoneId ?: zoneId
            val next = upcoming?.let { item ->
                val title = loadTask(item.taskId)?.title ?: return@let null
                NextBlock(
                    title = title,
                    startText = item.start!!.atZone(displayZone).format(timeFormatter),
                    endText = item.end!!.atZone(displayZone).format(timeFormatter),
                )
            }
            DashboardState(
                loading = false,
                hasPlan = day.plan != null,
                draftPending = day.hasPendingDraft,
                unmarkedCount = unmarked.size,
                nextBlock = next,
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardState())
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardRoute(
    container: AppContainer,
    onOpenPlan: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val effectiveDate by produceState<LocalDate?>(initialValue = null) {
        value = container.effectiveToday()
    }
    val date = effectiveDate ?: return
    val viewModel: DashboardViewModel = viewModel(
        key = "dashboard-$date",
        factory = viewModelFactory {
            initializer {
                DashboardViewModel(
                    date = date,
                    observePlanDay = container.observePlanDay,
                    loadTask = { container.getTask(it) },
                    now = { container.now() },
                    zoneId = container.zoneId,
                )
            }
        },
    )
    val state by viewModel.state.collectAsStateWithLifecycle()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(R.string.nav_today),
                        modifier = Modifier.semantics { heading() },
                    )
                },
                actions = {
                    IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("open_settings")) {
                        Text("⚙")
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),
        ) {
            when {
                state.loading -> Unit
                state.draftPending -> Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = stringResource(R.string.dashboard_draft_pending),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    PrimaryPillButton(
                        text = stringResource(R.string.dashboard_open_plan),
                        onClick = onOpenPlan,
                    )
                }
                !state.hasPlan -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    EmptyState(
                        title = stringResource(R.string.dashboard_no_plan),
                        actionText = stringResource(R.string.dashboard_open_plan),
                        onAction = onOpenPlan,
                    )
                }
                else -> Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val next = state.nextBlock
                    if (next != null) {
                        AppCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.dashboard_next_block),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    R.string.dashboard_next_block_value,
                                    next.startText,
                                    next.endText,
                                    next.title,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    } else if (state.unmarkedCount == 0) {
                        AppCard(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = stringResource(R.string.dashboard_all_marked),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                    if (state.unmarkedCount > 0) {
                        Text(
                            text = stringResource(R.string.dashboard_unmarked_count, state.unmarkedCount),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                    PrimaryPillButton(
                        text = stringResource(R.string.dashboard_open_plan),
                        onClick = onOpenPlan,
                    )
                }
            }
        }
    }
}
