package dev.neolevel.attention.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.neolevel.attention.AppContainer
import dev.neolevel.attention.R
import dev.neolevel.attention.domain.settings.DayWindow
import dev.neolevel.attention.ui.theme.AppCard
import dev.neolevel.attention.ui.theme.PrimaryPillButton
import dev.neolevel.attention.ui.theme.SecondaryPillButton
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun OnboardingRoute(
    container: AppContainer,
    modifier: Modifier = Modifier,
) {
    val timeZone by container.observeTimeZone().collectAsState(initial = null)
    val dayWindow by container.observeDayWindow().collectAsState(initial = null)
    val zone = timeZone
    val window = dayWindow
    if (zone == null || window == null) return
    OnboardingScreen(
        initialZone = zone,
        initialWindow = window,
        deviceZoneId = ZoneId.systemDefault(),
        onComplete = { selectedZone, selectedWindow ->
            container.completeOnboarding(selectedZone, selectedWindow)
        },
        modifier = modifier,
    )
}

@Composable
fun OnboardingScreen(
    initialZone: ZoneId,
    initialWindow: DayWindow,
    deviceZoneId: ZoneId,
    onComplete: suspend (ZoneId, DayWindow) -> Unit,
    modifier: Modifier = Modifier,
) {
    var zoneInput by rememberSaveable { mutableStateOf(initialZone.id) }
    var startInput by rememberSaveable { mutableStateOf(minuteText(initialWindow.startMinuteOfDay)) }
    var endInput by rememberSaveable { mutableStateOf(minuteText(initialWindow.endMinuteOfDay)) }
    var zoneError by rememberSaveable { mutableStateOf(false) }
    var windowError by rememberSaveable { mutableStateOf(false) }
    var saving by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val saveErrorMessage = stringResource(R.string.onboarding_save_error)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("onboarding_list")
                .verticalScroll(rememberScrollState())
                .padding(innerPadding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.onboarding_title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.onboarding_purpose_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.onboarding_purpose_body), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.onboarding_control_body), style = MaterialTheme.typography.bodyLarge)
                }
            }
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.onboarding_privacy_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.onboarding_privacy_body), style = MaterialTheme.typography.bodyLarge)
                }
            }
            Text(stringResource(R.string.onboarding_window_title), style = MaterialTheme.typography.titleMedium)
            AppCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = zoneInput,
                        onValueChange = { zoneInput = it; zoneError = false },
                        label = { Text(stringResource(R.string.settings_timezone_label)) },
                        singleLine = true,
                        isError = zoneError,
                        modifier = Modifier.fillMaxWidth().testTag("onboarding_timezone_input"),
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
                        modifier = Modifier.testTag("onboarding_timezone_device"),
                        enabled = !saving,
                    )
                    OutlinedTextField(
                        value = startInput,
                        onValueChange = { startInput = it; windowError = false },
                        label = { Text(stringResource(R.string.settings_window_start)) },
                        singleLine = true,
                        isError = windowError,
                        modifier = Modifier.fillMaxWidth().testTag("onboarding_window_start_input"),
                    )
                    OutlinedTextField(
                        value = endInput,
                        onValueChange = { endInput = it; windowError = false },
                        label = { Text(stringResource(R.string.settings_window_end)) },
                        singleLine = true,
                        isError = windowError,
                        modifier = Modifier.fillMaxWidth().testTag("onboarding_window_end_input"),
                    )
                    if (windowError) {
                        Text(
                            stringResource(R.string.settings_window_error),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    PrimaryPillButton(
                        text = stringResource(R.string.onboarding_start),
                        onClick = {
                            val zone = parseZoneId(zoneInput)
                            val window = parseWindow(startInput, endInput)
                            zoneError = zone == null
                            windowError = window == null
                            if (zone != null && window != null && !saving) {
                                saving = true
                                scope.launch {
                                    try {
                                        onComplete(zone, window)
                                    } catch (error: Exception) {
                                        if (error is CancellationException) throw error
                                        saving = false
                                        snackbarHostState.showSnackbar(saveErrorMessage)
                                    }
                                }
                            }
                        },
                        modifier = Modifier.testTag("onboarding_start"),
                        enabled = !saving,
                    )
                }
            }
        }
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
