package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.workspace.WorkspaceApi
import com.saurlax.a13ngo.ui.workspace.encodePath
import com.saurlax.a13ngo.hui.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

class HuiWorkspace(
    endpoint: HuiEndpoint,
    private val workspace: (String) -> Unit,
    private val picker: suspend () -> ChatFile? = { null },
    private val attachments: ((append: (String) -> Unit, writing: () -> Boolean) -> DraftAttachments)? = null,
) : ChatUiApi {
    private val client = HuiClient(endpoint)
    override val pages = WorkspaceApi(endpoint, client)
    override val endpointLabel get() = client.origin
    override fun openWorkspace(threadId: String?, terminalId: String?) {
        val path = threadId?.let { "/threads/" + encodePath(it) } ?: "/"
        workspace(path + terminalId?.let { "?terminal=" + encodePath(it) }.orEmpty())
    }
    override fun createAttachments(append: (String) -> Unit, writing: () -> Boolean) =
        attachments?.invoke(append, writing)
    override suspend fun pickFile() = picker()

    override suspend fun catalog() = coroutineScope {
        val setup = async { client.setup() }
        val projects = async { client.projects() }
        val selectors = client.catalog()
        val defaults = setup.await()
        ChatCatalog(selectors.models.map { it.ui() }, selectors.agents.map { it.ui() },
            projects.await().map { it.ui() }, defaults.needed, defaults.agent, defaults.project)
    }

    override suspend fun history(cursor: String?, query: String, archived: Boolean) =
        client.history(cursor, query, archived).map { it.ui() }

    override suspend fun detail(id: String) = client.detail(id).ui()
    override suspend fun create(defaults: ChatDefaults) = client.create(defaults.model, defaults.agent, defaults.project, defaults.controls.hui()).ui()
    private fun ModelControls.hui() = HuiControls(thinking, fast, reasoning)
    override suspend fun setControls(thread: ChatThread, controls: ModelControls) =
        client.setControls(thread.id, thread.configurationVersion, controls.hui()).ui()
    override suspend fun edit(thread: ChatThread, action: ChatEdit, value: String?): ChatThread {
        val version = if (action == ChatEdit.Model || action == ChatEdit.Agent) thread.configurationVersion else thread.version
        val edit = when (action) {
            ChatEdit.Rename -> HuiEdit.Rename
            ChatEdit.Pin -> HuiEdit.Pin
            ChatEdit.Star -> HuiEdit.Star
            ChatEdit.Archive -> HuiEdit.Archive
            ChatEdit.Agent -> HuiEdit.Agent
            ChatEdit.Model -> HuiEdit.Model
            ChatEdit.Fork -> HuiEdit.Fork
        }
        return client.edit(thread.id, version, edit, value).ui()
    }

    override suspend fun submit(id: String, text: String, attachments: List<String>) = client.submit(id, text, attachments)
    override suspend fun operation(receipt: String) = client.operation(receipt).let { ChatOperation(it.active, it.failure, it.suspended) }
    override suspend fun cancel(receipt: String) = client.cancel(receipt)
    override suspend fun acknowledgeRead(receipt: HistoryReadReceipt) = pages.acknowledgeRead(receipt)
    override suspend fun transcript(threadId: String, cursor: String?) =
        pages.transcript(threadId, cursor).let { ChatPage(it.messages, it.older, it.completionVersion) }

    private fun <T, R> HuiPage<T>.map(convert: (T) -> R) = ChatPage(items.map(convert), next)
    private fun HuiChoice.ui() = ChatChoice(id, name, description, external, defaultAgent, defaultModel,
        options?.run {
            ModelOptions(efforts.map { Effort(it.value, it.label, it.description, it.disabled) },
                defaultEffort, summary, thinkingReason, speed, fast, fastReason, ultra, ultraReason,
                reasoning, supportsReasoning, reasoningReason)
        })
    private fun HuiThread.ui() = ChatThread(id, title, version, pinned, starred, archived, project, active,
        model, configurationVersion, agent, receipt, canChangeModel, canRun, modelLabel, ModelControls(controls.thinking, controls.fast, controls.reasoning),
        history = history?.let { row ->
            HistoryThread(
                thread = WorkspaceThread(id, title), projectId = project, projectName = row.projectName,
                touchedAt = row.touchedAt, metadataVersion = version, role = row.role, source = row.source,
                child = row.child, memory = row.memory, scheduled = row.scheduled, appOwned = row.appOwned,
                archived = archived, inactive = row.activity == "inactive", pending = row.pending,
                autoFollowup = row.autoFollowup, pinned = pinned, starred = starred, unread = row.unread,
                activeWorkers = row.activeWorkers,
                status = historyStatus(row.pending, row.activity, row.waitingWorker, row.activeWorkers, row.outcome),
                readReceipt = if (row.unread && row.role != "worker") HistoryReadReceipt(id, row.readVersion, row.completionVersion) else null,
                gitBranch = row.gitBranch, gitDetached = row.gitDetached, remoteHost = row.remoteHost,
                hostName = row.hostName, additionalHosts = row.additionalHosts,
                links = row.links.map { HistoryLink(it.url, it.label, it.title) },
            )
        },
        awaitingInput = awaitingInput,
    )
}
