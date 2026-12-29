package com.saurlax.a13ngo

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun NativeMobilePage(api: ChatApi, openModels: () -> Unit) {
    val session = remember(api) { NativeMobileSession(api) }
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("live_mobile", Context.MODE_PRIVATE) }
    val locale = LocalConfiguration.current.locales[0]
    val language = when {
        locale.language == "zh" && locale.country in setOf("", "CN", "SG") -> "zh-CN"
        locale.language == "pt" && locale.country == "BR" -> "pt-BR"
        else -> locale.language
    }
    var models by remember(api) { mutableStateOf<List<MobileModel>?>(null) }
    var preferredModelId by remember(preferences) { mutableStateOf(preferences.getString("model_id", null)) }
    var playback by remember { mutableStateOf(false) }
    var floatingOverlay by remember(preferences) { mutableStateOf(preferences.getBoolean("floating_overlay", true)) }
    var hapticsEnabled by remember(preferences) { mutableStateOf(preferences.getBoolean("haptics_enabled", true)) }
    var modelMenu by remember { mutableStateOf(false) }
    var loading by remember(api) { mutableStateOf(true) }
    var refresh by remember(api) { mutableIntStateOf(0) }
    var issue by remember(api) { mutableStateOf<ChatIssue?>(null) }
    val selected = models?.firstOrNull { it.id == preferredModelId } ?: models?.firstOrNull()
    val idle = session.phase == MobilePhase.Idle
    val canEdit = idle && !loading

    LaunchedEffect(api, refresh) {
        loading = true
        issue = null
        try {
            chatRequest({ issue = it }) {
                models = api.mobileModels()
            }
        } finally {
            loading = false
        }
    }
    DisposableEffect(session) { onDispose { session.dispose() } }

    RefreshPanel(
        refreshing = refresh != 0 && loading,
        onRefresh = { if (canEdit) refresh++ },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (loading || session.phase == MobilePhase.Connecting || session.phase == MobilePhase.Closing) {
                AnimatedGoLogo(Modifier.size(72.dp))
            } else {
                Image(painterResource(R.drawable.a13n_logo), contentDescription = null, modifier = Modifier.size(72.dp))
            }
            val phaseEmoji = when {
                idle -> "🎙️"
                session.phase == MobilePhase.Permission -> "🔐"
                session.phase == MobilePhase.Connecting -> "🔄"
                session.phase == MobilePhase.Closing -> "👋"
                session.paused -> "⏸️"
                else -> "⚡"
            }
            Text(
                "$phaseEmoji " + stringResource(when {
                    idle -> R.string.chat_live_mobile
                    session.phase == MobilePhase.Live && session.paused -> R.string.mobile_paused
                    else -> session.phase.label
                }),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            if (selected != null) {
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(R.string.live_model), style = MaterialTheme.typography.titleSmall)
                        Box {
                            OutlinedButton(onClick = { modelMenu = true }, enabled = canEdit, modifier = Modifier.fillMaxWidth()) {
                                Text(selected.name)
                            }
                            DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                                models.orEmpty().forEach { model ->
                                    DropdownMenuItem(text = { Text(model.name) }, onClick = {
                                        preferredModelId = model.id
                                        preferences.edit().putString("model_id", model.id).apply()
                                        modelMenu = false
                                    })
                                }
                            }
                        }
                        Row(
                            Modifier.fillMaxWidth().toggleable(playback, enabled = canEdit, role = Role.Switch) { playback = it }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(stringResource(R.string.live_playback), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = playback, onCheckedChange = null, enabled = canEdit)
                        }
                        Row(
                            Modifier.fillMaxWidth().toggleable(floatingOverlay, enabled = canEdit, role = Role.Switch) { enabled ->
                                floatingOverlay = enabled
                                preferences.edit().putBoolean("floating_overlay", enabled).apply()
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.live_floating_overlay), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(R.string.live_floating_overlay_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(checked = floatingOverlay, onCheckedChange = null, enabled = canEdit)
                        }
                        Row(
                            Modifier.fillMaxWidth().toggleable(hapticsEnabled, enabled = canEdit, role = Role.Switch) { enabled ->
                                hapticsEnabled = enabled
                                preferences.edit().putBoolean("haptics_enabled", enabled).apply()
                            }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("📳 Haptic feedback", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Switch(checked = hapticsEnabled, onCheckedChange = null, enabled = canEdit)
                        }
                    }
                }
                Button(
                    enabled = !loading && session.phase != MobilePhase.Closing,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!idle) session.stop()
                        else {
                            issue = null
                            session.start(selected.id, playback, language)
                        }
                    },
                ) {
                    val label = when {
                        idle -> R.string.live_start
                        session.phase == MobilePhase.Live || session.phase == MobilePhase.Closing -> R.string.live_end
                        else -> android.R.string.cancel
                    }
                    Text(stringResource(label))
                }
            } else if (!loading && models?.isEmpty() == true) {
                Text(stringResource(R.string.live_models_empty), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (canEdit && models != null) {
                TextButton(onClick = openModels) { Text(stringResource(R.string.live_add)) }
            }
            issue?.let {
                ChatIssueText(it)
                if (models == null) TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.retry)) }
            }
            if (session.phase == MobilePhase.Live) {
                val paused = session.paused
                OutlinedButton(onClick = { session.setControlPaused(!paused) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(if (paused) R.string.mobile_resume else R.string.mobile_pause))
                }
            }
            if (session.reply.isNotBlank()) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Text("🤖 ${session.reply}", Modifier.fillMaxWidth().padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            session.issue?.let { ChatIssueText(ChatIssue(it)) }
        }
    }

}
