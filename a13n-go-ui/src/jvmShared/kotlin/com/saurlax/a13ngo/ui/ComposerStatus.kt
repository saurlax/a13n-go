package com.saurlax.a13ngo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import com.saurlax.a13ngo.ui.workspace.*
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.json.JSONObject

private class WindowUsage(val data: JSONObject) {
    val used = data.opt("latest_request_tokens") as? Number
    val limit = (data.opt("context_window") as? Number)?.toLong()?.takeIf { it > 0 }
    val fraction = if (used != null && limit != null) used.toFloat() / limit else null
    val peer = data.optJSONObject("peer_reported_session_cost")
}

private fun JSONObject?.costLabel(): String {
    val totals = this?.optJSONObject("combined") ?: return "—"
    val unknown = totals.optLong("unknown_model_costs")
    if (totals.optLong("model_requests") <= unknown) return "—"
    val cost = totals.optString("model_cost_usd").toDoubleOrNull() ?: return "—"
    val amount = when {
        cost > 0 && cost < 0.0001 -> "<0.0001"
        cost < 1 -> "%.4f".format(Locale.ROOT, cost)
        else -> "%.2f".format(Locale.ROOT, cost)
    }
    return "$" + amount + if (unknown > 0) "+" else ""
}

@Composable
internal actual fun ComposerStatus(state: WorkbenchState, modifier: Modifier) {
    val thread = state.selected ?: return
    val api = state.api.pages
    val path = "/api/threads/" + encodePath(thread.id)
    var context by remember { mutableStateOf<WindowUsage?>(null) }
    var usage by remember { mutableStateOf<JSONObject?>(null) }
    var contextError by remember { mutableStateOf<ChatIssue?>(null) }
    var usageError by remember { mutableStateOf<ChatIssue?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val running = state.running
    LaunchedEffect(path, running, refresh, state.loadingChat) {
        if (state.loadingChat) return@LaunchedEffect
        do {
            chatRequest({ contextError = it }) {
                context = WindowUsage(api.request("$path/context-usage"))
                contextError = null
            }
            chatRequest({ usageError = it }) {
                usage = api.request("$path/usage")
                usageError = null
            }
            if (running) delay(5000)
        } while (running)
    }
    val current = context
    val ratio = current?.fraction
    val external = thread.history?.source == "acp_agent"
    val number = remember { NumberFormat.getNumberInstance().apply {
        minimumFractionDigits = 1
        maximumFractionDigits = 2
    } }
    val tokens = when {
        external && ratio != null -> "%.0f%%".format(ratio * 100)
        current?.used != null -> number.format(current.used.toDouble() / 1000) + "k"
        else -> "—"
    }
    val cost = current?.peer?.let { it.optString("amount") + " " + it.optString("currency") } ?: usage.costLabel()
    Row(modifier, horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Metric(stringResource(Res.string.context_title), tokens, { refresh++ }, {
            val track = MaterialTheme.colorScheme.outlineVariant
            val ink = if ((ratio ?: 0f) >= .9f) MaterialTheme.colorScheme.error else LocalContentColor.current
            Canvas(Modifier.size(14.dp)) {
                val stroke = Stroke(2.dp.toPx())
                drawCircle(track, style = stroke)
                drawArc(ink, -90f, (ratio ?: .5f).coerceIn(0f, 1f) * 360, false, style = stroke)
            }
        }) {
            contextError?.let { ChatIssueText(it) } ?: current?.let {
                ContextDetails(it, usage?.optJSONObject("combined"))
            } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        Metric(stringResource(Res.string.context_cost), cost, { refresh++ }) {
            usageError?.let { ChatIssueText(it) } ?: usage?.let { UsageTotals(it) }
                ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Metric(
    label: String, value: String, refresh: () -> Unit,
    icon: @Composable () -> Unit = {}, content: @Composable () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.rowAction { open = true; refresh() }
            .semantics { contentDescription = "$label · $value" }.padding(horizontal = 9.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            icon()
            Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false },
            modifier = Modifier.width(338.dp).heightIn(max = 480.dp), shape = RoundedCornerShape(if (LocalDesktopUi.current) 10.dp else 16.dp),
            containerColor = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    ActionIcon(ChatControl.Refresh, stringResource(Res.string.ext_refresh), click = refresh)
                    ActionIcon(ChatControl.Close, stringResource(Res.string.sch_close)) { open = false }
                }
                content()
            }
        }
    }
}

@Composable
private fun ContextDetails(window: WindowUsage, totals: JSONObject?) {
    val count = remember { NumberFormat.getIntegerInstance() }
    val used = window.used?.toLong()
    val limit = window.limit
    val ratio = window.fraction
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(used?.let { count.format(it) } ?: "—", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(stringResource(Res.string.context_used), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        if (ratio != null) Text("%.0f%%".format(ratio * 100), style = MaterialTheme.typography.titleMedium)
    }
    if (ratio != null) LinearProgressIndicator(progress = { ratio.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(),
        color = if (ratio >= .9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    Info(stringResource(Res.string.context_window), limit?.let { count.format(it) } ?: "—")
    if (used != null && limit != null) {
        Info(stringResource(Res.string.context_left), count.format((limit - used).coerceAtLeast(0)))
        if (used > limit) Info(stringResource(Res.string.context_over), count.format(used - limit))
    }
    if (totals != null && totals.optLong("unknown_cache_reads") == 0L) {
        val counts = totals.tokenCounts()
        val all = (counts["input_tokens"] ?: 0L) + (counts["output_tokens"] ?: 0L)
        if (all > 0) counts["cache_read_tokens"]?.let {
            Info(stringResource(Res.string.context_cache), "%.1f%%".format(100.0 * it / all))
        }
    }
    val breakdown = window.data.optJSONObject("context_breakdown") ?: return
    val groups = breakdown.optJSONObject("groups") ?: return
    val total = breakdown.optLong("counted_input_characters")
    if (total <= 0) return
    val sections = listOf(
        Triple("system", Res.string.context_system, Color(0xff6879e3)),
        Triple("tools", Res.string.context_tools, Color(0xff20a187)),
        Triple("skills", Res.string.context_skills, Color(0xffc07cd9)),
        Triple("memory", Res.string.context_memory, Color(0xffb68358)),
        Triple("environment_context", Res.string.context_environment, Color(0xffe59746)),
        Triple("runtime_state", Res.string.context_runtime, Color(0xff5587b0)),
        Triple("conversation", Res.string.context_conversation, Color(0xff509eba)),
        Triple("tool_calls", Res.string.context_calls, Color(0xffa9aa43)),
        Triple("other", Res.string.context_other, Color(0xff9096a2)),
    ).filter { groups.optJSONObject(it.first)?.optLong("characters")?.let { n -> n > 0 } == true }
    HorizontalDivider()
    Text(stringResource(Res.string.context_breakdown), style = MaterialTheme.typography.labelLarge)
    Row(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(5.dp))) {
        for ((key, _, color) in sections) {
            Spacer(Modifier.fillMaxHeight().weight(groups.getJSONObject(key).getLong("characters").toFloat()).background(color))
        }
    }
    for ((key, label, color) in sections) key(key) {
        val group = groups.getJSONObject(key)
        val items = group.optJSONObject("items")
        var expanded by remember { mutableStateOf(false) }
        val canExpand = items != null && items.length() > 0
        Row(Modifier.fillMaxWidth().rowAction(enabled = canExpand) { expanded = !expanded }.padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.size(9.dp).background(color, RoundedCornerShape(3.dp)))
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("%.1f%%".format(100.0 * group.getLong("characters") / total), style = MaterialTheme.typography.labelMedium)
            if (canExpand) ControlIcon(if (expanded) ChatControl.Down else ChatControl.Right, size = 14.dp)
        }
        if (expanded && items != null) {
            for (name in items.keys().asSequence().sortedByDescending { items.optJSONObject(it)?.optLong("characters") }) {
                Info(name, count.format(items.getJSONObject(name).getLong("characters")))
            }
        }
    }
    if ((breakdown.optJSONArray("unmeasured_content")?.length() ?: 0) > 0) Note(stringResource(Res.string.context_partial))
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium)
    }
}
