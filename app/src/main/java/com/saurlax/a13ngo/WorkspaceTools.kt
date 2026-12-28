package com.saurlax.a13ngo

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal enum class WorkspaceTool(@param:StringRes val title: Int, val kind: String? = null) {
    NewChat(R.string.workspace_new_configured),
    Details(R.string.chat_details_web),
    Worker(R.string.chat_worker),
    Shares(R.string.workspace_shares),
    Files(R.string.workspace_files),
    Usage(R.string.workspace_usage),
    Defaults(R.string.workspace_defaults, "workspace"),
    Models(R.string.settings_models, "model"),
    Agents(R.string.settings_agents, "agent"),
    Projects(R.string.settings_projects, "project"),
    Accounts(R.string.settings_accounts),
    EnvironmentProfiles(R.string.workspace_profiles, "environment"),
    Servers(R.string.workspace_servers, "mcp_server"),
    Environments(R.string.settings_environments),
    Notifications(R.string.settings_notifications),
    Memory(R.string.workspace_memory),
    Skills(R.string.workspace_skills),
    Mcp(R.string.workspace_mcp),
}

internal data class ToolPage(val tool: WorkspaceTool, val thread: ChatThread? = null)

@Composable
internal fun WorkspaceToolPage(
    api: ChatApi,
    page: ToolPage,
    back: () -> Unit,
    open: (WorkspaceTool) -> Unit,
    addModel: () -> Unit,
    onThread: (ChatThread) -> Unit,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val tool = page.tool
            GoHeader(tool.title, back)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().weight(1f)) {
                when (tool) {
                    WorkspaceTool.Details, WorkspaceTool.NewChat, WorkspaceTool.Worker ->
                        ThreadOptions(api, page.thread, tool == WorkspaceTool.Worker, onThread)
                    WorkspaceTool.Shares -> NativeShares(api, page.thread)
                    WorkspaceTool.Files -> NativeFiles(api, page.thread)
                    WorkspaceTool.Usage -> NativeUsage(api)
                    WorkspaceTool.Accounts -> NativeAccounts(api)
                    WorkspaceTool.Notifications -> NativeNotifications(api)
                    WorkspaceTool.Memory -> NativeMemory(api)
                    WorkspaceTool.Skills -> NativeExtensions(api, "skills") { open(WorkspaceTool.Agents) }
                    WorkspaceTool.Mcp -> NativeExtensions(api, "mcp") { open(WorkspaceTool.Servers) }
                    WorkspaceTool.Environments -> NativeExtensions(api, "environments") { open(WorkspaceTool.EnvironmentProfiles) }
                    WorkspaceTool.Defaults, WorkspaceTool.Models, WorkspaceTool.Agents, WorkspaceTool.Projects,
                    WorkspaceTool.EnvironmentProfiles, WorkspaceTool.Servers ->
                        ConfigResources(api, requireNotNull(tool.kind), addModel, onThread)
                }
            }
        }
    }
}
