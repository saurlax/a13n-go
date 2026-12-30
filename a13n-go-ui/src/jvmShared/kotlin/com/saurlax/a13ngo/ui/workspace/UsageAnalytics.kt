package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nTextButton
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.json.JSONObject

private enum class UsageGroup(val wire: String, val title: StringResource, val all: StringResource) {
    Project("project", Res.string.chat_history_project, Res.string.usage_projects),
    Thread("thread", Res.string.share_thread, Res.string.usage_threads),
    Model("model", Res.string.usage_model, Res.string.usage_models),
}

private const val pageSize = 25
private data class UsageQuery(
    val last: LocalDate = LocalDate.now(ZoneOffset.UTC),
    val first: LocalDate = last.minusDays(6),
    val project: ShareOption? = null,
    val thread: ShareOption? = null,
    val model: ShareOption? = null,
    val group: UsageGroup = UsageGroup.Project,
    val cost: Boolean = false,
    val offset: Int = 0,
) {
    fun path() = buildString {
        append("/api/usage?start=$first&end=${last.plusDays(1)}&group_by=${group.wire}")
        append("&order_by=${if (cost) "cost" else "tokens"}&offset=$offset&limit=$pageSize")
        project?.let { append(if (it.id.isEmpty()) "&projectless=true" else "&project_id=${encodePath(it.id)}") }
        thread?.let { append("&thread_id=${encodePath(it.id)}") }
        model?.let { append("&model=${encodePath(it.id)}") }
    }

    fun option(group: UsageGroup) = when (group) {
        UsageGroup.Project -> project
        UsageGroup.Thread -> thread
        UsageGroup.Model -> model
    }

    fun filter(group: UsageGroup, selection: ShareOption?) = when (group) {
        UsageGroup.Project -> copy(project = selection, thread = null, model = null, offset = 0)
        UsageGroup.Thread -> copy(thread = selection, model = null, offset = 0)
        UsageGroup.Model -> copy(model = selection, offset = 0)
    }
}

private data class UsageTotals(
    val requests: Long, val tokens: Long, val input: Long, val output: Long, val reads: Long, val writes: Long,
    val usd: String?, val unknown: Long,
)
private data class UsageBucket(val name: String, val totals: UsageTotals)
private data class UsageReport(
    val summary: UsageTotals, val groups: List<UsageBucket>, val count: Int, val daily: List<UsageBucket>,
    val options: Map<UsageGroup, List<ShareOption>>,
)

private fun JSONObject.usageTotals() = UsageTotals(
    getLong("model_requests"), getLong("total_tokens"), getLong("input_tokens"), getLong("output_tokens"),
    getLong("cache_read_tokens"), getLong("cache_write_tokens"), opt("model_cost_usd") as? String, getLong("unknown_model_costs"),
)

private fun JSONObject.report(): UsageReport {
    fun buckets(key: String, label: String): List<UsageBucket> {
        val array = getJSONArray(key)
        return List(array.length()) {
            val item = array.getJSONObject(it)
            UsageBucket(item.getString(label), item.getJSONObject("totals").usageTotals())
        }
    }
    val options = UsageGroup.entries.associateWith { group ->
        val rows = getJSONArray(group.wire + "s")
        List(rows.length()) {
            val row = rows.getJSONObject(it)
            ShareOption(row.getString("key"), row.getString("label"))
        }
    }
    return UsageReport(getJSONObject("summary").usageTotals(), buckets("groups", "label"), getInt("group_count"),
        buckets("daily", "day").asReversed(), options)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeUsage(api: WorkspaceApi) {
    key(api) {
        var query by remember { mutableStateOf(UsageQuery()) }
        var refresh by remember { mutableIntStateOf(0) }
        var dates by remember { mutableStateOf(false) }
        var picker by remember { mutableStateOf<UsageGroup?>(null) }
        var daily by remember { mutableStateOf(false) }
        var report by remember(query, refresh) { mutableStateOf<UsageReport?>(null) }
        var issue by remember(query, refresh) { mutableStateOf<ChatIssue?>(null) }
        LaunchedEffect(query, refresh) {
            chatRequest({ issue = it }) { report = api.request(query.path()).report() }
        }
        val data = report
        val noProject = stringResource(Res.string.chat_history_no_project)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    A13nButton(onClick = { dates = true }, modifier = Modifier.weight(1f), mobilePadding = PaddingValues(8.dp), outlined = true) {
                        Text("${query.first} – ${query.last} UTC")
                    }
                    A13nTextButton(onClick = { refresh++ }, enabled = data != null) { Text(stringResource(Res.string.share_refresh)) }
                }
                UsageGroup.entries.forEach { group ->
                    val option = query.option(group)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        A13nTextButton(onClick = { picker = group }, enabled = data != null, modifier = Modifier.weight(1f)) {
                            Text(option?.let { stringResource(group.title) + " · " + it.label } ?: stringResource(group.all),
                                modifier = Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (option != null) A13nTextButton(onClick = { query = query.filter(group, null) }) { Text(stringResource(Res.string.usage_clear)) }
                    }
                }
                if (data == null) {
                    val error = issue
                    if (error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else ShareReadIssue(error) { refresh++ }
                }
            }
            if (data != null) {
                item {
                    UsageCard(stringResource(Res.string.usage_total), data.summary, null, query.cost)
                    if (data.summary.requests == 0L) Text(stringResource(Res.string.usage_empty), Modifier.padding(top = 12.dp))
                }
                if (data.summary.requests > 0) {
                    item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.usage_breakdown), style = MaterialTheme.typography.titleMedium)
                            A13nTextButton(onClick = { daily = !daily }) {
                                Text(stringResource(if (daily) Res.string.usage_groups else Res.string.usage_daily))
                            }
                        }
                        if (!daily) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                UsageGroup.entries.forEach { group ->
                                    FilterChip(query.group == group, { query = query.copy(group = group, offset = 0) },
                                        { Text(stringResource(group.title)) })
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(stringResource(Res.string.usage_order), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                                A13nTextButton(onClick = { query = query.copy(cost = !query.cost, offset = 0) }) {
                                    Text(stringResource(if (query.cost) Res.string.usage_cost else Res.string.usage_tokens))
                                }
                            }
                        }
                    }
                    if (!daily && (data.count > pageSize || query.offset > 0)) item {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            A13nTextButton({ query = query.copy(offset = query.offset - pageSize) }, enabled = query.offset > 0) {
                                Text(stringResource(Res.string.usage_prev))
                            }
                            Text("${query.offset / pageSize + 1} / ${(data.count + pageSize - 1) / pageSize}")
                            A13nTextButton({ query = query.copy(offset = query.offset + pageSize) }, enabled = query.offset + pageSize < data.count) {
                                Text(stringResource(Res.string.usage_next))
                            }
                        }
                    }
                    items(if (daily) data.daily else data.groups) { bucket ->
                        UsageCard(bucket.name, bucket.totals, data.summary, query.cost)
                    }
                }
            }
        }
        if (dates) UsageDates(query, { dates = false }) { first, last ->
            query = query.copy(first = first, last = last, model = null, offset = 0)
            dates = false
        }
        picker?.let { group ->
            if (data != null) ShareOptionDialog(stringResource(group.title), { picker = null }, {
                query = query.filter(group, it)
                picker = null
            }, options = data.options.getValue(group)) {
                if (group == UsageGroup.Project) A13nTextButton({
                    query = query.filter(group, ShareOption("", noProject))
                    picker = null
                }) { Text(noProject) }
            }
        }
    }
}

@Composable
private fun UsageCard(name: String, totals: UsageTotals, summary: UsageTotals?, byCost: Boolean) {
    val format = remember { NumberFormat.getIntegerInstance() }
    val color = if (summary == null) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = color)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(stringResource(Res.string.usage_volume, format.format(totals.tokens), format.format(totals.requests)),
                style = if (summary == null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge)
            if (summary != null) {
                val total = if (byCost) summary.usd?.toDoubleOrNull() else summary.tokens.toDouble()
                val value = if (byCost) totals.usd?.toDoubleOrNull() else totals.tokens.toDouble()
                if (total != null && total > 0 && value != null) {
                    val ratio = (value / total).toFloat().coerceIn(0f, 1f)
                    LinearProgressIndicator(progress = { ratio }, modifier = Modifier.fillMaxWidth())
                }
            }
            Text(stringResource(Res.string.usage_money, totals.usd?.let { "USD $it" } ?: "—"), style = MaterialTheme.typography.bodyMedium)
            if (totals.unknown > 0) Text(stringResource(Res.string.usage_unknown, format.format(totals.unknown)), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(Res.string.usage_io, format.format(totals.input), format.format(totals.output)), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(Res.string.usage_cache, format.format(totals.reads), format.format(totals.writes)), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun UsageDates(query: UsageQuery, dismiss: () -> Unit, apply: (LocalDate, LocalDate) -> Unit) {
    var first by remember { mutableStateOf(query.first) }
    var last by remember { mutableStateOf(query.last) }
    val valid = ChronoUnit.DAYS.between(first, last) in 0L..365L
    var choosingStart by remember { mutableStateOf<Boolean?>(null) }
    choosingStart?.let { start ->
        WorkspaceDatePicker(if (start) first else last, { choosingStart = null }) {
            if (start) first = it else last = it
            choosingStart = null
        }
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(stringResource(Res.string.usage_dates)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            for (days in listOf(1, 7, 30, 90)) {
                A13nTextButton(onClick = {
                    last = LocalDate.now(ZoneOffset.UTC)
                    first = last.minusDays(days - 1L)
                }) { Text(if (days == 1) stringResource(Res.string.usage_today) else stringResource(Res.string.usage_days, days)) }
            }
            A13nButton({ choosingStart = true }, Modifier.fillMaxWidth(), outlined = true) { Text(stringResource(Res.string.usage_from, first.toString())) }
            A13nButton({ choosingStart = false }, Modifier.fillMaxWidth(), outlined = true) { Text(stringResource(Res.string.usage_through, last.toString())) }
            if (!valid) Text(stringResource(Res.string.usage_date_error), color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        A13nTextButton(onClick = { apply(first, last) }, enabled = valid) { Text(stringResource(Res.string.action_ok)) }
    }, dismissButton = { A13nTextButton(onClick = dismiss) { Text(stringResource(Res.string.action_cancel)) } })
}
