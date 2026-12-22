package com.saurlax.a13ngo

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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
internal fun NativeMobilePage(api: ChatApi, openModels: () -> Unit) {
    val session = remember(api) { NativeMobileSession(api) }
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val language = when {
        locale.language == "zh" && locale.country in setOf("", "CN", "SG") -> "zh-CN"
        locale.language == "pt" && locale.country == "BR" -> "pt-BR"
        else -> locale.language
    }
    var models by remember(api) { mutableStateOf<List<MobileModel>?>(null) }
    var selectedId by remember(api) { mutableStateOf<String?>(null) }
    var playback by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var accessibilityPrompt by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var loading by remember(api) { mutableStateOf(true) }
    var refresh by remember(api) { mutableIntStateOf(0) }
    var issue by remember(api) { mutableStateOf<ChatIssue?>(null) }
    val selected = models?.firstOrNull { it.id == selectedId }
    val idle = session.phase == MobilePhase.Idle
    val canEdit = idle && !checking && !loading

    LaunchedEffect(api, refresh) {
        loading = true
        issue = null
        try {
            chatRequest({ issue = it }) {
                val available = api.mobileModels()
                models = available
                if (available.none { it.id == selectedId }) selectedId = available.firstOrNull()?.id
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
            if (loading || checking || session.phase == MobilePhase.Connecting || session.phase == MobilePhase.Closing) {
                AnimatedGoLogo(Modifier.size(72.dp))
            } else {
                Image(painterResource(R.drawable.a13n_logo), contentDescription = null, modifier = Modifier.size(72.dp))
            }
            Text(
                stringResource(if (idle) R.string.chat_live_mobile else session.phase.label),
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
                                        selectedId = model.id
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
                    }
                }
                Button(
                    enabled = !checking && !loading && session.phase != MobilePhase.Closing,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!idle) session.stop()
                        else if (!checking) {
                            checking = true
                            issue = null
                            scope.launch {
                                try {
                                    chatRequest({ issue = it }) {
                                        if (api.mobileAccessibilityEnabled()) session.start(selected.id, playback, language)
                                        else accessibilityPrompt = true
                                    }
                                } finally {
                                    checking = false
                                }
                            }
                        }
                    },
                ) {
                    val label = when {
                        checking -> R.string.live_checking
                        idle -> R.string.live_start
                        session.phase == MobilePhase.Live || session.phase == MobilePhase.Closing -> R.string.live_end
                        else -> android.R.string.cancel
                    }
                    Text(stringResource(label))
                }
            } else if (!loading && models?.isEmpty() == true) {
                Text(stringResource(R.string.live_models_empty), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = openModels) { Text(stringResource(R.string.settings_models)) }
            }
            issue?.let {
                ChatIssueText(it)
                if (models == null) TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.retry)) }
            }
            session.issue?.let { ChatIssueText(ChatIssue(it)) }
        }
    }

    if (accessibilityPrompt) AlertDialog(
        onDismissRequest = { accessibilityPrompt = false },
        title = { Text(stringResource(R.string.live_enable_accessibility)) },
        text = { Text(stringResource(R.string.live_enable_accessibility_hint)) },
        dismissButton = {
            TextButton(onClick = { accessibilityPrompt = false }) { Text(stringResource(android.R.string.cancel)) }
        },
        confirmButton = {
            TextButton(onClick = {
                accessibilityPrompt = false
                scope.launch {
                    chatRequest({ issue = it }) {
                        if (!api.openMobileAccessibilitySettings()) issue = ChatIssue(R.string.mobile_access)
                    }
                }
            }) { Text(stringResource(R.string.live_open_accessibility)) }
        },
    )
}
