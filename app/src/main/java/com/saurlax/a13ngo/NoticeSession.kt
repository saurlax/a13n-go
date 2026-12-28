package com.saurlax.a13ngo

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.util.Consumer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.isActive
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID
import java.util.WeakHashMap

private const val NOTICE_CHANNEL = "workspace_session"

private enum class NoticeType(val label: Int) {
    Completed(R.string.notice_completed), Input(R.string.notice_input), Failure(R.string.notice_failed),
    Scheduled(R.string.notice_schedule), Inbox(R.string.nav_inbox),
}

private class NoticePreferences {
    var enabled by mutableStateOf(false)
    var preview by mutableStateOf(false)
    var categories by mutableStateOf(NoticeType.entries.toSet())
    var connected by mutableStateOf(false)
    var allowed by mutableStateOf(false)
}

// Settings and monitor are siblings. Never key by origin: two logins may use different credentials.
private val sessions = WeakHashMap<ChatApi, NoticePreferences>()
private fun preferences(api: ChatApi) = sessions.getOrPut(api) { NoticePreferences() }

private fun NotificationManager.allowed() = areNotificationsEnabled() &&
    getNotificationChannel(NOTICE_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

private fun summaryFrames(api: ChatApi, after: String?) = callbackFlow<JSONObject> {
    val client = if (api.origin.startsWith("http:")) localChatSocket else remoteChatSocket
    val request = Request.Builder().url("${api.origin}/api/realtime/connect").header("Origin", api.origin).build()
    val socket = client.newWebSocket(request, object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(api.socketAuth())
            webSocket.send(JSONObject().put("version", 1).put("kind", "subscribe").put("channel", "notices")
                .put("stream", "summary").put("after", after).toString())
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            try {
                val message = JSONObject(text)
                if (message.optInt("version") != 1) {
                    close()
                } else if (message.optString("kind") == "ping") {
                    webSocket.send("""{"version":1,"kind":"pong"}""")
                } else {
                    val frame = message.optJSONObject("frame") ?: return
                    // On overflow reconnect from the last consumed cursor instead of dropping events.
                    if (trySend(frame).isFailure || frame.optString("kind") == "reset") close()
                }
            } catch (_: JSONException) {
                close()
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
        }
        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { close() }
        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { close() }
    })
    awaitClose { socket.cancel() }
}

private class SessionTray(private val activity: ComponentActivity, private val manager: NotificationManager) {
    private val targets = linkedMapOf<String, String>()

    fun consume(intent: Intent): String? = intent.action?.let { targets.remove(it) }

    fun clear() {
        for (tag in targets.keys) manager.cancel(tag, 0)
        targets.clear()
    }

    fun publish(event: JSONObject, settings: NoticePreferences) {
        val root = event.optJSONObject("notice")
        val payload = root ?: event.optJSONObject("inbox") ?: return
        val thread = if (!event.isNull("root_thread_id")) event.optString("root_thread_id")
            else if (!event.isNull("thread_id")) event.optString("thread_id") else return
        val type = if (root == null) {
            if (payload.optString("kind") == "needs_human") NoticeType.Input else NoticeType.Inbox
        } else when (root.optString("status")) {
            "suspended" -> NoticeType.Input
            "failed", "goal_incomplete" -> NoticeType.Failure
            "completed", "goal_verified" -> if (root.isNull("schedule_origin")) NoticeType.Completed else NoticeType.Scheduled
            else -> return
        }
        if (thread.isBlank() || !settings.enabled || type !in settings.categories) return
        if (!manager.allowed()) {
            settings.allowed = false
            return
        }
        val tag = UUID.randomUUID().toString()
        val intent = Intent(activity, MainActivity::class.java).setAction(tag)
        val tap = PendingIntent.getActivity(activity, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT)
        val builder = Notification.Builder(activity, NOTICE_CHANNEL)
            .setSmallIcon(R.drawable.ic_live_notice)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setContentTitle(activity.getString(if (type == NoticeType.Inbox) R.string.notice_update else type.label))
            .setContentIntent(tap).setAutoCancel(true).setTimeoutAfter(3_600_000L)
        if (settings.preview) {
            val brief = payload.optString("brief")
            builder.setContentText(brief).setStyle(Notification.BigTextStyle().bigText(brief))
        } else {
            builder.setContentText(activity.getString(R.string.notice_hidden))
        }
        try {
            manager.notify(tag, 0, builder.build())
            targets[tag] = thread
            if (targets.size > 24) {
                val oldest = targets.keys.first()
                manager.cancel(oldest, 0)
                targets.remove(oldest)
            }
        } catch (_: SecurityException) {
            settings.allowed = false
        }
    }
}

@Composable
internal fun SessionNotices(api: ChatApi, onThread: (ChatThread) -> Unit) {
    val activity = LocalActivity.current as ComponentActivity
    val manager = activity.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val settings = remember(api) { preferences(api) }
    val tray = remember(activity, api) { SessionTray(activity, manager) }
    val open by rememberUpdatedState(onThread)
    DisposableEffect(activity, api) {
        val listener = Consumer<Intent> { intent ->
            if (settings.enabled) tray.consume(intent)?.let { open(ChatThread(it, null)) }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) settings.allowed = manager.allowed()
        }
        activity.lifecycle.addObserver(observer)
        activity.addOnNewIntentListener(listener)
        onDispose {
            activity.removeOnNewIntentListener(listener)
            activity.lifecycle.removeObserver(observer)
            tray.clear()
            sessions.remove(api)
        }
    }
    LaunchedEffect(tray, settings.preview) { if (!settings.preview) tray.clear() }
    LaunchedEffect(tray, settings.enabled, settings.allowed) {
        if (!settings.enabled || !settings.allowed) {
            tray.clear()
            return@LaunchedEffect
        }
        var cursor: String? = null
        var backoff = 1000L
        try {
            while (isActive) {
                summaryFrames(api, cursor).collect { frame ->
                    when (frame.optString("kind")) {
                        "reset" -> cursor = null
                        "open" -> {
                            settings.connected = true
                            backoff = 1000L
                            if (!frame.optBoolean("resumed")) cursor = frame.optString("resume_cursor")
                        }
                        "invalidation" -> {
                            frame.optJSONObject("event")?.let { tray.publish(it, settings) }
                            cursor = frame.optString("resume_cursor")
                        }
                    }
                }
                settings.connected = false
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30000L)
            }
        } finally {
            settings.connected = false
        }
    }
}

@Composable
internal fun NativeNotifications(api: ChatApi) {
    val context = LocalContext.current
    val settings = remember(api) { preferences(api) }
    val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        settings.allowed = manager.allowed()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.notice_session), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        NoticeToggle(R.string.notice_enable, settings.enabled) { enabled ->
            settings.enabled = enabled
            if (enabled) {
                manager.createNotificationChannel(NotificationChannel(NOTICE_CHANNEL, context.getString(R.string.notice_channel), NotificationManager.IMPORTANCE_DEFAULT))
                settings.allowed = manager.allowed()
                if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
        if (settings.enabled) {
            if (!settings.allowed) {
                Text(stringResource(R.string.notice_blocked), color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = {
                    val channelBlocked = manager.areNotificationsEnabled()
                    val action = if (channelBlocked) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS
                    context.startActivity(Intent(action).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, NOTICE_CHANNEL))
                }) { Text(stringResource(R.string.notice_system)) }
            } else {
                Text(stringResource(if (settings.connected) R.string.notice_active else R.string.notice_connecting),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            HorizontalDivider()
            NoticeToggle(R.string.notice_preview, settings.preview) { settings.preview = it }
            Text(stringResource(R.string.notice_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider()
            NoticeType.entries.forEach { type ->
                NoticeToggle(type.label, type in settings.categories) { checked ->
                    settings.categories = if (checked) settings.categories + type else settings.categories - type
                }
            }
        }
    }
}

@Composable
private fun NoticeToggle(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 12.dp))
        Switch(checked, onCheckedChange = null)
    }
}
