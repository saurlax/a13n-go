package com.saurlax.a13ngo

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val ruleTypes = mapOf("once" to R.string.sch_once, "interval" to R.string.sch_interval, "cron" to R.string.sch_cron)
private fun localDateTime(value: String) = OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.systemDefault())

private data class Timing(
    val kind: String,
    val once: ZonedDateTime,
    val period: String,
    val cron: String,
    val zone: String,
) {
    fun rule(): JSONObject? {
        val result = JSONObject().put("kind", kind)
        return when (kind) {
            "once" -> result.put("run_at", once.toInstant().toString())
            "interval" -> period.toIntOrNull()?.takeIf { it >= 60 }?.let { result.put("interval_seconds", it) }
            else -> if (cron.isBlank() || cron.trim().length > 256 || zone.trim().length > 128) null
                else result.put("expression", cron.trim()).put("timezone", zone.trim().ifEmpty { null })
        }
    }
}

private fun timingOf(rule: JSONObject?) = Timing(
    rule?.getString("kind") ?: "once",
    rule?.scheduleValue("run_at")?.let(::localDateTime) ?: ZonedDateTime.now().plusHours(1).truncatedTo(ChronoUnit.MINUTES),
    rule?.scheduleValue("interval_seconds") ?: "3600",
    rule?.scheduleValue("expression") ?: "0 9 * * 1-5",
    rule?.scheduleValue("timezone") ?: ZoneId.systemDefault().id,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleEditor(api: ChatApi, row: JSONObject?, dismiss: () -> Unit, saved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(row?.getString("name").orEmpty()) }
    var prompt by remember { mutableStateOf(row?.getString("prompt").orEmpty()) }
    var enabled by remember { mutableStateOf(row?.getString("status") != "paused") }
    var target by remember { mutableStateOf(row?.getJSONObject("target") ?: JSONObject().put("mode", "new_thread")) }
    var timing by remember { mutableStateOf(timingOf(row?.getJSONObject("rule"))) }
    var max by remember { mutableStateOf(row?.scheduleValue("max_runs").orEmpty()) }
    var expires by remember { mutableStateOf(row?.scheduleValue("expires_at")?.let(::localDateTime)) }
    var late by remember { mutableStateOf(row?.scheduleValue("max_lateness_seconds") ?: "300") }
    var saving by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<ChatIssue?>(null) }
    var preview by remember(timing) { mutableStateOf<JSONObject?>(null) }
    var previewIssue by remember(timing) { mutableStateOf<ChatIssue?>(null) }
    var previewing by remember { mutableStateOf(false) }
    val recurring = timing.kind != "once"
    val maxInvalid = recurring && max.isNotEmpty() && (max.toLongOrNull() ?: 0L) <= (row?.getLong("run_count") ?: 0L)
    val lateInvalid = (late.toIntOrNull() ?: 0) !in 60..86400
    val rule = remember(timing) { timing.rule() }
    val past = if (recurring) expires?.isBefore(ZonedDateTime.now()) == true else timing.once.isBefore(ZonedDateTime.now())
    val canSave = !saving && !previewing && rule != null && !past && !maxInvalid && !lateInvalid &&
        name.isNotBlank() && name.trim().length <= 256 && prompt.isNotBlank() && prompt.trim().length <= 65536 &&
        (target.getString("mode") == "new_thread" || target.scheduleValue("thread_id") != null)
    val close = { if (!saving) dismiss() }
    ScheduleDialog(close) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = close, enabled = !saving) { Text(stringResource(R.string.sch_cancel)) }
            Text(stringResource(if (row == null) R.string.sch_create else R.string.sch_edit), Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Button(enabled = canSave, onClick = {
                if (!saving) {
                    val body = JSONObject().put("name", name.trim()).put("prompt", prompt.trim())
                        .put("status", if (enabled) "enabled" else "paused")
                        .put("target", target).put("rule", rule)
                        .put("max_runs", max.toLongOrNull()?.takeIf { recurring } ?: JSONObject.NULL)
                        .put("expires_at", expires?.takeIf { recurring }?.toInstant()?.toString() ?: JSONObject.NULL)
                        .put("max_lateness_seconds", late.toInt())
                    if (row != null) body.put("expected_version", row.getLong("version"))
                    saving = true
                    issue = null
                    scope.launch {
                        try {
                            chatRequest({ issue = it }) {
                                if (row == null) api.request(schedulePath, body) else api.request(row.scheduleUrl, body, "PATCH")
                                saved()
                            }
                        } finally { saving = false }
                    }
                }
            }) { Text(stringResource(R.string.chat_save)) }
        }
        if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
        issue?.let {
            ChatIssueText(it, Modifier.padding(horizontal = 16.dp))
            if (it.status == 409) Text(stringResource(R.string.sch_conflict), Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true,
                label = { Text(stringResource(R.string.sch_name)) }, isError = name.trim().length > 256)
            OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), enabled = !saving, minLines = 3, maxLines = 7,
                label = { Text(stringResource(R.string.sch_prompt)) }, isError = prompt.trim().length > 65536)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.schedule_enabled), Modifier.weight(1f))
                Switch(enabled, { enabled = it }, enabled = !saving)
            }
            HorizontalDivider()
            Text(stringResource(R.string.sch_when), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ruleTypes.forEach { (type, label) ->
                    FilterChip(selected = timing.kind == type, onClick = { timing = timing.copy(kind = type) },
                        label = { Text(stringResource(label)) }, enabled = !saving)
                }
            }
            when (timing.kind) {
                "once" -> ScheduleDate(timing.once, !saving) { timing = timing.copy(once = it) }
                "interval" -> NumberInput(R.string.sch_seconds, timing.period, rule == null, !saving) {
                    timing = timing.copy(period = it)
                }
                else -> {
                    OutlinedTextField(timing.cron, { timing = timing.copy(cron = it) }, Modifier.fillMaxWidth(),
                        enabled = !saving, label = { Text(stringResource(R.string.sch_expression)) }, singleLine = true,
                        supportingText = { Text(stringResource(R.string.sch_cron_hint)) })
                    OutlinedTextField(timing.zone, { timing = timing.copy(zone = it) }, Modifier.fillMaxWidth(),
                        enabled = !saving, singleLine = true, label = { Text(stringResource(R.string.sch_timezone)) },
                        supportingText = { Text(stringResource(R.string.sch_zone_hint)) })
                }
            }
            if (past && !recurring) Text(stringResource(R.string.sch_no_future), color = MaterialTheme.colorScheme.error)
            OutlinedButton(enabled = rule != null && !previewing && !saving, onClick = {
                val requested = timing
                previewIssue = null
                preview = null
                previewing = true
                scope.launch {
                    try {
                        chatRequest({ if (timing == requested) previewIssue = it }) {
                            val data = api.request("$schedulePath/preview", JSONObject().put("rule", rule))
                            if (timing == requested) preview = data
                        }
                    } finally { previewing = false }
                }
            }) { Text(stringResource(R.string.sch_preview)) }
            if (previewing) LinearProgressIndicator(Modifier.fillMaxWidth())
            previewIssue?.let { ChatIssueText(it) }
            preview?.let { result ->
                val times = result.getJSONArray("fire_times")
                val zone = if (timing.kind == "cron") result.getString("timezone") else ZoneId.systemDefault().id
                val zoneId = remember(zone) { if (zone in ZoneId.getAvailableZoneIds()) ZoneId.of(zone) else ZoneId.of("UTC") }
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (times.length() == 0) Text(stringResource(R.string.sch_no_future))
                        else {
                            Text(stringResource(R.string.sch_preview_zone, zoneId.id), style = MaterialTheme.typography.labelLarge)
                            for (i in 0 until times.length()) Text(scheduleTime(times.getString(i), zoneId))
                        }
                    }
                }
            }
            HorizontalDivider()
            ScheduleTarget(api, row, target, !saving) { target = it }
            HorizontalDivider()
            Text(stringResource(R.string.sch_limits), style = MaterialTheme.typography.titleMedium)
            if (recurring) {
                NumberInput(R.string.sch_max, max, maxInvalid, !saving) { max = it }
                if (maxInvalid) Text(stringResource(R.string.sch_max_error, row?.getLong("run_count") ?: 0L),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.sch_expires), Modifier.weight(1f))
                    Switch(expires != null, { expires = if (it) ZonedDateTime.now().plusDays(7).truncatedTo(ChronoUnit.MINUTES) else null },
                        enabled = !saving)
                }
                expires?.let { ScheduleDate(it, !saving) { date -> expires = date } }
                if (past) Text(stringResource(R.string.sch_no_future), color = MaterialTheme.colorScheme.error)
            }
            NumberInput(R.string.sch_late, late, lateInvalid, !saving) { late = it }
        }
    }
}

@Composable
private fun NumberInput(label: Int, text: String, invalid: Boolean, enabled: Boolean, update: (String) -> Unit) {
    OutlinedTextField(text, update, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, isError = invalid,
        label = { Text(stringResource(label)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
private fun ScheduleDate(value: ZonedDateTime, enabled: Boolean, update: (ZonedDateTime) -> Unit) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(enabled = enabled, onClick = {
            DatePickerDialog(context, { _, year, month, day ->
                update(value.with(LocalDate.of(year, month + 1, day)))
            }, value.year, value.monthValue - 1, value.dayOfMonth).show()
        }) { Text(value.toLocalDate().toString()) }
        OutlinedButton(enabled = enabled, onClick = {
            TimePickerDialog(context, { _, hour, minute -> update(value.with(LocalTime.of(hour, minute))) },
                value.hour, value.minute, true).show()
        }) { Text(value.format(DateTimeFormatter.ofPattern("HH:mm"))) }
    }
    Text("${value.zone.id} · ${value.offset}", style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
