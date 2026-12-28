package com.saurlax.a13ngo

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class NativeChatState {
    var section by mutableStateOf<WorkspaceSection?>(null)
    var selected by mutableStateOf<ChatThread?>(null)
        private set
    var draft by mutableStateOf("")
    var publishingSetup by mutableStateOf(false)
    val hasDraft get() = draft.isNotEmpty() || attachments.isNotEmpty()
    var navigationRevision by mutableIntStateOf(0)
        private set
    val attachments = mutableStateListOf<DraftAttachment>()
    val hasContent get() = (draft.isNotBlank() || attachments.isNotEmpty()) && attachments.all { it.ready }

    fun clearAttachments() {
        attachments.forEach { it.dispose() }
        attachments.clear()
    }

    fun appendShare(text: String, files: List<DraftAttachment>) {
        if (writing || changingModel) return
        section = null
        if (text.isNotBlank()) draft = if (draft.isBlank()) text else "$draft\n$text"
        attachments.addAll(files)
        navigationRevision++
    }

    fun openNotice(thread: ChatThread) {
        navigationRevision++
        select(thread)
        retry()
    }

    fun decisionsResolved(nextReceipt: String?) {
        receipt = nextReceipt
        operation = null
        actionIssue = null
        retry()
    }

    var writing by mutableStateOf(false)
        private set
    var changingModel by mutableStateOf(false)
        private set
    var draftModelId by mutableStateOf<String?>(null)
        private set
    var refresh by mutableIntStateOf(0)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var details by mutableStateOf<ChatDetails?>(null)
        private set
    var messages by mutableStateOf(emptyList<ChatMessage>())
        private set
    var older by mutableStateOf<String?>(null)
        private set
    var loadingOlder by mutableStateOf(false)
        private set
    var readIssue by mutableStateOf<ChatIssue?>(null)
        private set
    var actionIssue by mutableStateOf<ChatIssue?>(null)
        private set
    var operation by mutableStateOf<ChatOperation?>(null)
        private set
    private var receipt by mutableStateOf<String?>(null)
    private var earlierMessages = emptyList<ChatMessage>()
    private var loadedEarlier = false
    private var pendingRead: HistoryReadReceipt? = null
    var acknowledgementFailed by mutableStateOf(false)
        private set

    val running get() = receipt != null || details?.active == true
    val cancelReceipt get() = details?.receipt
    val canSend get() = selected == null || details?.let { it.canRun && !it.awaitingInput } == true

    fun select(thread: ChatThread?) {
        if (writing) return
        section = null
        if (thread?.id == selected?.id && thread != null) return
        clearAttachments()
        draft = ""
        draftModelId = null
        reset(thread)
    }

    fun bindNewThread(thread: ChatThread) {
        // Like send(), attach an unbound draft to the thread just created for it.
        check(selected == null && !writing)
        section = null
        draftModelId = null
        reset(thread)
    }

    fun selectHistory(row: HistoryThread?) {
        if (writing) return
        val sameThread = selected?.id == row?.thread?.id
        select(row?.thread)
        acknowledgementFailed = false
        pendingRead = row?.readReceipt
        if (sameThread && pendingRead != null) retry()
    }

    fun updateTitle(thread: ChatThread) {
        if (selected?.id != thread.id) return
        selected = thread
        details = details?.copy(thread = thread)
        retry()
    }

    fun retry() {
        readIssue = null
        refresh++
    }

    fun refreshConversation() {
        if (selected == null || refreshing || writing || loadingOlder) return
        refreshing = true
        retry()
    }

    fun returnFromWeb() {
        refreshing = false
        details = null
        readIssue = null
        actionIssue = null
        operation = null
        earlierMessages = emptyList()
        older = null
        loadedEarlier = false
    }

    private fun reset(thread: ChatThread?) {
        selected = thread
        acknowledgementFailed = false
        pendingRead = null
        refreshing = false
        details = null
        receipt = null
        messages = emptyList()
        earlierMessages = emptyList()
        older = null
        loadedEarlier = false
        readIssue = null
        actionIssue = null
        operation = null
    }

    suspend fun read(api: ChatApi, id: String) = coroutineScope {
        val request = refresh
        try {
            chatRequest({ if (selected?.id == id) readIssue = it }) {
                do {
                    val detail = api.details(id)
                    val result = receipt?.let { api.operation(it) }
                    val tail = api.transcript(id)
                    if (selected?.id != id) return@chatRequest
                    details = detail
                    messages = (earlierMessages + tail.messages).distinctBy { it.key }
                    if (!loadedEarlier) older = tail.older
                    if (result != null && !result.active) {
                        operation = result
                        receipt = null
                    }
                    if (refresh == request) refreshing = false
                    // Only acknowledge the generation explicitly reopened from history.
                    val opened = pendingRead
                    if (opened != null && opened.id == id && opened.completionVersion == tail.completionVersion) {
                        pendingRead = null
                        launch {
                            chatRequest({
                                if (selected?.id == id && refresh == request) acknowledgementFailed = true
                            }) { api.acknowledgeRead(opened) }
                        }
                    }
                    if (running) delay(1200)
                } while (running && selected?.id == id)
            }
        } finally {
            if (selected?.id == id && refresh == request) refreshing = false
        }
    }

    suspend fun loadOlder(api: ChatApi) {
        val id = selected?.id ?: return
        val cursor = older ?: return
        if (loadingOlder) return
        loadingOlder = true
        actionIssue = null
        try {
            chatRequest({ if (selected?.id == id) actionIssue = it }) {
                val page = api.transcript(id, cursor)
                if (selected?.id == id) {
                    earlierMessages = (page.messages + earlierMessages).distinctBy { it.key }
                    messages = (earlierMessages + messages).distinctBy { it.key }
                    older = page.older
                    loadedEarlier = true
                }
            }
        } finally {
            loadingOlder = false
        }
    }

    suspend fun chooseModel(api: ChatApi, modelId: String?) {
        if (writing || running || changingModel) return
        val thread = selected
        if (thread == null) {
            draftModelId = modelId
            return
        }
        val configuration = details?.modelConfiguration ?: return
        if (!configuration.canChange || configuration.version == 0 || configuration.modelId == modelId) return
        changingModel = true
        actionIssue = null
        try {
            chatRequest({ if (selected?.id == thread.id) actionIssue = it }) {
                val updated = api.changeModel(thread.id, configuration.version, modelId)
                if (selected?.id == thread.id) details = details?.copy(model = null, modelConfiguration = updated)
            }
        } finally {
            changingModel = false
            if (selected?.id == thread.id) retry()
        }
    }

    suspend fun retryUpload(api: ChatApi, item: DraftAttachment) {
        val thread = selected ?: return
        if (writing || changingModel || item !in attachments || !item.ready || item.uploadedId != null) return
        writing = true
        actionIssue = null
        try {
            item.upload(api, thread.id)
        } finally {
            writing = false
        }
    }

    suspend fun send(api: ChatApi) {
        if (!hasContent || writing || running || changingModel || !canSend) return
        val text = draft.trim()
        writing = true
        actionIssue = null
        operation = null
        try {
            chatRequest({ actionIssue = it }) {
                val thread = selected ?: api.create(draftModelId).also {
                    reset(it)
                    draftModelId = null
                }
                val ids = attachments.map { it.upload(api, thread.id) ?: return@chatRequest }
                receipt = api.submit(thread.id, text, ids)
                clearAttachments()
                draft = ""
            }
        } finally {
            writing = false
            retry()
        }
    }

    suspend fun cancel(api: ChatApi) {
        val id = cancelReceipt ?: return
        if (writing) return
        writing = true
        actionIssue = null
        try {
            chatRequest({ actionIssue = it }) { api.cancel(id) }
        } finally {
            writing = false
            retry()
        }
    }
}
