package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.saurlax.a13ngo.ui.resources.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

class WorkspaceHost(
    val notifications: (@Composable () -> Unit)? = null,
    val mobile: (@Composable (() -> Unit) -> Unit)? = null,
    val leave: (() -> Unit)? = null,
    val saveRealtimeModel: ((String) -> Unit)? = null,
    val appearanceChanged: ((NativeAppearance) -> Unit)? = null,
)

val LocalWorkspaceHost = staticCompositionLocalOf { WorkspaceHost() }

internal class ShareDelivery(val copy: (String) -> Unit, val send: ((String) -> Unit)? = null)

@Composable
internal fun GoHeader(title: StringResource, onBack: () -> Unit) =
    com.saurlax.a13ngo.ui.WorkspaceHeaderTitle(stringResource(title), onBack)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspaceDatePicker(value: LocalDate, dismiss: () -> Unit, update: (LocalDate) -> Unit) {
    val state = rememberDatePickerState(value.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(onDismissRequest = dismiss, confirmButton = {
        A13nTextButton(enabled = state.selectedDateMillis != null, onClick = {
            update(java.time.Instant.ofEpochMilli(requireNotNull(state.selectedDateMillis)).atZone(ZoneOffset.UTC).toLocalDate())
        }) { Text(stringResource(Res.string.action_ok)) }
    }, dismissButton = {
        A13nTextButton(dismiss) { Text(stringResource(Res.string.action_cancel)) }
    }) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkspaceTimePicker(value: LocalTime, dismiss: () -> Unit, update: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(value.hour, value.minute, is24Hour = true)
    AlertDialog(onDismissRequest = dismiss, text = { TimeInput(state) }, confirmButton = {
        A13nTextButton({ update(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(Res.string.action_ok)) }
    }, dismissButton = {
        A13nTextButton(dismiss) { Text(stringResource(Res.string.action_cancel)) }
    })
}

internal val LocalDesktopBack = staticCompositionLocalOf<MutableList<() -> Unit>?> { null }
