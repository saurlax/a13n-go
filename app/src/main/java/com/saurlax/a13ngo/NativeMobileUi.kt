package com.saurlax.a13ngo

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.saurlax.a13ngo.ui.workspace.LiveMobilePage
import com.saurlax.a13ngo.ui.workspace.MobileModel

@Composable
internal fun NativeMobilePage(api: ChatApi, openModels: () -> Unit) {
    val session = remember(api) { NativeMobileSession(api) }
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("live_mobile", Context.MODE_PRIVATE) }
    val locale = LocalConfiguration.current.locales[0]
    val language = when {
        locale.language == "zh" && locale.country in setOf("", "CN", "SG") -> "zh-CN"
        locale.language == "pt" && locale.country == "BR" -> "pt-BR"
        else -> locale.language
    }
    var models by remember(api) { mutableStateOf<List<MobileModel>?>(null) }
    var preferredModelId by remember(preferences) { mutableStateOf(preferences.getString("model_id", null)) }
    var loading by remember(api) { mutableStateOf(true) }
    var refresh by remember(api) { mutableIntStateOf(0) }
    var issue by remember(api) { mutableStateOf<ChatIssue?>(null) }
    val selected = models?.firstOrNull { it.id == preferredModelId } ?: models?.firstOrNull()
    LaunchedEffect(api, refresh) {
        loading = true
        issue = null
        try {
            chatRequest({ issue = it }) {
                models = api.mobileModels()
            }
        } finally {
            loading = false
        }
    }
    DisposableEffect(session) { onDispose { session.dispose() } }

    LiveMobilePage(
        models, selected, choose = { id ->
            preferredModelId = id
            preferences.edit().putString("model_id", id).apply()
        },
        loading, refresh != 0 && loading, { refresh++ }, openModels,
        session.phase, session.paused, session.reply,
        start = { id, playback ->
            issue = null
            session.start(id, playback, language)
        },
        stop = session::stop, setPaused = session::setControlPaused,
        animation = { AnimatedGoLogo(it) },
        error = {
            issue?.let {
                ChatIssueText(it)
                if (models == null) TextButton(onClick = { refresh++ }) { Text(stringResource(R.string.retry)) }
            }
        },
        sessionError = { session.issue?.let { ChatIssueText(ChatIssue(it)) } },
    )
}
