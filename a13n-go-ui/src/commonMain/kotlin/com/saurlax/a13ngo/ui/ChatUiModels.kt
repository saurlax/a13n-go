package com.saurlax.a13ngo.ui

/** Platform-neutral conversation records consumed by the shared Compose UI. */
data class ChatThread(
    val id: String, val title: String?,
    val version: Int = 0, val pinned: Boolean = false, val starred: Boolean = false,
    val archived: Boolean = false, val project: String? = null, val active: Boolean = false,
    val model: String? = null, val configurationVersion: Int = 0, val agent: String? = null,
    val receipt: String? = null, val canChangeModel: Boolean = false,
    val canRun: Boolean = true, val modelLabel: String? = null, val controls: ModelControls = ModelControls(),
    val history: HistoryThread? = null, val awaitingInput: Boolean = false,
)

data class WorkspaceThread(val id: String, val title: String?)

data class HistoryReadReceipt(val id: String, val readVersion: Long, val completionVersion: Long)

data class HistoryLink(val url: String, val label: String, val title: String?)

data class HistoryThread(
    val thread: WorkspaceThread,
    val projectId: String?,
    val projectName: String,
    val touchedAt: String,
    val status: HistoryStatus?,
    val metadataVersion: Int,
    val role: String,
    val source: String,
    val child: Boolean,
    val memory: Boolean,
    val scheduled: Boolean,
    val appOwned: Boolean,
    val archived: Boolean,
    val inactive: Boolean,
    val pending: Boolean,
    val autoFollowup: Boolean,
    val pinned: Boolean,
    val starred: Boolean,
    val unread: Boolean,
    val readReceipt: HistoryReadReceipt?,
    val gitBranch: String?,
    val gitDetached: Boolean,
    val links: List<HistoryLink>,
    val remoteHost: Boolean,
    val hostName: String?,
    val additionalHosts: Int,
    val activeWorkers: Int,
)

data class ChatPage<T>(val items: List<T>, val next: String?, val completionVersion: Long = 0)
data class ChatChoice(val id: String, val name: String, val description: String? = null, val external: Boolean = false,
    val defaultAgent: String? = null, val defaultModel: String? = null, val options: ModelOptions? = null,
)
data class ChatCatalog(
    val models: List<ChatChoice> = emptyList(),
    val agents: List<ChatChoice> = emptyList(),
    val projects: List<ChatChoice> = emptyList(),
    val needsSetup: Boolean = false,
    val defaultAgent: String? = null,
    val defaultProject: String? = null,
)
data class ChatDefaults(val model: String? = null, val agent: String? = null, val project: String? = null,
    val controls: ModelControls = ModelControls(),
)
data class ModelControls(val thinking: String? = null, val fast: String? = null, val reasoning: String? = null)
data class Effort(val value: String, val label: String, val description: String?, val disabled: String?)
data class ModelOptions(
    val efforts: List<Effort>, val defaultEffort: String?, val summary: String?, val thinkingReason: String?,
    val speed: String?, val fast: Boolean, val fastReason: String?, val ultra: Boolean, val ultraReason: String?,
    val reasoning: String?, val supportsReasoning: Boolean, val reasoningReason: String?,
)
data class ChatOperation(val active: Boolean, val failure: String?, val suspended: Boolean = false)
class ChatFile(val name: String, val size: Int, val upload: suspend (String) -> String)
enum class ChatEdit { Rename, Pin, Star, Archive, Agent, Model, Fork }

enum class ChatRole { User, Assistant, Failure }

data class ChatMessage(val key: String, val role: ChatRole, val content: ChatContent) {
    val user get() = role == ChatRole.User
}

data class ChatAttachment(val threadId: String, val id: String, val name: String, val mediaType: String) {
    val isImage get() = mediaType.startsWith("image/")
}

data class ChatLink(val title: String, val url: String)

sealed interface ChatContent {
    data class Text(val text: String, val truncated: Boolean = false, val sources: List<ChatLink> = emptyList()) : ChatContent
    data class Thinking(val text: String, val durationMs: Long?) : ChatContent
    data class Attachment(val attachment: ChatAttachment) : ChatContent
    data class Media(val label: String?, val link: String?) : ChatContent
    data class Tool(val call: ChatToolCall?, val result: ChatToolResult?) : ChatContent
}

data class ChatToolCall(val id: String?, val name: String?, val arguments: String?, val summary: String?)

data class ChatToolResult(
    val id: String?,
    val name: String?,
    val outcome: String?,
    val output: String?,
    val images: List<ChatAttachment>,
    val mediaLinks: List<String>,
    val imageUnavailable: Boolean,
    val omitted: Boolean,
    val durationMs: Long?,
)

/** Host authentication stays in the platform adapter. Provider keys are write-only. */
interface ChatUiApi {
    val pages: com.saurlax.a13ngo.ui.workspace.WorkspaceApi
    suspend fun acknowledgeRead(receipt: HistoryReadReceipt)
    val endpointLabel: String
    fun openWorkspace(threadId: String?, terminalId: String?)
    fun createAttachments(append: (String) -> Unit, writing: () -> Boolean): DraftAttachments?
    suspend fun pickFile(): ChatFile?
    suspend fun catalog(): ChatCatalog
    suspend fun history(cursor: String? = null, query: String = "", archived: Boolean = false): ChatPage<ChatThread>
    suspend fun transcript(threadId: String, cursor: String? = null): ChatPage<ChatMessage>
    suspend fun detail(id: String): ChatThread
    suspend fun create(defaults: ChatDefaults): ChatThread
    suspend fun setControls(thread: ChatThread, controls: ModelControls): ChatThread
    suspend fun edit(thread: ChatThread, action: ChatEdit, value: String? = null): ChatThread
    suspend fun submit(id: String, text: String, attachments: List<String>): String
    suspend fun operation(receipt: String): ChatOperation
    suspend fun cancel(receipt: String)
}
