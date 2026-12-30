package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.LocalDesktopUi
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.json.JSONObject

private enum class RuntimeAction(val path: String, val label: StringResource) {
    Start("start", Res.string.ext_start),
    Desktop("start", Res.string.ext_desktop),
    Restart("restart", Res.string.ext_restart),
    Reinstall("reinstall", Res.string.ext_reinstall),
    Stop("stop", Res.string.ext_stop),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExtensionEnvironments(api: WorkspaceApi, actions: ExtensionActions) {
    var runtime by remember { mutableStateOf<JSONObject?>(null) }
    var observed by remember { mutableStateOf<List<JSONObject>?>(null) }
    var profiles by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var profileId by remember { mutableStateOf<String?>(null) }
    var project by remember { mutableStateOf("") }
    var preflight by remember { mutableStateOf<JSONObject?>(null) }
    var result by remember { mutableStateOf<JSONObject?>(null) }
    suspend fun refreshRuntime() {
        runtime = api.request("/api/envd")
        observed = api.request("/api/environment-monitoring").getJSONArray("environments").objects()
    }
    LaunchedEffect(actions.revision) {
        actions.run {
            result = null
            preflight = null
            runtime = null
            observed = null
            chatRequest({ actions.issue = it }) { refreshRuntime() }
            profiles = api.request("/api/selectors").getJSONArray("environments").objects()
            if (profiles.none { it.getString("profile_id") == profileId }) profileId = profiles.firstOrNull()?.getString("profile_id")
        }
    }
    val desktop = LocalDesktopUi.current
    val actionSize = if (desktop) Modifier else Modifier.fillMaxWidth()
    val status = runtime
    val profile = profiles.find { it.getString("profile_id") == profileId }
    val preparing = status?.optBoolean("preparing") == true
    val enabled = !actions.busy && !preparing
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (profile != null) item {
            ExtensionTitle(stringResource(Res.string.ext_check))
            ExtensionChoice(profile.getString("name"), profiles.map { it.getString("name") }, !actions.busy) {
                profileId = profiles[it].getString("profile_id")
                preflight = null
            }
            ExtensionNote(profile.getString("description"), Modifier.padding(vertical = 6.dp))
            if (profile.getBoolean("release_owned")) {
                val id = profile.getString("profile_id")
                val permitted = id != "environment-desktop" || status?.getBoolean("computer_use_allowed") == true
                A13nTextField(project, { project = it; preflight = null }, Modifier.fillMaxWidth(), enabled = !actions.busy,
                    hint = stringResource(Res.string.ext_project))
                val title = stringResource(Res.string.ext_run_check)
                val warning = stringResource(Res.string.ext_preflight_message, profile.getString("name"), project.ifBlank { stringResource(Res.string.ext_staging) })
                A13nButton({
                    actions.confirmation = ExtensionConfirmation(title, warning) {
                        preflight = null
                        val request = JSONObject().put("profile_id", id)
                        if (project.isNotBlank()) request.put("project_path", project)
                        preflight = JSONObject(api.extensionPost("/api/environments/preflight", request))
                        refreshRuntime()
                    }
                }, actionSize.padding(top = 6.dp), enabled = enabled && permitted && project.length <= 4096) { Text(title) }
                if (!permitted) ExtensionNote(stringResource(Res.string.ext_desktop_disabled))
                preflight?.let { Readiness(it) }
            } else ExtensionNote(stringResource(Res.string.ext_custom))
        }
        if (status != null) {
            val running = status.getInt("running_devices")
            val installed = status.getBoolean("installed")
            val managed = status.getString("source") == "managed"
            item {
                HorizontalDivider()
                ExtensionTitle(stringResource(Res.string.ext_runtime))
                Text(stringResource(Res.string.ext_running, status.getString("host"), running))
                val version = status.extensionText("verified_version").ifBlank { status.extensionText("required_version") }
                ExtensionNote(listOfNotNull(stringResource(if (installed) Res.string.ext_installed else Res.string.ext_missing),
                    version.takeIf { it.isNotBlank() }, status.getString("source")).joinToString(" · "))
                if (status.getBoolean("restart_required")) Text(stringResource(Res.string.ext_restart_required), color = MaterialTheme.colorScheme.error)
                if (preparing || status.getString("phase") != "idle") {
                    ExtensionNote(stringResource(Res.string.ext_preparing, status.getString("phase")))
                    val total = status.optLong("total_bytes", 0)
                    if (total > 0) LinearProgressIndicator(progress = { (status.getLong("downloaded_bytes").toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth())
                }
                status.extensionText("error").takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                result?.let { Readiness(it) }
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (action in RuntimeAction.entries) {
                        if (action == RuntimeAction.Reinstall && !managed) continue
                        if (action == RuntimeAction.Desktop && !status.getBoolean("computer_use_allowed")) continue
                        if (action == RuntimeAction.Stop && running == 0) continue
                        val title = stringResource(action.label)
                        val warning = stringResource(when (action) {
                            RuntimeAction.Desktop -> Res.string.ext_desktop_warning
                            RuntimeAction.Start -> Res.string.ext_start_warning
                            else -> Res.string.ext_stop_warning
                        }, status.getString("host"))
                        A13nButton({
                            actions.confirmation = ExtensionConfirmation(title, warning) {
                                result = null
                                preflight = null
                                val body = when (action) {
                                    RuntimeAction.Start, RuntimeAction.Desktop -> JSONObject().put("computer_use", action == RuntimeAction.Desktop)
                                    else -> JSONObject().put("confirm", true)
                                }
                                val response = api.extensionPost("/api/envd/${action.path}", body)
                                if (action != RuntimeAction.Stop) result = JSONObject(response)
                                refreshRuntime()
                            }
                        }, actionSize, enabled = enabled, outlined = true) {
                            if (action == RuntimeAction.Stop) Text(title, color = MaterialTheme.colorScheme.error) else Text(title)
                        }
                    }
                }
            }
            items(status.getJSONArray("instances").objects()) { instance ->
                Text(instance.getString("device_id"), style = MaterialTheme.typography.titleSmall)
                val mode = when {
                    instance.getBoolean("sandbox") -> Res.string.ext_sandbox
                    instance.getBoolean("computer_use") -> Res.string.ext_control
                    else -> Res.string.ext_direct
                }
                ExtensionNote(stringResource(mode) + " · " + stringResource(if (instance.getBoolean("running")) Res.string.ext_active else Res.string.ext_inactive))
                val roots = instance.getJSONArray("roots").strings()
                if (roots.isNotEmpty()) ExtensionNote(roots.joinToString("\n"))
            }
            items(status.getJSONArray("readiness").objects().filter { value ->
                value.getString("profile_id") != result?.getString("profile_id") && value.getString("profile_id") != preflight?.getString("profile_id")
            }) { Readiness(it) }
        }
        observed?.let { devices ->
            item {
                HorizontalDivider()
                ExtensionTitle(stringResource(Res.string.ext_monitor))
                if (devices.isEmpty()) ExtensionNote(stringResource(Res.string.ext_no_devices))
            }
            items(devices) { device ->
                Text(device.getString("name"), style = MaterialTheme.typography.titleSmall)
                ExtensionNote("${device.getString("transport")} · ${device.getString("status")}")
                val roots = device.getJSONArray("roots").strings()
                if (roots.isNotEmpty()) ExtensionNote(roots.joinToString("\n"))
            }
        }
    }
}

@Composable
private fun Readiness(result: JSONObject) {
    val ready = result.getBoolean("ready")
    val label = stringResource(if (ready) Res.string.ext_ready else Res.string.ext_unready)
    Surface(shape = MaterialTheme.shapes.medium, color = if (ready) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$label · ${result.getString("profile_id")}", style = MaterialTheme.typography.titleSmall)
            Text(result.getString("message"), style = MaterialTheme.typography.bodyMedium)
            for ((key, name) in listOf("observe_ready" to Res.string.ext_observe, "input_ready" to Res.string.ext_input)) {
                if (!result.isNull(key)) Text(stringResource(name) + ": " + stringResource(if (result.getBoolean(key)) Res.string.ext_ready else Res.string.ext_unready))
            }
            result.getJSONArray("instructions").strings().forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
