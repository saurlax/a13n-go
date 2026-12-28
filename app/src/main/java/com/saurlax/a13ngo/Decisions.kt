package com.saurlax.a13ngo

import android.net.Uri
import android.os.SystemClock
import android.util.JsonReader
import android.util.JsonToken
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeParseException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

private data class DecisionDeadline(val end: Long, val extend: Boolean) {
    fun remaining() = (end - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
}

private fun JSONObject.deadline(start: Long): DecisionDeadline? {
    if (isNull("expires_at")) return null
    val duration = try {
        Duration.between(Instant.parse(getString("server_time")), Instant.parse(getString("expires_at")))
    } catch (_: DateTimeParseException) {
        throw JSONException("Invalid decision deadline")
    }
    return DecisionDeadline(start + duration.toMillis(), optBoolean("can_extend"))
}

private fun JSONObject.objectsAt(name: String): List<JSONObject> {
    val array = getJSONArray(name)
    if (array.length() == 0) throw JSONException(name)
    return List(array.length()) { array.getJSONObject(it) }
}

private fun JSONObject.pretty(name: String): String = when (val value = opt(name)) {
    is JSONArray -> value.toString(2)
    is JSONObject -> value.toString(2)
    is String -> JSONObject.quote(value)
    null -> "null"
    else -> value.toString()
}

// Android's org.json alone accepts unquoted keys and trailing garbage. Validate one JSON value first.
private fun parseDecisionValue(input: String): Any? {
    if (input.isBlank()) return null
    val wrapped = "[$input]"
    return try {
        JsonReader(wrapped.reader()).use { reader ->
            reader.beginArray()
            if (!reader.hasNext()) return null
            reader.skipValue()
            if (reader.hasNext()) return null
            reader.endArray()
            if (reader.peek() != JsonToken.END_DOCUMENT) return null
        }
        JSONArray(wrapped).get(0)
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }
}

private class DecisionQuestion(json: JSONObject) {
    val title = json.getString("header")
    val text = json.getString("question")
    val multiple = json.optBoolean("multi_select")
    val options = json.objectsAt("options").map { it.getString("label") to it.getString("description") }
    var selected by mutableStateOf(emptySet<String>())
    var custom by mutableStateOf("")
    val answered get() = custom.isNotBlank() || selected.isNotEmpty()

    fun select(label: String) {
        custom = ""
        selected = when {
            label in selected -> selected - label
            multiple -> selected + label
            else -> setOf(label)
        }
    }

    fun answer(): Any = when {
        custom.isNotBlank() -> custom.trim()
        multiple -> JSONArray(selected)
        else -> selected.single()
    }
}

private enum class DecisionAction { Approve, Edit, Deny, Provide }

private class DecisionDraft(json: JSONObject) {
    val id = json.getString("request_id")
    val tool = json.getString("tool_name")
    val kind = json.getString("kind")
    val omitted = json.optBoolean("arguments_omitted")
    val editable = kind == "approval" && !omitted && json.optBoolean("override_allowed")
    val arguments = if (kind != "question" && !omitted) json.pretty("arguments") else null
    val metadata = if (!json.isNull("metadata")) json.pretty("metadata") else null
    val metadataOmitted = json.optBoolean("metadata_omitted")
    val questions = when (kind) {
        "question" -> json.objectsAt("questions").map(::DecisionQuestion)
        "approval", "external" -> emptyList()
        else -> throw JSONException("Invalid decision kind")
    }
    var action by mutableStateOf<DecisionAction?>(null)
    var note by mutableStateOf("")
    var input by mutableStateOf(if (editable) arguments.orEmpty() else "")
    var value by mutableStateOf<Any?>(null)

    fun choose(next: DecisionAction) {
        action = next
        if (next == DecisionAction.Edit || next == DecisionAction.Provide) value = parseDecisionValue(input)
    }

    val complete get() = when (action) {
        DecisionAction.Approve -> kind == "approval" && !omitted
        DecisionAction.Edit -> editable && value is JSONObject
        DecisionAction.Provide -> kind == "external" && value != null
        DecisionAction.Deny -> kind == "approval" || note.isNotBlank()
        null -> kind == "question" && (note.isNotBlank() || questions.all { it.answered })
    }

    fun response(): JSONObject {
        val result = JSONObject().put("kind", kind).put("request_id", id)
        when (kind) {
            "question" -> {
                val answers = JSONObject()
                for (q in questions) if (q.answered) answers.put(q.text, q.answer())
                result.put("answers", answers)
                if (note.isNotBlank()) result.put("response", note.trim())
            }
            "approval" -> {
                result.put("approved", action == DecisionAction.Approve || action == DecisionAction.Edit)
                if (action == DecisionAction.Edit) result.put("override_arguments", value)
            }
            "external" -> {
                result.put("denied", action == DecisionAction.Deny)
                if (action == DecisionAction.Provide) result.put("result", value)
            }
        }
        if (action == DecisionAction.Deny && note.isNotBlank()) result.put("denial_message", note.trim())
        return result
    }
}

private class DecisionBatch(val id: String, json: JSONObject) {
    val drafts = json.objectsAt("requests").map(::DecisionDraft)
    fun body() = JSONObject().put("expected_continuation_id", id).put("responses", JSONArray().also { array ->
        drafts.forEach { array.put(it.response()) }
    })
}

@Composable
internal fun ChatDecisions(api: ChatApi, threadId: String, onResolved: (String?) -> Unit): Unit = key(api, threadId) {
    val path = remember { "/api/threads/${Uri.encode(threadId)}/decisions" }
    val resolved by rememberUpdatedState(onResolved)
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var batch by remember { mutableStateOf<DecisionBatch?>(null) }
    var deadline by remember { mutableStateOf<DecisionDeadline?>(null) }
    var busy by remember { mutableStateOf(false) }
    var readIssue by remember { mutableStateOf<ChatIssue?>(null) }
    var writeIssue by remember { mutableStateOf<ChatIssue?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var submitted by remember { mutableStateOf(false) }

    fun finish(receipt: String? = null) {
        open = false
        batch = null
        deadline = null
        writeIssue = null
        resolved(receipt)
    }

    // A different continuation always requires a fresh review, even if the tools look identical.
    LaunchedEffect(refresh, busy) {
        if (busy) return@LaunchedEffect
        while (true) {
            val generation = refresh
            var empty = false
            chatRequest({ readIssue = it }) {
                val start = SystemClock.elapsedRealtime()
                val raw = api.response(path, null, "GET")
                if (busy || refresh != generation) return@chatRequest
                if (raw.trim() == "null") {
                    empty = true
                    if (!submitted || open) finish()
                } else {
                    val data = JSONObject(raw)
                    val id = data.getString("continuation_id")
                    val timing = data.deadline(start)
                    if (batch?.id != id) {
                        val next = DecisionBatch(id, data)
                        if (batch != null) finish()
                        submitted = false
                        batch = next
                    }
                    deadline = timing
                    readIssue = null
                }
            }
            if (empty) break
            delay(if (open) 3000L else 6000L)
        }
    }

    fun send(current: DecisionBatch, extend: Boolean) {
        if (busy || batch !== current || deadline?.remaining() == 0L || readIssue != null) return
        if (extend && deadline?.extend != true || !extend && !current.drafts.all { it.complete }) return
        busy = true
        writeIssue = null
        scope.launch {
            try {
                chatRequest({ writeIssue = it }) {
                    if (extend) {
                        val start = SystemClock.elapsedRealtime()
                        val data = api.request("$path/extend", JSONObject().put("continuation_id", current.id))
                        if (data.getString("continuation_id") != current.id) throw JSONException("Decision changed")
                        deadline = data.deadline(start) ?: throw JSONException("Missing deadline")
                    } else {
                        val receipt = api.request(path, current.body()).getString("receipt_id")
                        submitted = true
                        finish(receipt)
                    }
                }
            } finally {
                refresh++
                busy = false
            }
        }
    }

    val current = batch
    val timing = deadline
    var seconds by remember(timing) { mutableLongStateOf(((timing?.remaining() ?: 0L) + 999) / 1000) }
    LaunchedEffect(timing) {
        if (timing != null) {
            do {
                seconds = (timing.remaining() + 999) / 1000
                if (seconds == 0L) break
                delay(1000L)
            } while (true)
        }
    }
    val expired = timing != null && seconds == 0L
    val time = if (timing == null) null else if (expired) stringResource(R.string.decisions_expired)
        else stringResource(R.string.decisions_remaining, seconds / 60, seconds % 60)
    FilledTonalButton(onClick = { open = true; refresh++ }) {
        Text(stringResource(R.string.decisions_review))
    }
    if (time != null) Text(time, style = MaterialTheme.typography.labelMedium)
    if (open) Dialog(onDismissRequest = { if (!busy) open = false }) {
        Surface(shape = MaterialTheme.shapes.extraLarge, tonalElevation = 6.dp) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(stringResource(R.string.decisions_review), style = MaterialTheme.typography.titleLarge)
                if (time != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(time, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                        color = if (expired) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                    if (current != null && timing?.extend == true) {
                        TextButton(onClick = { send(current, true) }, enabled = !busy && !expired && readIssue == null) {
                            Text(stringResource(R.string.decisions_extend))
                        }
                    }
                }
                if (busy || current == null && readIssue == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (current != null) key(current.id) {
                    val done = current.drafts.count { it.complete }
                    Text(stringResource(R.string.decisions_ready, done, current.drafts.size),
                        Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.labelMedium)
                    HorizontalDivider()
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        itemsIndexed(current.drafts, key = { _, draft -> draft.id }) { index, draft ->
                            DecisionEditor(index + 1, draft, !busy && !expired)
                            HorizontalDivider()
                        }
                    }
                }
                (readIssue ?: writeIssue)?.let { ChatIssueText(it) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { open = false }, enabled = !busy) {
                        Text(stringResource(R.string.decisions_later))
                    }
                    if (readIssue != null || expired) {
                        TextButton(onClick = { refresh++ }, enabled = !busy) { Text(stringResource(R.string.retry)) }
                    } else if (current != null) {
                        Button(onClick = { send(current, false) }, enabled = !busy && current.drafts.all { it.complete }) {
                            Text(stringResource(R.string.decisions_send))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DecisionEditor(number: Int, draft: DecisionDraft, enabled: Boolean) {
    Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$number. ${draft.tool}", style = MaterialTheme.typography.titleMedium)
        if (draft.metadataOmitted) Text(stringResource(R.string.decisions_metadata_missing))
        draft.metadata?.let { DecisionDetails(R.string.decisions_metadata, it) }
        if (draft.kind == "question") {
            draft.questions.forEach { question -> DecisionQuestionEditor(question, enabled) }
            DecisionNote(draft, R.string.decisions_general, enabled)
        } else {
            if (draft.omitted) Text(stringResource(R.string.decisions_missing), color = MaterialTheme.colorScheme.error)
            draft.arguments?.let { DecisionDetails(R.string.decisions_arguments, it) }
            Column {
                if (draft.kind == "approval" && !draft.omitted) {
                    DecisionChoice(stringResource(R.string.decisions_approve), draft.action == DecisionAction.Approve, enabled) {
                        draft.choose(DecisionAction.Approve)
                    }
                    if (draft.editable) DecisionChoice(stringResource(R.string.decisions_edit), draft.action == DecisionAction.Edit, enabled) {
                        draft.choose(DecisionAction.Edit)
                    }
                } else if (draft.kind == "external") {
                    DecisionChoice(stringResource(R.string.decisions_result), draft.action == DecisionAction.Provide, enabled) {
                        draft.choose(DecisionAction.Provide)
                    }
                }
                DecisionChoice(stringResource(R.string.decisions_deny), draft.action == DecisionAction.Deny, enabled) {
                    draft.choose(DecisionAction.Deny)
                }
            }
            when (draft.action) {
                DecisionAction.Edit, DecisionAction.Provide -> {
                    val label = if (draft.action == DecisionAction.Edit) R.string.decisions_object else R.string.decisions_json
                    OutlinedTextField(draft.input, { draft.input = it; draft.value = parseDecisionValue(it) },
                        Modifier.fillMaxWidth(), enabled = enabled, isError = draft.input.isNotBlank() && !draft.complete,
                        label = { Text(stringResource(label)) }, maxLines = 8)
                }
                DecisionAction.Deny -> DecisionNote(draft, if (draft.kind == "approval") R.string.decisions_optional_reason
                    else R.string.decisions_reason, enabled)
                else -> Unit
            }
        }
    }
}

@Composable
private fun DecisionDetails(label: Int, value: String) {
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        SelectionContainer {
            Text(value, Modifier.fillMaxWidth().padding(12.dp), fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DecisionNote(draft: DecisionDraft, label: Int, enabled: Boolean) {
    val limit = if (draft.kind == "question") 65536 else 32768
    OutlinedTextField(draft.note, { if (it.length <= limit) draft.note = it }, Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) }, enabled = enabled, maxLines = 5)
}

@Composable
private fun DecisionQuestionEditor(question: DecisionQuestion, enabled: Boolean) {
    Text(question.title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    Text(question.text, style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(if (question.multiple) R.string.decisions_multi else R.string.decisions_single),
        style = MaterialTheme.typography.bodySmall)
    for ((label, description) in question.options) {
        DecisionChoice(label, label in question.selected, enabled, description, question.multiple) { question.select(label) }
    }
    OutlinedTextField(question.custom, {
        question.custom = it
        if (it.isNotBlank()) question.selected = emptySet()
    }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.decisions_other)) }, enabled = enabled, maxLines = 5)
}

@Composable
private fun DecisionChoice(label: String, selected: Boolean, enabled: Boolean, description: String? = null,
                           multiple: Boolean = false, choose: () -> Unit) {
    val action = if (multiple) Modifier.toggleable(selected, enabled, Role.Checkbox) { choose() }
        else Modifier.selectable(selected, enabled, Role.RadioButton, onClick = choose)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(action).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (multiple) Checkbox(selected, null, enabled = enabled) else RadioButton(selected, null, enabled = enabled)
        Column {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
