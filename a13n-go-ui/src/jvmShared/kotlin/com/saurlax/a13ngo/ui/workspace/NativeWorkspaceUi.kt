package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.rowAction
import com.saurlax.a13ngo.ui.components.A13nSelect
import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.ChatControl
import com.saurlax.a13ngo.ui.ControlIcon
import com.saurlax.a13ngo.ui.WorkspaceThread
import com.saurlax.a13ngo.ui.LocalDesktopUi
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal enum class WorkspaceSection(val label: StringResource) {
    Inbox(Res.string.nav_inbox),
    Schedules(Res.string.nav_schedules),
    Mobile(Res.string.nav_mobile),
}

@Composable
internal fun NativeWorkspacePage(
    section: WorkspaceSection,
    api: WorkspaceApi,
    onBack: () -> Unit,
    onThread: (WorkspaceThread) -> Unit,
    addRealtime: (() -> Unit)?,
) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        GoHeader(section.label, onBack)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().weight(1f)) {
            when (section) {
                WorkspaceSection.Inbox -> NativeInbox(api, onThread)
                WorkspaceSection.Schedules -> NativeSchedules(api, onThread)
                WorkspaceSection.Mobile -> LocalWorkspaceHost.current.mobile?.invoke(requireNotNull(addRealtime))
            }
        }
    }
}

@Composable
internal fun WorkspaceSettings(
    api: WorkspaceApi,
    workspaceLabel: String,
    appearance: NativeAppearance,
    onAppearanceChange: (NativeAppearance) -> Unit,
    settingsScroll: ScrollState,
    sendPreference: @Composable () -> Unit,
    openWeb: () -> Unit,
    leave: () -> Unit,
) {
    var version by remember(api) { mutableStateOf<String?>(null) }
    var versionIssue by remember(api) { mutableStateOf<ChatIssue?>(null) }
    var refreshVersion by remember(api) { mutableIntStateOf(0) }
    var checkingVersion by remember(api) { mutableStateOf(true) }
    LaunchedEffect(api, refreshVersion) {
        checkingVersion = true
        versionIssue = null
        try {
            chatRequest({ versionIssue = it }) { version = api.version() }
        } finally {
            checkingVersion = false
        }
    }
    RefreshPanel(
        refreshing = checkingVersion && refreshVersion != 0,
        onRefresh = { if (!checkingVersion) refreshVersion++ },
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(settingsScroll).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(workspaceLabel, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.titleMedium)
            version?.let {
                Text(stringResource(Res.string.settings_version, it), Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            versionIssue?.let { ChatIssueText(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
            if (LocalDesktopUi.current) {
                Box(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    val names = NativeAppearance.entries.map { stringResource(it.label) }
                    A13nSelect(stringResource(Res.string.settings_appearance), stringResource(appearance.label), names, true) {
                        onAppearanceChange(NativeAppearance.entries[it])
                    }
                }
            } else AppearanceOptions(appearance, onAppearanceChange)
            sendPreference()
            SettingsHeading(Res.string.workspace_advanced)
            SettingsLink(Res.string.chat_open_web, openWeb)
            if (LocalWorkspaceHost.current.leave != null) A13nTextButton(onClick = leave) { Text(stringResource(Res.string.chat_leave)) }
        }
    }
}

@Composable
private fun AppearanceOptions(appearance: NativeAppearance, onAppearanceChange: (NativeAppearance) -> Unit) {
    SettingsHeading(Res.string.settings_appearance)
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.selectableGroup()) {
            NativeAppearance.entries.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().selectable(option == appearance, enabled = option != appearance, role = Role.RadioButton) {
                        onAppearanceChange(option)
                    }.padding(horizontal = 16.dp, vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == appearance, onClick = null)
                    Text(stringResource(option.label), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun SettingsLink(label: StringResource, open: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowAction(onClick = open).heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        ControlIcon(ChatControl.Right)
    }
}

@Composable
private fun SettingsHeading(title: StringResource) {
    Text(stringResource(title), Modifier.padding(start = 12.dp, top = 14.dp, bottom = 9.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
