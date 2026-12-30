package com.saurlax.a13ngo

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.saurlax.a13ngo.ui.workspace.RuntimeDownload
import okhttp3.HttpUrl

@Composable
internal fun RuntimeSources(
    progress: RuntimeProgress,
    running: Boolean,
    pause: () -> Unit,
    onSaved: (HttpUrl) -> Unit,
) {
    val plan = progress.plan
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("runtime_sources", Context.MODE_PRIVATE) }
    var source by rememberSaveable {
        mutableStateOf(PackageSource.entries.firstOrNull { it.name == prefs.getString("index", null) } ?: PackageSource.Official)
    }
    var mirror by rememberSaveable { mutableStateOf(prefs.getString("mirror", "").orEmpty()) }
    val custom = source == PackageSource.Custom
    val url = remember(source, mirror, plan) { plan.directory(if (custom) mirror else source.base) }
    RuntimeDownload(
        progress.bytes, plan.total, progress.uvBytes, plan.wheels.first().size, progress.verified, plan.wheels.size - 1,
        running, progress.installing?.let { stringResource(it) }, progress.current, progress.error,
        PackageSource.entries.map { stringResource(it.label) }, source.ordinal, { source = PackageSource.entries[it] },
        custom, mirror, url != null, { mirror = it },
    ) {
        if (running) pause() else if (url != null) {
            prefs.edit().putString("index", source.name).apply {
                if (custom) putString("mirror", url.toString())
            }.apply()
            onSaved(url)
        }
    }
}
