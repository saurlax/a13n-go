package com.saurlax.a13ngo.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.saurlax.a13ngo.R

private const val CHAT_NOTICE = 44
internal const val NOTICE = 42
private const val CHANNEL = "live_voice"
internal const val REPLY_NOTICE = 43
private const val REPLY_CHANNEL = "live_replies"

private fun Context.openMobile() = PendingIntent.getActivity(
    this, 0, Intent(this, com.saurlax.a13ngo.MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
)

internal fun Context.showLiveReply(text: String) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(
        REPLY_CHANNEL, getString(R.string.live_reply_channel), NotificationManager.IMPORTANCE_HIGH,
    ))
    val notification = Notification.Builder(this, REPLY_CHANNEL)
        .setSmallIcon(R.drawable.ic_live_notice)
        .setContentTitle(getString(R.string.chat_live_mobile))
        .setContentText(text)
        .setStyle(Notification.BigTextStyle().bigText(text))
        .setContentIntent(openMobile())
        // Android redacts private heads-up notifications during screen sharing.
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setAutoCancel(true)
        .setTimeoutAfter(10_000)
        .build()
    manager.notify(REPLY_NOTICE, notification)
}

internal fun Context.ensureMobileChannel(): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.mobile_name),
        NotificationManager.IMPORTANCE_LOW))
    return mobileControlsEnabled()
}

internal fun Context.mobileControlsEnabled(): Boolean {
    val manager = getSystemService(NotificationManager::class.java)
    val channel = manager.getNotificationChannel(CHANNEL) ?: return false
    return manager.areNotificationsEnabled() && channel.importance != NotificationManager.IMPORTANCE_NONE
}

// Blocking a channel removes its notifications without sending their delete intents.
internal fun Context.watchMobileGrant(revoke: () -> Unit): BroadcastReceiver {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) return revoke()
            if (!intent.getBooleanExtra(NotificationManager.EXTRA_BLOCKED_STATE, false)) return
            if (intent.action == NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED ||
                intent.getStringExtra(NotificationManager.EXTRA_NOTIFICATION_CHANNEL_ID) == CHANNEL) revoke()
        }
    }
    registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
        addAction(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED)
        addAction(NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED)
    })
    return receiver
}

class MobileControls : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val voice = VoiceService.pending
        if (voice == null) {
            MobileService.current?.session?.controlChat(intent.action)
            return
        }
        when (intent.action) {
            "end-${voice.id}" -> voice.stop()
            "pause-${voice.id}" -> voice.setPaused?.invoke(true)
            "resume-${voice.id}" -> voice.setPaused?.invoke(false)
        }
    }
}

internal fun Context.controlNotice(
    id: String, title: Int, shortText: Int, detail: String, paused: Boolean,
    icon: Int = R.drawable.ic_live_notice, canPause: Boolean = true,
): Notification {
    fun command(name: String) = PendingIntent.getBroadcast(this, 0,
        Intent(this, MobileControls::class.java).setAction("$name-$id"), PendingIntent.FLAG_IMMUTABLE)
    val end = command("end")
    return Notification.Builder(this, CHANNEL)
        .setSmallIcon(icon)
        .setContentTitle(getString(title))
        .setContentText(detail)
        .setStyle(Notification.BigTextStyle().bigText(detail))
        .setContentIntent(openMobile())
        .setDeleteIntent(end)
        .setOngoing(true).setOnlyAlertOnce(true)
        .apply {
            if (Build.VERSION.SDK_INT >= 36 && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                setShortCriticalText(getString(shortText))
                setRequestPromotedOngoing(true)
            }
            if (canPause) {
                val label = if (paused) R.string.mobile_resume else R.string.mobile_pause
                addAction(Notification.Action.Builder(null, getString(label), command(if (paused) "resume" else "pause")).build())
            }
        }
        .addAction(Notification.Action.Builder(null, getString(R.string.voice_end), end).build())
        .build()
}

internal fun Context.showChatControls(id: String, paused: Boolean) {
    val status = if (paused) R.string.mobile_paused else R.string.mobile_control
    val detail = getString(if (paused) R.string.mobile_paused else R.string.mobile_control_detail)
    getSystemService(NotificationManager::class.java).notify(CHAT_NOTICE,
        controlNotice(id, R.string.mobile_chat, status, detail, paused))
}

internal fun Context.cancelChatControls() = getSystemService(NotificationManager::class.java).cancel(CHAT_NOTICE)
