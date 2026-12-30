package com.saurlax.a13ngo.ui

import com.saurlax.a13ngo.ui.workspace.NativeAppearance
import androidx.compose.runtime.*
import kotlinx.coroutines.*

interface DraftAttachments {
    val names: List<String>
    val ready: Boolean
    @Composable fun Picker(enabled: Boolean)
    @Composable fun Previews()
    suspend fun upload(id: String): List<String>?
    fun dispose()
}

internal class Draft(api: ChatUiApi, writing: () -> Boolean) {
    var text by mutableStateOf("")
    val attachments = api.createAttachments({ value ->
        if (value.isNotBlank()) text = if (text.isBlank()) value else "$text\n$value"
    }, writing)
    val names get() = attachments?.names ?: files.map { it.name }
    val files = mutableStateListOf<ChatFile>()
    val uploaded = mutableMapOf<ChatFile, String>()
    val hasContent get() = text.isNotBlank() || names.isNotEmpty()
}

internal enum class Panel { Search, Drafts, Archive, Inbox, Schedules, Mobile, Settings, NewChat, Setup, Project }

internal class WorkbenchState(val api: ChatUiApi, private val scope: CoroutineScope) {
    var appearance by mutableStateOf(NativeAppearance.System)
    var enterToSend by mutableStateOf(true)
    var publishing by mutableStateOf(false)
    var returningFromWeb = false
    var supportOpen by mutableStateOf(false)
    var panel by mutableStateOf<Panel?>(null)
    var catalog by mutableStateOf(ChatCatalog())
    var defaults by mutableStateOf(ChatDefaults())
    val project get() = catalog.projects.find { it.id == (defaults.project ?: catalog.defaultProject) }
    val controls get() = selected?.controls ?: defaults.controls
    val agent get() = catalog.agents.find {
        it.id == (selected?.agent ?: defaults.agent ?: project?.defaultAgent ?: catalog.defaultAgent)
    }
    val model get() = catalog.models.find {
        it.id == ((if (selected == null) defaults.model else selected?.model) ?: agent?.defaultModel)
    }
    var threads by mutableStateOf(emptyList<ChatThread>())
    var next by mutableStateOf<String?>(null)
    var loadingHistory by mutableStateOf(false)
    var selected by mutableStateOf<ChatThread?>(null)
        private set
    var messages by mutableStateOf(emptyList<ChatMessage>())
    var older by mutableStateOf<String?>(null)
    var loadingOlder by mutableStateOf(false)
    var readFailed by mutableStateOf(false)
        private set
    var loadingChat by mutableStateOf(false)
    var writing by mutableStateOf(false)
    var readingFile by mutableStateOf(false)
    var cancelling by mutableStateOf(false)
    var issue by mutableStateOf<String?>(null)
    var historyDialog by mutableStateOf<Pair<ChatThread, HistoryAction>?>(null)
    val drafts = mutableStateMapOf<String?, Draft>()
    val draft get() = drafts.getValue(selected?.id)
    private val back = mutableStateListOf<ChatThread?>()
    private val forward = mutableStateListOf<ChatThread?>()
    val showingSection get() = panel == Panel.Inbox || panel == Panel.Schedules
    val canBack get() = back.isNotEmpty() && !writing
    val canForward get() = forward.isNotEmpty() && !writing
    private var catalogJob: Job? = null
    private var historyJob: Job? = null
    private var reader: Job? = null
    private var olderJob: Job? = null
    private var tailCursor: String? = null
    private var earlierPages = emptyList<ChatPage<ChatMessage>>()
    private val accepted = mutableMapOf<String, String>()
    private data class PendingMessage(val message: ChatMessage, val previousUserKey: String?)
    private val pending = mutableMapOf<String, PendingMessage>()
    var stopReceipt by mutableStateOf<String?>(null)
    val running get() = selected?.active == true
    val canSend get() = !writing && !readingFile && !readFailed && !loadingChat && !running && selected?.archived != true && selected?.canRun != false && selected?.awaitingInput != true

    private fun newDraft() = Draft(api) { writing }

    init {
        drafts[null] = newDraft()
    }

    private fun report(e: Exception) {
        if (e is CancellationException) throw e
        issue = e.message ?: "Workspace request failed"
    }

    fun openWorkspace(terminalId: String? = null) {
        try {
            returningFromWeb = true
            api.openWorkspace(selected?.id, terminalId)
        } catch (e: Exception) {
            returningFromWeb = false
            issue = "Could not open the workspace."
        }
    }

    fun refresh() {
        issue = null
        history()
        catalogJob?.cancel()
        catalogJob = scope.launch {
            try {
                catalog = api.catalog()
            } catch (e: Exception) { report(e) }
        }
        selected?.let { read(it.id) }
    }

    fun history(cursor: String? = null) {
        historyJob?.cancel()
        historyJob = scope.launch {
            loadingHistory = true
            try {
                val page = api.history(cursor)
                threads = if (cursor == null) page.items else (threads + page.items).distinctBy { it.id }
                next = page.next
            } catch (e: Exception) { report(e) }
            finally { if (isActive) loadingHistory = false }
        }
    }

    fun bindNewDraft(id: String) {
        if (selected != null || id in drafts) return
        drafts[id] = draft
        drafts[null] = newDraft()
    }

    fun navigate(thread: ChatThread?) {
        if (writing) return
        panel = null
        if (thread?.id == selected?.id) {
            if (thread != null && (readFailed || thread.history?.readReceipt != null)) read(thread.id, thread.history?.readReceipt)
            return
        }
        back.add(selected)
        forward.clear()
        show(thread)
    }

    fun move(previous: Boolean) {
        val from = if (previous) back else forward
        if (writing || from.isEmpty()) return
        panel = null
        (if (previous) forward else back).add(selected)
        show(from.removeAt(from.lastIndex))
    }

    private fun show(thread: ChatThread?) {
        reader?.cancel()
        olderJob?.cancel()
        selected = thread
        issue = null
        stopReceipt = null
        messages = emptyList()
        tailCursor = null
        earlierPages = emptyList()
        older = null
        loadingChat = false
        readFailed = false
        loadingOlder = false
        drafts.getOrPut(thread?.id) { newDraft() }
        if (thread != null) {
            read(thread.id, thread.history?.readReceipt)
        }
    }

    private fun read(id: String, receiptOnOpen: HistoryReadReceipt? = null) {
        reader?.cancel()
        olderJob?.cancel()
        reader = scope.launch {
            loadingChat = true
            loadingOlder = false
            try {
                var acknowledge = receiptOnOpen
                var wasRunning = false
                do {
                    val receipt = accepted[id]
                    val operation = receipt?.let { api.operation(it) }
                    val detail = api.detail(id)
                    val page = api.transcript(id)
                    // HUI cursors belong to a specific continuation. Rebuild only the
                    // previously opened pages when the server changes that history.
                    val prefix = if (page.next == tailCursor) earlierPages else buildList {
                        var cursor = page.next
                        for (index in earlierPages.indices) {
                            val previous = try {
                                api.transcript(id, cursor ?: break)
                            } catch (error: Exception) {
                                ensureActive()
                                report(error)
                                break
                            }
                            add(previous)
                            cursor = previous.next
                        }
                    }
                    ensureActive()
                    tailCursor = page.next
                    earlierPages = prefix
                    val active = operation?.active == true || detail.active
                    selected = detail.copy(active = active, awaitingInput = detail.awaitingInput || operation?.suspended == true)
                    stopReceipt = if (active) detail.receipt else null
                    val optimistic = pending[id]
                    val lastUserKey = page.items.lastOrNull { it.user }?.key
                    val transcript = if (prefix.isEmpty()) page.items else
                        (prefix.asReversed().flatMap { it.items } + page.items).distinctBy { it.key }
                    messages = if (active && optimistic != null && lastUserKey == optimistic.previousUserKey) {
                        transcript + optimistic.message
                    } else transcript
                    older = if (prefix.isEmpty()) page.next else prefix.last().next
                    readFailed = false
                    loadingChat = false
                    acknowledge?.takeIf { it.completionVersion == page.completionVersion }?.let {
                        acknowledge = null
                        try {
                            api.acknowledgeRead(it)
                            history()
                        } catch (e: Exception) { report(e) }
                    }
                    if (operation != null && !operation.active) {
                        accepted.remove(id)
                        pending.remove(id)
                        operation.failure?.let { issue = it }
                    }
                    if (!active) {
                        if (wasRunning || receipt != null) history()
                        break
                    }
                    wasRunning = true
                    delay(1200)
                } while (true)
            } catch (e: Exception) {
                ensureActive()
                readFailed = true
                report(e)
            } finally {
                if (isActive) loadingChat = false
            }
        }
    }

    fun loadOlder() {
        val cursor = older ?: return
        val id = selected?.id ?: return
        if (loadingChat || loadingOlder || running) return
        olderJob = scope.launch {
            loadingOlder = true
            try {
                val page = api.transcript(id, cursor)
                ensureActive()
                earlierPages = earlierPages + page
                messages = (page.items + messages).distinctBy { it.key }
                older = page.next
            } catch (e: Exception) { report(e) }
            finally { if (isActive) loadingOlder = false }
        }
    }

    fun attach() {
        if (!canSend) return
        val target = draft
        readingFile = true
        scope.launch {
            try {
                val file = api.pickFile() ?: return@launch
                require(target.files.size < 8 && target.files.sumOf { it.size } + file.size <= 20 * 1024 * 1024) {
                    "Attach up to 8 files totaling 20 MiB."
                }
                target.files.add(file)
            } catch (e: Exception) { report(e) }
            finally { readingFile = false }
        }
    }

    fun send() {
        if (!canSend || catalog.needsSetup || !draft.hasContent || draft.attachments?.ready == false) return
        val source = draft
        val text = source.text.trim()
        issue = null
        writing = true
        scope.launch {
            try {
                val thread = selected ?: api.create(defaults).also {
                    bindNewDraft(it.id)
                    selected = it
                    back.add(null)
                    forward.clear()
                    history()
                }
                val ids = if (source.attachments != null) {
                    source.attachments.upload(thread.id) ?: return@launch
                } else source.files.map { file ->
                    source.uploaded.getOrPut(file) { file.upload(thread.id) }
                }
                val receipt = api.submit(thread.id, text, ids)
                accepted[thread.id] = receipt
                drafts[thread.id] = newDraft()
                val preview = (source.names + text).joinToString("\n").trim()
                source.attachments?.dispose()
                val message = ChatMessage("pending:$receipt", ChatRole.User, ChatContent.Text(preview))
                pending[thread.id] = PendingMessage(message, messages.lastOrNull { it.user }?.key)
                messages = messages + message
                selected = thread.copy(active = true)
                read(thread.id)
            } catch (e: Exception) { report(e) }
            finally { writing = false }
        }
    }

    fun stop() {
        val receipt = stopReceipt ?: return
        if (cancelling) return
        val id = selected?.id
        cancelling = true
        scope.launch {
            try {
                api.cancel(receipt)
                if (stopReceipt == receipt) stopReceipt = null
            } catch (e: Exception) {
                if (id == selected?.id) report(e)
            } finally { cancelling = false }
        }
    }

    fun chooseAgent(id: String?) {
        val thread = selected
        if (thread == null) {
            if (id != defaults.agent) defaults = defaults.copy(agent = id, model = null, controls = ModelControls())
        } else if (id != null && id != thread.agent) edit(thread, ChatEdit.Agent, id)
    }

    fun chooseModel(id: String?) {
        val thread = selected
        if (thread == null) {
            if (id != defaults.model) defaults = defaults.copy(model = id, controls = ModelControls())
        } else if (id != thread.model) edit(thread, ChatEdit.Model, id)
    }

    fun changeControls(value: ModelControls) {
        if (value == controls) return
        val thread = selected
        if (thread == null) defaults = defaults.copy(controls = value)
        else updateThread(thread, configuration = true) { api.setControls(thread, value) }
    }

    fun historyAction(thread: ChatThread, action: HistoryAction) {
        if (writing) return
        panel = null
        historyDialog = thread to action
    }

    fun removed(ids: List<String>) {
        if (selected?.id in ids) show(null)
        back.removeAll { it?.id in ids }
        forward.removeAll { it?.id in ids }
        threads = threads.filterNot { it.id in ids }
        ids.forEach {
            drafts.remove(it)?.attachments?.dispose()
            accepted.remove(it)
            pending.remove(it)
        }
    }

    fun decisionsResolved(receipt: String?) {
        val id = selected?.id ?: return
        if (receipt != null) accepted[id] = receipt
        read(id)
    }

    fun edit(thread: ChatThread, action: ChatEdit, value: String? = null) {
        updateThread(thread, configuration = action == ChatEdit.Model || action == ChatEdit.Agent,
            openResult = action == ChatEdit.Fork) { api.edit(thread, action, value) }
    }

    private fun updateThread(
        thread: ChatThread, configuration: Boolean, openResult: Boolean = false, update: suspend () -> ChatThread,
    ) {
        if (writing) return
        writing = true
        issue = null
        scope.launch {
            try {
                val updated = update()
                if (openResult) {
                    back.add(selected)
                    forward.clear()
                    show(updated)
                } else if (thread.id == selected?.id) {
                    if (updated.archived) show(null) else {
                        selected = updated
                        read(updated.id)
                    }
                }
                history()
            } catch (e: Exception) {
                report(e)
                if (configuration && thread.id == selected?.id) read(thread.id)
            } finally { writing = false }
        }
    }
}
