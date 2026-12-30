package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.WorkspaceThread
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
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource

internal enum class WorkspaceTool(val title: StringResource, val kind: String? = null) {
    NewChat(Res.string.workspace_new_configured),
    Details(Res.string.chat_details_web),
    Worker(Res.string.chat_worker),
    Shares(Res.string.workspace_shares),
    Files(Res.string.workspace_files),
    Usage(Res.string.workspace_usage),
    Defaults(Res.string.workspace_defaults, "workspace"),
    Models(Res.string.settings_models, "model"),
    Agents(Res.string.settings_agents, "agent"),
    Projects(Res.string.settings_projects, "project"),
    Accounts(Res.string.settings_accounts),
    EnvironmentProfiles(Res.string.workspace_profiles, "environment"),
    Servers(Res.string.workspace_servers, "mcp_server"),
    Environments(Res.string.settings_environments),
    Notifications(Res.string.settings_notifications),
    Memory(Res.string.workspace_memory),
    Skills(Res.string.workspace_skills),
    Mcp(Res.string.workspace_mcp),
}

internal data class ToolPage(val tool: WorkspaceTool, val thread: WorkspaceThread? = null)

@Composable
internal fun WorkspaceToolPage(
    api: WorkspaceApi,
    page: ToolPage,
    back: () -> Unit,
    open: (WorkspaceTool) -> Unit,
    addModel: () -> Unit,
    onThread: (WorkspaceThread) -> Unit,
    showHeader: Boolean = true,
) {
    Surface(Modifier.fillMaxSize()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val tool = page.tool
            if (showHeader) {
                GoHeader(tool.title, back)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().weight(1f)) {
                when (tool) {
                    WorkspaceTool.Details, WorkspaceTool.NewChat, WorkspaceTool.Worker ->
                        ThreadOptions(api, page.thread, tool == WorkspaceTool.Worker, onThread)
                    WorkspaceTool.Shares -> NativeShares(api, page.thread)
                    WorkspaceTool.Files -> NativeFiles(api, page.thread)
                    WorkspaceTool.Usage -> NativeUsage(api)
                    WorkspaceTool.Accounts -> NativeAccounts(api)
                    WorkspaceTool.Notifications -> LocalWorkspaceHost.current.notifications?.invoke()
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
