package dev.neolevel.attention.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import dev.neolevel.attention.AppContainer
import dev.neolevel.attention.R
import dev.neolevel.attention.ui.inbox.InboxRoute
import dev.neolevel.attention.ui.inbox.TaskEditorRoute
import dev.neolevel.attention.ui.onboarding.OnboardingRoute
import dev.neolevel.attention.ui.results.ResultsRoute
import dev.neolevel.attention.ui.settings.SettingsRoute
import dev.neolevel.attention.ui.today.DashboardRoute
import dev.neolevel.attention.ui.today.TodayRoute
import java.util.UUID

private enum class AppTab(val tag: String, val labelRes: Int, val icon: ImageVector) {
    TODAY("nav_today", R.string.nav_today, Icons.Filled.Home),
    TASKS("nav_inbox", R.string.nav_tasks, Icons.Filled.List),
    PLAN("nav_plan", R.string.nav_plan, Icons.Filled.DateRange),
    RESULTS("nav_results", R.string.nav_results, Icons.Filled.CheckCircle),
}

@Composable
fun AttentionApp(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    var tabName by rememberSaveable { mutableStateOf(AppTab.TODAY.name) }
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var editorTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    val tab = AppTab.entries.firstOrNull { it.name == tabName } ?: AppTab.TODAY

    // После пересоздания редактор не восстанавливаем: это временный поток поверх раздела.
    var restorationChecked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!restorationChecked) {
            restorationChecked = true
            editorOpen = false
        }
    }

    val onboardingCompleted by container.observeOnboardingCompleted().collectAsState(initial = null)
    when (onboardingCompleted) {
        null -> return
        false -> {
            LaunchedEffect(Unit) {
                settingsOpen = false
                editorOpen = false
                editorTaskId = null
                tabName = AppTab.TODAY.name
            }
            OnboardingRoute(container = container)
            return
        }
        true -> Unit
    }

    if (settingsOpen) {
        SettingsRoute(container = container, onClose = { settingsOpen = false })
        return
    }

    if (editorOpen) {
        TaskEditorRoute(
            container = container,
            taskId = editorTaskId?.let(UUID::fromString),
            onClose = { editorOpen = false },
        )
        return
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { item ->
                    NavigationBarItem(
                        selected = tab == item,
                        onClick = { tabName = item.name },
                        icon = {
                            Icon(
                                item.icon,
                                contentDescription = null,
                            )
                        },
                        label = { Text(stringResource(item.labelRes)) },
                        alwaysShowLabel = true,
                        modifier = Modifier.testTag(item.tag),
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            when (tab) {
                AppTab.TODAY -> DashboardRoute(
                    container = container,
                    onOpenPlan = { tabName = AppTab.PLAN.name },
                    onOpenSettings = { settingsOpen = true },
                )
                AppTab.TASKS -> InboxRoute(
                    container = container,
                    onAdd = {
                        editorTaskId = null
                        editorOpen = true
                    },
                    onEdit = {
                        editorTaskId = it.toString()
                        editorOpen = true
                    },
                )
                AppTab.PLAN -> TodayRoute(container = container)
                AppTab.RESULTS -> ResultsRoute(container = container)
            }
        }
    }
}
