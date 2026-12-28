package com.saurlax.a13ngo

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import okhttp3.HttpUrl

@Composable
internal fun RuntimeSources(
    plan: RuntimePlan,
    progress: RuntimeProgress? = null,
    running: Boolean = false,
    pause: () -> Unit = {},
    onSaved: (HttpUrl) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("runtime_sources", Context.MODE_PRIVATE) }
    var source by rememberSaveable {
        mutableStateOf(PackageSource.entries.firstOrNull { it.name == prefs.getString("index", null) } ?: PackageSource.Official)
    }
    var mirror by rememberSaveable { mutableStateOf(prefs.getString("mirror", "").orEmpty()) }
    val custom = source == PackageSource.Custom
    val url = remember(source, mirror, plan) { plan.directory(if (custom) mirror else source.base) }
    val received = progress?.bytes ?: 0L
    val installing = progress?.installing != null
    val failed = progress?.error
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().padding(horizontal = 22.dp)) {
            val scroll = rememberScrollState()
            LaunchedEffect(running, failed) { scroll.scrollTo(0) }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress != null) {
                    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            val title = when {
                                failed != null -> R.string.runtime_failed
                                installing -> R.string.installing
                                running -> R.string.downloading
                                else -> R.string.runtime_ready
                            }
                            Text(stringResource(title), style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            Text(stringResource(R.string.runtime_sizes, received.mib(), plan.total.mib()),
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            LinearProgressIndicator(progress = { received.toFloat() / plan.total }, modifier = Modifier.fillMaxWidth(),
                                trackColor = MaterialTheme.colorScheme.surface, gapSize = 0.dp, drawStopIndicator = {})
                            Text(if (running) stringResource(source.label) else stringResource(R.string.runtime_hint),
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    if (failed != null) Text(failed, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (running) {
                        progress.installing?.let { Text(stringResource(it)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        progress.current?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                    }
                    Text(stringResource(R.string.runtime_included), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val uvSize = plan.wheels.first().size
                    DownloadRow(stringResource(R.string.runtime_uv), progress.uvBytes, uvSize)
                    DownloadRow(stringResource(R.string.runtime_libraries), received - progress.uvBytes, plan.total - uvSize)
                    if (running) Text(stringResource(R.string.runtime_verified, (progress.verified - 1).coerceAtLeast(0), plan.wheels.size - 1),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
                if (!running) {
                    if (progress != null) Text(stringResource(R.string.runtime_sources), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.runtime_source_hint, plan.wheels.size - 1),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    Column(Modifier.selectableGroup()) {
                        PackageSource.entries.forEach { item ->
                            val selected = item == source
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton,
                                onClick = { source = item }), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                RadioButton(selected, onClick = null)
                                Text(stringResource(item.label))
                            }
                        }
                    }
                    if (custom) {
                        val invalid = mirror.isNotBlank() && url == null
                        OutlinedTextField(mirror, { mirror = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            shape = RoundedCornerShape(14.dp), label = { Text(stringResource(R.string.runtime_url)) },
                            placeholder = { Text("https://mirror.example.org/simple/") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = invalid,
                            supportingText = { Text(stringResource(if (invalid) R.string.runtime_invalid else R.string.runtime_files)) })
                    }
                }
            }
            Button(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp),
                enabled = if (running) !installing else url != null,
                onClick = {
                    if (running) pause() else if (url != null) {
                        prefs.edit().putString("index", source.name).apply {
                            if (custom) putString("mirror", url.toString())
                        }.apply()
                        onSaved(url)
                    }
                }) {
                Text(stringResource(when {
                    running && installing -> R.string.installing
                    running -> R.string.runtime_pause
                    progress == null -> R.string.runtime_save
                    failed != null -> R.string.retry
                    received == plan.total -> R.string.runtime_verify
                    received > 0 -> R.string.runtime_resume
                    else -> R.string.runtime_download
                }))
            }
        }
    }
}

private fun Long.mib() = this / 1048576.0

@Composable
private fun DownloadRow(label: String, bytes: Long, size: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(stringResource(R.string.runtime_sizes, bytes.mib(), size.mib()),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { bytes.toFloat() / size }, modifier = Modifier.fillMaxWidth(),
            gapSize = 0.dp, drawStopIndicator = {})
    }
}
