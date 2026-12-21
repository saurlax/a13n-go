package com.saurlax.a13ngo.mobile

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.os.PowerManager
import android.content.*
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.ServiceInfo
import android.net.LocalSocket
import android.os.Build
import com.saurlax.a13ngo.R
import org.json.JSONObject

private const val NOTICE = 42
private const val CHANNEL = "live_voice"

internal class VoiceController(private val activity: Activity) {
    var current: VoiceSession? = null
        private set
    private var dialog: AlertDialog? = null
    private var permissionCode = 100

    fun open(request: JSONObject, peer: LocalSocket) {
        val input = request.optInt("input")
        val output = request.optInt("output")
        val run = request.optString("run")
        if (current != null || !activity.hasWindowFocus() || activity.isDestroyed || run.isBlank() ||
            input !in 8000..48000 || output !in 8000..48000) {
            peer.close()
            return
        }
        val session = VoiceSession(run, peer, input, output) {
            current = null
            dialog?.dismiss()
            dialog = null
            permissionCode++
        }
        current = session
        session.watch()
        dialog = AlertDialog.Builder(activity).setTitle(R.string.voice_start)
            .setMessage(R.string.voice_consent)
            .setNegativeButton(android.R.string.cancel) { _, _ -> session.stop() }
            .setOnCancelListener { session.stop() }
            .setPositiveButton(R.string.voice_start) { _, _ ->
                if (current !== session) return@setPositiveButton
                val permissions = mutableListOf(RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) permissions.add(POST_NOTIFICATIONS)
                val missing = permissions.filter { activity.checkSelfPermission(it) != PERMISSION_GRANTED }
                if (missing.isEmpty()) onPermission(permissionCode)
                else activity.requestPermissions(missing.toTypedArray(), permissionCode)
            }.show().apply { getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true }
    }

    fun onPermission(code: Int) {
        val session = current ?: return
        if (code != permissionCode) return
        val manager = activity.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, activity.getString(R.string.mobile_name),
            NotificationManager.IMPORTANCE_LOW))
        if (activity.checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED ||
            !manager.areNotificationsEnabled() || manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE ||
            activity.isFinishing || activity.isDestroyed || VoiceService.pending != null) {
            session.stop()
            return
        }
        VoiceService.pending = session
        try {
            activity.startForegroundService(Intent(activity, VoiceService::class.java).setAction(session.id))
        } catch (_: IllegalStateException) {
            session.stop()
        } catch (_: SecurityException) {
            session.stop()
        }
    }

    fun stop() = current?.stop()
}

class VoiceService : Service() {
    companion object {
        internal var pending: VoiceSession? = null
    }
    private var active: VoiceSession? = null
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { active?.stop() }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    private fun notice(session: VoiceSession): Notification {
        val end = PendingIntent.getService(this, 0, Intent(this, VoiceService::class.java)
            .setAction("end-" + session.id), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(if (session.muted) R.drawable.ic_mobile_mute else R.drawable.ic_mobile_mic)
            .setContentTitle(getString(R.string.mobile_name))
            .setContentText(getString(if (session.muted) R.string.voice_muted else R.string.voice_listening))
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, com.saurlax.a13ngo.MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.voice_end), end).build()).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = pending
        if (session == null) stopSelf()
        else if (intent?.action == "end-" + session.id) session.stop()
        else if (intent?.action == session.id) {
            active = session
            session.onStop = {
                active = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            try {
                startForeground(NOTICE, notice(session), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
                session.update = { getSystemService(NotificationManager::class.java).notify(NOTICE, notice(session)) }
                if (getSystemService(KeyguardManager::class.java).isDeviceLocked ||
                    !getSystemService(PowerManager::class.java).isInteractive) session.stop()
                else session.start()
            } catch (_: SecurityException) {
                session.stop()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(screen)
        active?.stop()
        super.onDestroy()
    }
}
