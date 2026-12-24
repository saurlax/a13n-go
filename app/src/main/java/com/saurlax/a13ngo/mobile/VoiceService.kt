package com.saurlax.a13ngo.mobile

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.os.PowerManager
import android.content.*
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.ServiceInfo
import android.net.LocalSocket
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import com.saurlax.a13ngo.R
import org.json.JSONObject

internal class VoiceController(
    private val activity: Activity,
    private val ready: (VoiceSession) -> Unit,
    private val ended: (String) -> Unit,
) {
    var current: VoiceSession? = null
        private set
    private var dialog: AlertDialog? = null
    private var permissionCode = 100
    private enum class Authorization { Confirm, Accessibility, Permissions, Projection }
    private var authorization = Authorization.Confirm

    fun open(request: JSONObject, peer: LocalSocket) {
        val input = request.optInt("input")
        val output = request.optInt("output")
        val run = request.optString("run")
        if (current != null || MobileService.current?.session != null ||
            !activity.hasWindowFocus() || activity.isDestroyed || run.isBlank() ||
            input !in 8000..48000 || (output != 0 && output !in 8000..48000)) {
            peer.close()
            return
        }
        val revocation = activity.watchMobileGrant { stop() }
        val session = VoiceSession(run, peer, input, output, ready) {
            activity.unregisterReceiver(revocation)
            ended(run)
            current = null
            dialog?.dismiss()
            dialog = null
            permissionCode++
        }
        current = session
        authorization = Authorization.Confirm
        session.watch()
        val consent = activity.getString(R.string.voice_consent)
        val needsAccessibility = MobileService.current == null
        dialog = AlertDialog.Builder(activity).setTitle(R.string.voice_start)
            .setMessage(if (needsAccessibility) {
                "$consent\n\n" + activity.getString(R.string.voice_accessibility_setup)
            } else consent)
            .setNegativeButton(android.R.string.cancel) { _, _ -> session.stop() }
            .setOnCancelListener { session.stop() }
            .setPositiveButton(R.string.voice_start) { _, _ ->
                if (current !== session) return@setPositiveButton
                if (MobileService.current == null) {
                    authorization = Authorization.Accessibility
                    if (!openMobileAccessibilitySettings(activity) { intent ->
                        activity.startActivityForResult(intent, permissionCode)
                    }) session.stop()
                } else requestPermissions()
            }.show().apply { getButton(AlertDialog.BUTTON_POSITIVE).filterTouchesWhenObscured = true }
    }

    private fun requestPermissions() {
        authorization = Authorization.Permissions
        val permissions = mutableListOf(RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) permissions.add(POST_NOTIFICATIONS)
        val missing = permissions.filter { activity.checkSelfPermission(it) != PERMISSION_GRANTED }
        if (missing.isEmpty()) onPermission(permissionCode)
        else activity.requestPermissions(missing.toTypedArray(), permissionCode)
    }

    fun onPermission(code: Int) {
        val session = current ?: return
        if (code != permissionCode || authorization != Authorization.Permissions) return
        if (activity.checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED || !activity.ensureMobileChannel() ||
            activity.isFinishing || activity.isDestroyed || VoiceService.pending != null) {
            session.stop()
            return
        }
        val projection = activity.getSystemService(MediaProjectionManager::class.java)
        val consent = if (Build.VERSION.SDK_INT >= 34) {
            projection.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else projection.createScreenCaptureIntent()
        authorization = Authorization.Projection
        try {
            activity.startActivityForResult(consent, permissionCode)
        } catch (_: ActivityNotFoundException) {
            session.stop()
        }
    }

    fun onScreenPermission(code: Int, result: Int, data: Intent?) {
        val session = current ?: return
        if (code != permissionCode) return
        if (authorization == Authorization.Accessibility) {
            val service = ComponentName(activity, MobileService::class.java)
            val manager = activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
            val enabled = manager.getEnabledAccessibilityServiceList(
                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
            ).any { info ->
                val candidate = info.resolveInfo.serviceInfo
                service == ComponentName(candidate.packageName, candidate.name)
            }
            if (enabled) requestPermissions() else session.stop()
            return
        }
        if (authorization != Authorization.Projection) return
        if (result != Activity.RESULT_OK || data == null || MobileService.current == null || !activity.mobileControlsEnabled() ||
            activity.isFinishing || activity.isDestroyed || VoiceService.pending != null) {
            session.stop()
            return
        }
        VoiceService.pending = session
        try {
            activity.startForegroundService(Intent(activity, VoiceService::class.java)
                .setAction(session.id).putExtra("projection", data))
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

    override fun onBind(intent: Intent?) = null

    private fun notice(session: VoiceSession): Notification {
        val status = when {
            !session.recording -> R.string.live_connecting
            session.paused -> R.string.mobile_paused
            session.muted -> R.string.voice_muted
            else -> R.string.voice_listening
        }
        val work = if (session.paused) VoiceSession.Work.IDLE else session.work
        val shortText = when {
            session.paused -> R.string.mobile_paused
            work == VoiceSession.Work.THINKING -> R.string.voice_thinking
            work == VoiceSession.Work.ACTING -> R.string.voice_acting
            session.muted -> R.string.voice_quiet
            else -> R.string.voice_live
        }
        val icon = when (work) {
            VoiceSession.Work.THINKING -> R.drawable.live_thinking
            VoiceSession.Work.ACTING -> R.drawable.live_acting
            VoiceSession.Work.IDLE -> R.drawable.ic_live_notice
        }
        // Respect an explicit opt-out on devices upgraded from separate reply notifications.
        val reply = session.reply.takeIf {
            it.isNotEmpty() && session.canShowReply?.invoke() == true &&
                getSystemService(NotificationManager::class.java).getNotificationChannel("live_replies")
                    ?.importance != NotificationManager.IMPORTANCE_NONE
        }.orEmpty()
        val detail = buildString {
            if (session.toolFailed) appendLine(getString(R.string.voice_tool_failed))
            if (reply.isNotEmpty()) appendLine(reply)
            else if (work != VoiceSession.Work.IDLE) appendLine(getString(shortText))
            appendLine(getString(status))
            append(getString(if (session.paused) R.string.voice_pause_detail else R.string.voice_share_detail))
        }
        return controlNotice(session.id, R.string.chat_live_mobile, shortText, detail, session.paused,
            icon, canPause = session.recording, reply = reply)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = pending
        if (session == null) stopSelf()
        else if (intent?.action == session.id && active == null) {
            active = session
            session.onStop = {
                active = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
            try {
                startForeground(NOTICE, notice(session), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                @Suppress("DEPRECATION")
                val consent = intent.getParcelableExtra<Intent>("projection")
                val projection = consent?.let {
                    getSystemService(MediaProjectionManager::class.java).getMediaProjection(Activity.RESULT_OK, it)
                }
                if (projection == null) {
                    session.stop()
                    return START_NOT_STICKY
                }
                session.screen = ScreenCapture(projection, session::stop)
                session.update = { getSystemService(NotificationManager::class.java).notify(NOTICE, notice(session)) }
                if (!mobileControlsEnabled() || getSystemService(KeyguardManager::class.java).isDeviceLocked ||
                    !getSystemService(PowerManager::class.java).isInteractive) session.stop()
                else session.authorized()
            } catch (_: SecurityException) {
                session.stop()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        active?.stop()
        super.onDestroy()
    }
}
