package com.saurlax.a13ngo.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.WorkspaceMark
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

enum class MobilePhase(internal val label: org.jetbrains.compose.resources.StringResource) {
    Idle(Res.string.live_start),
    Connecting(Res.string.live_connecting),
    Permission(Res.string.live_permission),
    Live(Res.string.live_active),
    Closing(Res.string.live_closing),
}

data class MobileModel(val id: String, val name: String)

@Composable
fun LiveMobilePage(
    models: List<MobileModel>?, selected: MobileModel?, choose: (String) -> Unit,
    loading: Boolean, refreshing: Boolean, refresh: () -> Unit, openModels: () -> Unit,
    phase: MobilePhase, paused: Boolean, reply: String,
    start: (String, Boolean) -> Unit, stop: () -> Unit, setPaused: (Boolean) -> Unit,
    animation: @Composable (Modifier) -> Unit, error: @Composable () -> Unit, sessionError: @Composable () -> Unit,
) {
    val idle = phase == MobilePhase.Idle
    val live = phase == MobilePhase.Live
    val canEdit = idle && !loading
    var playback by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    RefreshPanel(
        refreshing = refreshing,
        onRefresh = { if (canEdit) refresh() },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (loading || phase == MobilePhase.Connecting || phase == MobilePhase.Closing) {
                animation(Modifier.size(72.dp))
            } else {
                WorkspaceMark(Modifier.size(58.dp))
            }
            Text(
                stringResource(if (idle) Res.string.chat_live_mobile else if (paused && live) Res.string.mobile_paused else phase.label),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            if (selected != null) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(Res.string.live_model), style = MaterialTheme.typography.titleSmall)
                        Box {
                            OutlinedButton(onClick = { modelMenu = true }, enabled = canEdit, modifier = Modifier.fillMaxWidth()) {
                                Text(selected.name)
                            }
                            DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                                models.orEmpty().forEach { model ->
                                    DropdownMenuItem(text = { Text(model.name) }, onClick = {
                                        choose(model.id)
                                        modelMenu = false
                                    })
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().toggleable(playback, enabled = canEdit, role = Role.Switch) { playback = it }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(stringResource(Res.string.live_playback), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            WorkspaceSwitch(checked = playback, onCheckedChange = null, enabled = canEdit)
                        }
                    }
                }
                Button(
                    enabled = !loading && phase != MobilePhase.Closing,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { if (!idle) stop() else start(selected.id, playback) },
                ) {
                    val label = when {
                        idle -> Res.string.live_start
                        phase == MobilePhase.Live || phase == MobilePhase.Closing -> Res.string.live_end
                        else -> Res.string.action_cancel
                    }
                    Text(stringResource(label))
                }
            } else if (!loading && models?.isEmpty() == true) {
                Text(stringResource(Res.string.live_models_empty), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canEdit && models != null) {
                TextButton(onClick = openModels) { Text(stringResource(Res.string.live_add)) }
            }
            error()
            if (phase == MobilePhase.Live) {
                OutlinedButton(onClick = { setPaused(!paused) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (paused) Res.string.mobile_resume else Res.string.mobile_pause))
                }
            }
            if (reply.isNotBlank()) Text(reply)
            sessionError()
        }
    }

}
