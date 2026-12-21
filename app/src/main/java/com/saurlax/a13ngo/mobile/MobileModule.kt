package com.saurlax.a13ngo.mobile

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import com.saurlax.a13ngo.MainActivity
import com.saurlax.a13ngo.R
import org.json.JSONObject
import java.util.concurrent.CompletableFuture

private typealias Reply = CompletableFuture<JSONObject>
private fun Reply.fail(reason: String) = complete(JSONObject().put("error", reason))
private fun Reply.accept(accepted: Boolean) = complete(JSONObject().put("accepted", accepted))

// All state transitions, including approval callbacks, run on the main thread.
class MobileModule(private val activity: Activity) {
    internal val voice = VoiceController(activity)

    fun shutdown() {
        voice.stop()
        close()
    }

    private val main = Handler(Looper.getMainLooper())
    private val nodes = MobileNodes()
    private var owner: String? = null
    private var pkg = ""
    private var mode = R.string.mobile_control
    private var paused = false
    private var audio: VoiceSession? = null
    private var waiting: (() -> Unit)? = null
    private var expires = 0L
    private var service: MobileService? = null
    private var dialog: AlertDialog? = null
    private var pending: Reply? = null
    private var bar: MobileCapsule? = null
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = close()
    }

    private fun unlocked() = activity.getSystemService(PowerManager::class.java).isInteractive &&
        !activity.getSystemService(KeyguardManager::class.java).isDeviceLocked

    private fun active() = unlocked() && SystemClock.elapsedRealtime() < expires &&
        service != null && service === MobileService.current

    fun handle(request: JSONObject, result: Reply) {
        val run = request.optString("run")
        val method = request.optString("method")
        val args = request.optJSONObject("args") ?: JSONObject()
        if (run.isBlank()) {
            result.fail("Missing run")
            return
        }
        if (method == "stop") {
            if (run == owner) close()
            result.accept(true)
            return
        }
        if (method == "open" && owner == null) {
            open(run, args.optString("package"), result)
            return
        }
        if (owner != run || pending != null || !active()) {
            result.fail("No available Live Mobile grant for this run")
            return
        }
        if (paused) {
            pending = result
            waiting = {
                if (method == "snapshot") handle(request, result)
                else result.fail("User took over. Discard the old action and take a new snapshot.")
            }
            return
        }
        val host = checkNotNull(service)
        if (method == "return_to_go") {
            close()
            host.startActivity(Intent(host, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            result.accept(true)
            return
        }
        val root = host.rootInActiveWindow
        if (root == null || root.packageName != pkg) {
            nodes.clear()
            result.fail("Shared app is not foreground. Check the screen before requesting a snapshot.")
            return
        }
        if (method == "snapshot") {
            checkNotNull(bar).show(mode, summary = activity.getString(R.string.mobile_read))
            result.complete(nodes.snapshot(root, pkg))
            return
        }
        if (mode == R.string.mobile_guide) {
            result.fail("Guide is read-only. Describe the steps to the user.")
            return
        }
        val window = root.windowId
        val input = if (method == "back") {
            nodes.clear()
            Input(activity.getString(R.string.mobile_back), null, false) { host.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK) }
        } else nodes.prepare(activity, root, method, args)
        if (input == null) {
            result.fail("Stale node or unsupported action")
            return
        }
        pending = result
        fun dispatch() {
            val current = if (active()) host.rootInActiveWindow else null
            if (!paused && pending === result && !result.isDone && current?.packageName == pkg &&
                current.windowId == window) {
                pending = null
                val accepted = input.perform()
                val summary = when {
                    !accepted -> null
                    method == "type" -> activity.getString(R.string.mobile_typing)
                    else -> input.description
                }
                checkNotNull(bar).show(mode, summary = summary)
                result.accept(accepted)
            } else close()
        }
        if (input.confirm) checkNotNull(bar).show(mode, input, approve = ::dispatch)
        else dispatch()
    }

    private fun pause() {
        if (paused || !active()) return
        paused = true
        audio?.pauseInput()
        nodes.clear()
        // Never replay an input that was pending when the user took over.
        pending?.let { reply ->
            waiting = { reply.fail("User took over. Discard the old action and take a new snapshot.") }
        }
        checkNotNull(bar).show(R.string.mobile_paused, resume = ::resume)
    }

    private fun resume() {
        if (!paused || !active() || pending?.isDone == true) return
        paused = false
        audio?.resumeInput()
        checkNotNull(bar).show(mode)
        val next = waiting
        waiting = null
        pending = null
        next?.invoke()
    }

    private fun open(run: String, target: String, result: Reply) {
        if (!unlocked() || !activity.hasWindowFocus() || activity.isFinishing || activity.isDestroyed) {
            result.fail("Bring a13n Go to the foreground")
            return
        }
        dialog?.dismiss()
        val host = MobileService.current
        if (host == null) {
            val settings = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            val notice = AlertDialog.Builder(activity).setTitle(R.string.mobile_name)
                .setMessage(R.string.mobile_access).setNegativeButton(android.R.string.cancel, null)
            if (settings.resolveActivity(activity.packageManager) != null) {
                notice.setPositiveButton(android.R.string.ok) { _, _ -> activity.startActivity(settings) }
            }
            dialog = notice.show()
            result.fail(activity.getString(R.string.mobile_access))
            return
        }
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(target)
        val info = activity.packageManager.resolveActivity(launch, 0)?.activityInfo
        if (info == null || !info.exported || info.packageName != target || target == activity.packageName) {
            result.fail("No external launcher for that package")
            return
        }
        launch.setClassName(target, info.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        owner = run
        pkg = target
        pending = result
        service = host
        host.session = this
        activity.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        dialog = AlertDialog.Builder(activity).setTitle(R.string.mobile_name)
            .setMessage(activity.getString(R.string.mobile_share, info.loadLabel(activity.packageManager), pkg))
            .setNegativeButton(android.R.string.cancel) { _, _ -> close() }
            .setOnCancelListener { close() }
            .setNeutralButton(R.string.mobile_guide, null)
            .setPositiveButton(R.string.mobile_control, null)
            .create()
        val prompt = checkNotNull(dialog)
        prompt.show()
        fun grant(selection: Int) {
            if (result.isDone || pending !== result || !unlocked() || host !== MobileService.current ||
                !prompt.window!!.decorView.hasWindowFocus()) {
                close()
                return
            }
            mode = selection
            prompt.dismiss()
            expires = SystemClock.elapsedRealtime() + 120_000
            main.postDelayed({ close() }, 120_000)
            try {
                audio = voice.current?.takeIf { it.run == run }
                bar = MobileCapsule(activity, host, info.loadLabel(activity.packageManager), ::pause) {
                    audio?.stop()
                    close()
                }
                checkNotNull(bar).show(mode)
                activity.startActivity(launch)
                pending = null
                result.complete(JSONObject().put("accepted", true).put("mode",
                    if (mode == R.string.mobile_control) "control" else "guide"))
            } catch (_: ActivityNotFoundException) {
                close()
            } catch (_: SecurityException) {
                close()
            } catch (_: WindowManager.BadTokenException) {
                close()
            }
        }
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnClickListener { grant(R.string.mobile_control) }
        }
        prompt.getButton(AlertDialog.BUTTON_NEUTRAL).apply {
            filterTouchesWhenObscured = true
            setOnClickListener { grant(R.string.mobile_guide) }
        }
    }

    fun cancel(result: Reply) {
        if (pending === result) close()
    }

    fun close() {
        main.removeCallbacksAndMessages(null)
        dialog?.dismiss()
        dialog = null
        if (owner != null) activity.unregisterReceiver(screenOff)
        owner = null
        if (paused) audio?.endPauseMuted()
        audio = null
        paused = false
        waiting = null
        nodes.clear()
        bar?.dismiss()
        bar = null
        service?.session = null
        service = null
        pending?.fail("Sharing stopped or declined")
        pending = null
    }
}
