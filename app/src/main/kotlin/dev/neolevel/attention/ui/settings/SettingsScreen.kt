package dev.neolevel.attention.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import dev.neolevel.attention.AppContainer
import dev.neolevel.attention.R
import dev.neolevel.attention.domain.settings.DayWindow
import dev.neolevel.attention.domain.settings.ThemePreference
import dev.neolevel.attention.ui.theme.AppCard
import dev.neolevel.attention.ui.theme.DestructiveQuietAction
import dev.neolevel.attention.ui.theme.SecondaryPillButton
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(
    container: AppContainer,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val theme by container.observeThemePreference()
        .collectAsState(initial = ThemePreference.SYSTEM)
    val dayWindow by container.observeDayWindow()
        .collectAsState(initial = null)
    val timeZone by container.observeTimeZone()
        .collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    SettingsScreen(
        theme = theme,
        dayWindow = dayWindow,
        timeZone = timeZone,
        deviceZoneId = ZoneId.systemDefault(),
        onSelectTheme = { scope.launch { container.setThemePreference(it) } },
        onSaveDayWindow = { container.setDayWindow(it) },
        onSaveTimeZone = { container.setTimeZone(it) },
        onResetLocalData = { container.resetLocalData() },
        onClose = onClose,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    theme: ThemePreference,
    dayWindow: DayWindow?,
    timeZone: ZoneId?,
    deviceZoneId: ZoneId,
    onSelectTheme: (ThemePreference) -> Unit,
    onSaveDayWindow: suspend (DayWindow) -> Unit,
    onSaveTimeZone: suspend (ZoneId) -> Unit,
    onResetLocalData: suspend () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var startInput by rememberSaveable { mutableStateOf("") }
    var endInput by rememberSaveable { mutableStateOf("") }
    var windowError by rememberSaveable { mutableStateOf(false) }
    var windowInitialized by rememberSaveable { mutableStateOf(false) }
    var zoneInput by rememberSaveable { mutableStateOf("") }
    var zoneError by rememberSaveable { mutableStateOf(false) }
    var zoneInitialized by rememberSaveable { mutableStateOf(false) }
    var resetDialogOpen by rememberSaveable { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val windowSavedMessage = stringResource(R.string.settings_window_saved)
    val windowSaveErrorMessage = stringResource(R.string.settings_window_save_error)
    val zoneSavedMessage = stringResource(R.string.settings_timezone_saved)
    val zoneSaveErrorMessage = stringResource(R.string.settings_timezone_save_error)
    val resetErrorMessage = stringResource(R.string.settings_reset_error)
    LaunchedEffect(dayWindow) {
        val loaded = dayWindow
        if (!windowInitialized && loaded != null) {
            startInput = minuteText(loaded.startMinuteOfDay)
            endInput = minuteText(loaded.endMinuteOfDay)
            windowInitialized = true
        }
    }
    LaunchedEffect(timeZone) {
        val loaded = timeZone
        if (!zoneInitialized && loaded != null) {
            zoneInput = loaded.id
            zoneInitialized = true
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = { TextButton(onClick = onClose, modifier = Modifier.testTag("settings_close")) { Text(stringResource(R.string.settings_back)) } },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_list")
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.settings_theme_title), style = MaterialTheme.typography.titleMedium)
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ThemePreference.entries.forEach { preference ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = theme == preference,
                                    onClick = { onSelectTheme(preference) },
                                    role = Role.RadioButton,
                                )
                                .testTag("theme_${preference.name.lowercase()}"),
                        ) {
                            RadioButton(
                                selected = theme == preference,
                                onClick = null,
                            )
                            Text(stringResource(preference.labelRes()), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            Text(stringResource(R.string.settings_timezone_title), style = MaterialTheme.typography.titleMedium)
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = zoneInput,
                        onValueChange = { zoneInput = it; zoneError = false },
                        label = { Text(stringResource(R.string.settings_timezone_label)) },
                        singleLine = true,
                        isError = zoneError,
                        modifier = Modifier.fillMaxWidth().testTag("timezone_input"),
                    )
                    if (zoneError) {
                        Text(
                            stringResource(R.string.settings_timezone_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    SecondaryPillButton(
                        text = stringResource(R.string.settings_timezone_device, deviceZoneId.id),
                        onClick = { zoneInput = deviceZoneId.id; zoneError = false },
                        modifier = Modifier.testTag("timezone_device"),
                    )
                    SecondaryPillButton(
                        text = stringResource(R.string.settings_timezone_save),
                        onClick = {
                            val parsed = parseZoneId(zoneInput)
                            if (parsed == null) {
                                zoneError = true
                            } else {
                                scope.launch {
                                    try {
                                        onSaveTimeZone(parsed)
                                        snackbarHostState.showSnackbar(zoneSavedMessage)
                                    } catch (error: Exception) {
                                        if (error is CancellationException) throw error
                                        snackbarHostState.showSnackbar(zoneSaveErrorMessage)
                                    }
                                }
                            }
                        },
                        modifier = Modifier.testTag("timezone_save"),
                    )
                }
            }
            Text(stringResource(R.string.settings_window_title), style = MaterialTheme.typography.titleMedium)
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startInput,
                        onValueChange = { startInput = it; windowError = false },
                        label = { Text(stringResource(R.string.settings_window_start)) },
                        singleLine = true,
                        isError = windowError,
                        modifier = Modifier.fillMaxWidth().testTag("window_start_input"),
                    )
                    OutlinedTextField(
                        value = endInput,
                        onValueChange = { endInput = it; windowError = false },
                        label = { Text(stringResource(R.string.settings_window_end)) },
                        singleLine = true,
                        isError = windowError,
                        modifier = Modifier.fillMaxWidth().testTag("window_end_input"),
                    )
                    if (windowError) {
                        Text(
                            stringResource(R.string.settings_window_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    SecondaryPillButton(
                        text = stringResource(R.string.settings_window_save),
                        onClick = {
                            val parsed = parseWindow(startInput, endInput)
                            if (parsed == null) {
                                windowError = true
                            } else {
                                scope.launch {
                                    try {
                                        onSaveDayWindow(parsed)
                                        snackbarHostState.showSnackbar(windowSavedMessage)
                                    } catch (error: Exception) {
                                        if (error is CancellationException) throw error
                                        snackbarHostState.showSnackbar(windowSaveErrorMessage)
                                    }
                                }
                            }
                        },
                        modifier = Modifier.testTag("window_save"),
                    )
                }
            }
            Text(stringResource(R.string.settings_data_title), style = MaterialTheme.typography.titleMedium)
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_data_body), style = MaterialTheme.typography.bodyLarge)
                    DestructiveQuietAction(
                        text = stringResource(R.string.settings_reset_action),
                        onClick = { resetDialogOpen = true },
                        modifier = Modifier.testTag("reset_data_open"),
                    )
                }
            }
        }
    }
    if (resetDialogOpen) {
        AlertDialog(
            onDismissRequest = { if (!resetting) resetDialogOpen = false },
            title = { Text(stringResource(R.string.settings_reset_title)) },
            text = { Text(stringResource(R.string.settings_reset_message)) },
            confirmButton = {
                TextButton(
                    enabled = !resetting,
                    onClick = {
                        if (!resetting) {
                            resetting = true
                            scope.launch {
                                try {
                                    onResetLocalData()
                                } catch (error: Exception) {
                                    if (error is CancellationException) throw error
                                    resetting = false
                                    resetDialogOpen = false
                                    snackbarHostState.showSnackbar(resetErrorMessage)
                                }
                            }
                        }
                    },
                    modifier = Modifier.testTag("reset_data_confirm"),
                ) { Text(stringResource(R.string.settings_reset_confirm)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { resetDialogOpen = false },
                    enabled = !resetting,
                    modifier = Modifier.testTag("reset_data_cancel"),
                ) { Text(stringResource(R.string.settings_reset_cancel)) }
            },
        )
    }
}

private fun parseZoneId(input: String): ZoneId? =
    runCatching { ZoneId.of(input.trim()) }.getOrNull()

private fun minuteText(minute: Int): String = "%02d:%02d".format(minute / 60, minute % 60)

private fun parseWindow(startInput: String, endInput: String): DayWindow? {
    val start = parseMinute(startInput) ?: return null
    val end = parseMinute(endInput) ?: return null
    return runCatching { DayWindow(start, end) }.getOrNull()
}

private fun parseMinute(input: String): Int? {
    val match = Regex("([01][0-9]|2[0-3]):([0-5][0-9])").matchEntire(input) ?: return null
    return match.groupValues[1].toInt() * 60 + match.groupValues[2].toInt()
}

private fun ThemePreference.labelRes(): Int = when (this) {
    ThemePreference.SYSTEM -> R.string.settings_theme_system
    ThemePreference.LIGHT -> R.string.settings_theme_light
    ThemePreference.DARK -> R.string.settings_theme_dark
}
