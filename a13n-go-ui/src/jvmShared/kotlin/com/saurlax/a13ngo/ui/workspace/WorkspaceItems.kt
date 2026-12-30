package com.saurlax.a13ngo.ui.workspace

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.saurlax.a13ngo.ui.resources.*

internal class WorkspaceItems<T>(private val request: suspend (String?) -> WorkspacePage<T>) {
    var items by mutableStateOf(emptyList<T>())
        private set
    var next by mutableStateOf<String?>(null)
        private set
    var issue by mutableStateOf<ChatIssue?>(null)
        private set
    var loading by mutableStateOf(true)
        private set
    var refreshing by mutableStateOf(false)
        private set
    private var fetching = false
    private var mutating by mutableStateOf(false)
    val busy get() = loading || mutating

    suspend fun refresh() {
        fetch(reset = true)
    }

    suspend fun load() {
        fetch(reset = false)
    }

    suspend fun pullToRefresh() {
        if (busy) return
        refreshing = true
        try {
            refresh()
        } finally {
            refreshing = false
        }
    }

    private suspend fun fetch(reset: Boolean) {
        if (fetching) return
        fetching = true
        loading = true
        issue = null
        try {
            chatRequest({ issue = it }) {
                val page = request(if (reset) null else next)
                items = if (reset) page.items else items + page.items
                next = page.next
            }
        } finally {
            loading = false
            fetching = false
        }
    }

    suspend fun mutate(action: suspend () -> Unit) {
        if (busy) return
        mutating = true
        issue = null
        try {
            chatRequest({ issue = it }) {
                action()
                refresh()
            }
        } finally {
            mutating = false
        }
    }
}
