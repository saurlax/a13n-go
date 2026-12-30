package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.components.A13nSelect
import com.saurlax.a13ngo.ui.components.A13nButton
import com.saurlax.a13ngo.ui.components.A13nTextField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun RuntimeDownload(
    received: Long, total: Long, uvBytes: Long, uvSize: Long, verified: Int, libraryCount: Int,
    running: Boolean, stage: String?, current: String?, failed: String?,
    sources: List<String>, source: Int, selectSource: (Int) -> Unit,
    custom: Boolean, mirror: String, valid: Boolean, changeMirror: (String) -> Unit,
    action: () -> Unit,
) {
    val installing = stage != null
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxSize().padding(horizontal = 22.dp)) {
            val scroll = rememberScrollState()
            LaunchedEffect(running, failed) { scroll.scrollTo(0) }
            Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        val title = when {
                            failed != null -> Res.string.runtime_failed
                            installing -> Res.string.installing
                            running -> Res.string.downloading
                            else -> Res.string.runtime_ready
                        }
                        Text(stringResource(title), style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        Text(stringResource(Res.string.runtime_sizes, received.mib(), total.mib()),
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        LinearProgressIndicator(progress = { received.toFloat() / total }, modifier = Modifier.fillMaxWidth(),
                            trackColor = MaterialTheme.colorScheme.surface, gapSize = 0.dp, drawStopIndicator = {})
                        Text(if (running) sources[source] else stringResource(Res.string.runtime_hint),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (failed != null) Text(failed, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                if (running) {
                    stage?.let { Text(it); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    current?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                }
                DownloadRow(stringResource(Res.string.runtime_uv), uvBytes, uvSize)
                DownloadRow(stringResource(Res.string.runtime_libraries), received - uvBytes, total - uvSize)
                if (running) {
                    Text(stringResource(Res.string.runtime_verified, (verified - 1).coerceAtLeast(0), libraryCount),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                } else {
                    A13nSelect(stringResource(Res.string.runtime_sources), sources.indices.toList(), source, true,
                        { sources[it] }, selectSource)
                    if (custom) {
                        val invalid = mirror.isNotBlank() && !valid
                        A13nTextField(mirror, changeMirror, modifier = Modifier.fillMaxWidth(), singleLine = true,
                            mobileShape = RoundedCornerShape(14.dp), label = { Text(stringResource(Res.string.runtime_url)) },
                            placeholder = { Text("https://mirror.example.org/simple/") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), isError = invalid,
                            supportingText = if (invalid) ({ Text(stringResource(Res.string.runtime_invalid)) }) else null)
                    }
                }
            }
            A13nButton(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp),
                enabled = if (running) !installing else valid,
                onClick = action) {
                Text(stringResource(when {
                    running && installing -> Res.string.installing
                    running -> Res.string.runtime_pause
                    failed != null -> Res.string.retry
                    received == total -> Res.string.runtime_verify
                    received > 0 -> Res.string.runtime_resume
                    else -> Res.string.runtime_download
                }))
            }
        }
    }
}

private fun Long.mib(): String {
    val tenths = (this * 10 + 524288) / 1048576
    return "${tenths / 10}.${tenths % 10}"
}

@Composable
private fun DownloadRow(label: String, bytes: Long, size: Long) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(stringResource(Res.string.runtime_sizes, bytes.mib(), size.mib()),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { bytes.toFloat() / size }, modifier = Modifier.fillMaxWidth(),
            gapSize = 0.dp, drawStopIndicator = {})
    }
}
