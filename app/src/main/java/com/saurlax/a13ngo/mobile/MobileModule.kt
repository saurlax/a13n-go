package com.saurlax.a13ngo.mobile

import android.Manifest.permission.POST_NOTIFICATIONS
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.saurlax.a13ngo.MainActivity
import com.saurlax.a13ngo.R
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.CompletableFuture

private typealias Reply = CompletableFuture<JSONObject>
private fun Reply.fail(reason: String) = complete(JSONObject().put("error", reason))
private fun Reply.accept(accepted: Boolean) = complete(JSONObject().put("accepted", accepted))
private const val CHAT_PERMISSION = 20
private const val UI_OBSERVATION_DELAY_MS = 150L

internal fun openMobileAccessibilitySettings(context: Context, launch: (Intent) -> Unit = context::startActivity): Boolean {
    val service = ComponentName(context, MobileService::class.java).flattenToString()
    val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
        .putExtra(Intent.EXTRA_COMPONENT_NAME, service)
    for (intent in listOf(details, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
        try {
            launch(intent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Some builds expose only the general accessibility settings.
        } catch (_: SecurityException) {
            // Android can restrict the details activity to system apps and installers.
        }
    }
    return false
}

// All state transitions run on the main thread.
class MobileModule(private val activity: Activity) {
    internal val voice = VoiceController(activity, ::beginLive) { run ->
        if (audio?.run == run) close()
    }

    private val overlay = MobileOverlay(activity)

    private fun beginLive(session: VoiceSession) {
        val host = MobileService.current
        if (!unlocked() || host == null || owner != null || host.session != null || !activity.mobileControlsEnabled()) {
            session.stop()
            return
        }
        owner = session.run
        service = host
        host.session = this
        audio = session
        displays.registerDisplayListener(displayListener, main)
        host.liveEvents(true)
        session.canShowReply = ::active
        session.setPaused = { if (it) pause() else resume() }
        session.onOverlayUpdate = { main.post { overlay.updateState(paused) } }
        overlay.attach(
            host = host,
            session = session,
            onPause = { if (paused) resume() else pause() },
            onEnd = { session.stop() },
        )
        session.update?.invoke()
        try {
            if (!host.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) session.stop()
        } catch (_: SecurityException) {
            session.stop()
        }
    }

    fun shutdown() {
        voice.stop()
        close()
    }

    private val nodes = MobileNodes()
    private var frame: GestureFrame? = null
    private var takeover = 0L
    private var revision = 0L
    private var completedTaps = 0
    private var observedFrame: GestureFrame? = null
    private var batchScreen = 0L
    private var screenRevision = 0L
    private var screenSize = Point()
    private var rotation = -1
    // The background Go activity can retain stale window bounds during rotation.
    private val displays get() = checkNotNull(service).getSystemService(DisplayManager::class.java)
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
        override fun onDisplayChanged(id: Int) {
            if (id == Display.DEFAULT_DISPLAY) updateDisplay()
        }
    }
    private var owner: String? = null
    private var pkg = ""
    private var chatId: String? = null
    private var paused = false
    private var audio: VoiceSession? = null
    private var waiting: (() -> Unit)? = null
    private val main = Handler(Looper.getMainLooper())
    private var service: MobileService? = null
    private var dialog: AlertDialog? = null
    private var pending: Reply? = null
    private var afterPermission: (() -> Unit)? = null
    private var chatRevocation: BroadcastReceiver? = null
    private var wake: ((AccessibilityEvent) -> Unit)? = null

    internal fun onUiEvent(event: AccessibilityEvent) {
        if (!paused && pending?.isDone == false) wake?.invoke(event)
    }

    private fun unlocked() = activity.getSystemService(PowerManager::class.java).isInteractive &&
        !activity.getSystemService(KeyguardManager::class.java).isDeviceLocked

    private fun active() = unlocked() && (audio != null || chatId != null) &&
        service != null && service === MobileService.current

    // A request or delayed input can reach the main thread before the block broadcast.
    private fun checkGrant(): Boolean {
        if (active() && activity.mobileControlsEnabled()) return true
        close()
        return false
    }

    fun handle(request: JSONObject, result: Reply) {
        val run = request.optString("run")
        val method = request.optString("method")
        val args = request.optJSONObject("args") ?: JSONObject()
        if (method == "accessibility") {
            result.complete(JSONObject().put("enabled", MobileService.current != null))
            return
        }
        if (method == "accessibility_settings") {
            if (!unlocked() || !activity.hasWindowFocus() || activity.isFinishing || activity.isDestroyed) {
                result.fail("Bring a13n Go to the foreground")
                return
            }
            if (openMobileAccessibilitySettings(activity)) result.accept(true)
            else result.fail("Accessibility settings unavailable")
            return
        }
        if (run.isBlank()) {
            result.fail("Missing run")
            return
        }
        if (method == "stop") {
            if (run == owner) close()
            result.accept(true)
            return
        }
        if (owner == null && voice.current != null) {
            result.fail("Live Mobile is starting. Wait for permission.")
            return
        }
        if ((args.optBoolean("batch") || method == "list_apps" || args.has("app")) && audio == null) {
            result.fail("Live session ended")
            return
        }
        if (method == "open" && owner == null) {
            open(run, args.optString("package"), result)
            return
        }
        if (owner != run || pending != null || !checkGrant()) {
            result.fail("No available Live Mobile grant for this run")
            return
        }
        // A program spans multiple independent batches, each with its own revision.
        if (method == "begin_code") {
            if (audio == null || paused) result.fail("Live control unavailable. Discard this program.")
            else {
                updateDisplay()
                result.complete(JSONObject().put("takeover", takeover).put("screen_revision", screenRevision))
            }
            return
        }
        if (args.has("takeover") && (paused || audio == null || args.optLong("takeover", -1) != takeover)) {
            result.complete(takeoverError())
            return
        }
        if (paused) {
            pending = result
            waiting = {
                if (method == "snapshot" || method == "screenshot" || method == "list_apps") handle(request, result)
                else result.fail("User took over. Discard the old action and inspect the screen again.")
            }
            return
        }
        val host = checkNotNull(service)
        if (audio != null && args.optBoolean("batch")) {
            updateDisplay()
            if (!args.has("continuation")) batchScreen = screenRevision
            if (batchScreen != screenRevision || args.optLong("program_screen", screenRevision) != screenRevision) {
                result.complete(screenChanged())
                return
            }
        }
        // A batch continuation belongs to exactly one observation, before any takeover or intervening call.
        if (args.has("continuation") && (audio == null || args.optLong("continuation") != revision ||
                observedFrame != gestureFrame(host))) {
            result.fail("Batch interrupted. Inspect the current screen.")
            return
        }
        if (!args.has("continuation") && args.optBoolean("batch")) nodes.beginBatch()
        revision++
        val previous = if (args.has("continuation")) observedFrame else frame
        completedTaps = 0
        if (method == "list_apps") {
            val query = args.optString("query").trim()
            val offset = args.optInt("offset", 0)
            if (offset < 0) result.fail("Invalid list offset")
            else withApps(result) { apps -> result.complete(apps.appPage(query, offset)) }
            return
        }
        if (method != "snapshot") frame = null
        if (audio != null) {
            val action = systemAction(method)
            if (action != null) {
                nodes.clear()
                overlay.recordAction("⚙️ ${method.replace('_', ' ')}")
                overlay.haptic()
                if (host.performGlobalAction(action)) {
                    pending = result
                    observeAfterInput(host, result)
                } else completeObserved(host, result, JSONObject().put("error", "Android rejected the system action"))
                return
            }
        }
        if (method == "open") {
            if (args.has("app")) {
                val name = args.optString("app").trim()
                if (name.isEmpty() || args.has("package")) {
                    result.fail("Specify one app name or exact package")
                    return
                }
                withApps(result) { apps ->
                    val matches = apps.matchName(name)
                    val match = matches.singleOrNull()
                    if (match == null) result.complete(apps.lookupError(name, matches))
                    else launch(host, match.info, result)
                }
                return
            }
            val target = args.optString("package")
            val info = launcher(target)
            if (info != null) {
                launch(host, info, result)
            } else if (audio != null) {
                completeObserved(host, result, JSONObject().put("error", "No external launcher for that package"))
            } else {
                result.fail("No external launcher for that package")
            }
            return
        }
        if (method == "home" && audio != null) {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val target = activity.packageManager.resolveActivity(home, 0)?.activityInfo?.packageName
            overlay.recordAction("🏠 Home")
            overlay.haptic()
            navigate(host, target, result) {
                host.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            }
            return
        }
        if (method == "return_to_go") {
            nodes.clear()
            overlay.recordAction("🔙 Return to Go")
            overlay.haptic()
            host.startActivity(Intent(host, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            pkg = activity.packageName
            if (audio != null) {
                pending = result
                observeAfterInput(host, result)
            } else result.accept(true)
            return
        }
        val live = audio
        if (live != null && method == "snapshot") {
            val response = JSONObject()
            val current = observeScreen(host, true, response)
            val observation = response.optJSONObject("observation")
            if (observation == null) result.fail("No accessibility tree. Use mobile_screenshot to inspect the screen.")
            else result.complete(current.describe(observation))
            return
        }
        val root = host.rootInActiveWindow
        val foreground = root?.packageName?.toString()
        if ((method == "gesture" || method == "taps") && live != null) {
            if (previous == null || previous != gestureFrame(host)) {
                if (previous != null && previous.screenRevision != screenRevision) result.complete(screenChanged())
                else result.fail("Take a fresh mobile_screenshot before a gesture.")
                return
            }
            if (method == "taps" || args.optString("kind") in setOf("tap", "double_tap")) nodes.clearObservation()
            else nodes.clear()
            pending = result
            if (method == "taps") {
                dispatchTaps(host, previous, args, result)
                return
            }
            MobileGesture(host, previous, {
                pending === result && !paused && !result.isDone && checkGrant() && previous == gestureFrame(host)
            }, overlay) { error ->
                if (pending === result && !paused) {
                    if (error != null) {
                        completeObserved(host, result, JSONObject().put("error", error))
                    } else observeAfterInput(host, result)
                }
            }.start(args)
            return
        }
        if (method == "screenshot") {
            val screen = live?.screen
            if (screen == null) {
                result.fail("Screen sharing unavailable")
                return
            }
            // MediaProjection can see a frame even when accessibility has no active root.
            if (foreground != pkg) followLiveWindow(foreground)
            pending = result
            val before = gestureFrame(host)
            val size = before.imageSize
            overlay.hideIndicatorsForCapture()
            screen.capture(size, activity.resources.displayMetrics.densityDpi) { jpeg ->
                overlay.restoreAfterCapture()
                if (pending !== result || paused) return@capture
                pending = null
                if (!checkGrant() || audio !== live) {
                    result.fail("Screen unavailable")
                    return@capture
                }
                val controls = args.optBoolean("controls", true)
                val response = JSONObject()
                val current = observeScreen(host, controls, response)
                when {
                    jpeg == null -> response.put("error", "No screenshot. Use controls or restart Live Mobile if capture keeps failing.")
                    before != current -> response.put("error", "Screen changed during capture. Use current controls or refresh.")
                    else -> {
                        frame = current
                        current.describe(response).put("package", current.pkg ?: "unknown").put("jpeg", jpeg)
                    }
                }
                result.complete(response)
            }
            return
        }
        if (root == null || foreground == null || (live == null && foreground == activity.packageName)) {
            nodes.clear()
            result.fail(if (live != null) "No accessibility tree. Use mobile_screenshot to inspect the screen."
                else "No external app in the foreground. Use mobile_open_app.")
            return
        }
        if (foreground != pkg) {
            nodes.clear()
            if (method != "snapshot") {
                val response = JSONObject().put("error", "Foreground changed before input")
                if (live != null) completeObserved(host, result, response)
                else result.fail("Foreground changed. Take a fresh snapshot before acting.")
                return
            }
            if (launcher(foreground) == null) {
                result.fail("No external launcher for the foreground app")
                return
            }
            pkg = foreground
        }
        if (method == "snapshot") {
            result.complete(nodes.snapshot(root, pkg))
            return
        }
        if (args.has("continuation") && nodes.label(args) != null) nodes.snapshot(root, pkg)
        // A newly opened screen can publish its controls after the first observation.
        // Refresh once before preparing the input. Never retry a dispatched action.
        if (args.has("continuation") && (method == "tap" || method == "type" || method == "swipe") &&
            nodes.missingLabel(args)) {
            pending = result
            main.postDelayed({
                if (pending !== result || paused || result.isDone) return@postDelayed
                val current = if (checkGrant()) host.rootInActiveWindow else null
                if (current == null || observedFrame != gestureFrame(host, current)) {
                    pending = null
                    nodes.clear()
                    if (batchScreen != screenRevision) result.complete(screenChanged())
                    else result.fail("Batch interrupted. Inspect the current screen.")
                    return@postDelayed
                }
                nodes.snapshot(current, pkg)
                dispatchNode(host, current, method, args, result)
            }, UI_OBSERVATION_DELAY_MS)
            return
        }
        dispatchNode(host, root, method, args, result)
    }

    private fun observeScreen(host: MobileService, controls: Boolean, response: JSONObject): GestureFrame =
        host.observeRoot(controls) { root ->
            val current = gestureFrame(host, root)
            if (current.pkg != pkg) followLiveWindow(current.pkg)
            observedFrame = current
            nodes.clear()
            if (controls && root != null && current.pkg != null) {
                response.put("observation", nodes.snapshot(root, current.pkg, current))
            }
            current
        }

    private fun dispatchNode(
        host: MobileService, root: AccessibilityNodeInfo, method: String, args: JSONObject, result: Reply,
    ) {
        val current = if (active() && !paused && !result.isDone) host.rootInActiveWindow else null
        if (current == null || current.packageName != pkg || current.windowId != root.windowId) {
            pending = null
            nodes.clear()
            result.fail("Window changed before input. Inspect the screen again.")
            return
        }
        val started = SystemClock.uptimeMillis()
        val outcome = if (method == "back") {
            nodes.clear()
            overlay.recordAction("🔙 Back")
            overlay.haptic()
            if (host.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) NodeOutcome.ACCEPTED
            else NodeOutcome.REJECTED
        } else nodes.perform(current, method, args) { bounds, label ->
            val targetLabel = label?.take(28)?.let { " \"$it\"" }.orEmpty()
            val symbol = when (method) {
                "type" -> "✍️"
                "swipe" -> "📜"
                else -> "👆"
            }
            overlay.showBoundsIndicator(bounds, symbol)
            overlay.recordAction("$symbol ${method.replaceFirstChar { it.uppercase() }}$targetLabel")
        }
        if (audio == null) {
            if (outcome == null) result.fail("Stale node or unsupported action")
            else result.accept(outcome != NodeOutcome.REJECTED)
            return
        }
        // A scroll can recycle an item view for another row with identical controls.
        if (method == "swipe") nodes.clear()
        pending = result
        when (outcome) {
            NodeOutcome.ACCEPTED -> observeAfterInput(host, result, method = method, started = started)
            NodeOutcome.TEXT_APPLIED -> completeObserved(host, result, JSONObject().put("accepted", true))
            NodeOutcome.REJECTED -> completeObserved(host, result, JSONObject().put("accepted", false))
            null -> {
                val reason = when {
                    args.has("continuation") && args.has("node") && nodes.label(args) == null ->
                        "Original control changed or unavailable. Verify the current page before continuing."
                    method == "swipe" -> "No valid scroll target. Use a coordinate swipe from a fresh screenshot."
                    method == "type" -> "No valid editable target. Check focus. For the focused field, omit node."
                    else -> "No unique actionable target. Check the latest controls or use x,y from a fresh screenshot."
                }
                completeObserved(host, result, JSONObject().put("error", reason))
            }
        }
    }

    private fun dispatchTaps(host: MobileService, initial: GestureFrame, args: JSONObject, result: Reply) {
        val points = args.optJSONArray("points")
        val interval = args.optLong("interval_ms")
        if (points == null || points.length() !in 2..32 || interval !in 1L..1000L || initial.window == null) {
            pending = null
            result.fail("Invalid tap sequence or missing window")
            return
        }
        var firstStart = 0L
        fun current() = pending === result && !paused && !result.isDone && active() && initial == gestureFrame(host)
        fun stopTaps(error: String = "Tap sequence interrupted. Inspect the screen before continuing.") {
            completeObserved(host, result, JSONObject().put("accepted_count", completedTaps)
                .put("error", error))
        }
        fun next() {
            if (pending !== result || paused || result.isDone) return
            if (!checkGrant()) return
            if (initial != gestureFrame(host)) return stopTaps()
            val point = points.optJSONObject(completedTaps) ?: return stopTaps()
            val start = SystemClock.uptimeMillis()
            if (completedTaps == 0) firstStart = start
            MobileGesture(host, initial, ::current, overlay) { error ->
                if (pending !== result || paused || result.isDone) return@MobileGesture
                if (!active()) return@MobileGesture close()
                if (error != null) return@MobileGesture stopTaps(error)
                completedTaps++
                if (completedTaps == points.length()) {
                    observeAfterInput(host, result, JSONObject().put("accepted", true).put("tap_span_ms", start - firstStart))
                } else {
                    main.postAtTime(::next, start + interval)
                }
            }.start(point.put("kind", "tap"), tapDuration = minOf(5L, interval))
        }
        next()
    }

    private fun observeAfterInput(
        host: MobileService, result: Reply, response: JSONObject = JSONObject().put("accepted", true),
        method: String = "", started: Long = SystemClock.uptimeMillis(),
    ) {
        val finish = Runnable {
            if (pending !== result || paused || result.isDone) return@Runnable
            if (active()) completeObserved(host, result, response)
            else close()
        }
        // A click notification alone does not mean a new control is ready.
        wake = { event ->
            val relevant = when (event.eventType) {
                AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> true
                AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> method == "type"
                AccessibilityEvent.TYPE_VIEW_FOCUSED, AccessibilityEvent.TYPE_VIEW_SELECTED -> method == "tap"
                else -> false
            }
            if (relevant && event.eventTime >= started && event.packageName == pkg &&
                host.rootInActiveWindow?.windowId == event.windowId) {
                main.removeCallbacks(finish)
                finish.run()
            }
        }
        main.postDelayed(finish, UI_OBSERVATION_DELAY_MS)
    }

    private fun completeObserved(host: MobileService, result: Reply, response: JSONObject) {
        wake = null
        val current = gestureFrame(host)
        if (audio != null && batchScreen != current.screenRevision) screenChanged(response)
        if (current.pkg != pkg) followLiveWindow(current.pkg)
        else if (response.optBoolean("accepted") && !response.has("screen_changed")) {
            if (current != observedFrame) nodes.clear()
            observedFrame = current
            response.put("continuation", revision)
        }
        pending = null
        result.complete(response)
    }

    private fun screenChanged(response: JSONObject = JSONObject()) = response
        .put("screen_changed", true).put("error", "Display changed. Replan using the new screenshot.")

    @Suppress("DEPRECATION") // Sample at dispatch too, in case the listener has not run yet.
    private fun updateDisplay() {
        val display = checkNotNull(displays.getDisplay(Display.DEFAULT_DISPLAY))
        val size = Point().also(display::getRealSize)
        val angle = display.rotation
        if (size != screenSize || angle != rotation) {
            screenSize = size
            rotation = angle
            screenRevision++
            nodes.clear()
        }
    }

    private fun gestureFrame(host: MobileService, root: AccessibilityNodeInfo? = host.rootInActiveWindow): GestureFrame {
        updateDisplay()
        return GestureFrame(root?.packageName?.toString(), root?.windowId,
            Rect(0, 0, screenSize.x, screenSize.y), rotation, screenRevision)
    }

    private fun followLiveWindow(foreground: String?) {
        nodes.clear()
        pkg = foreground.orEmpty()
    }

    internal fun controlChat(command: String?) {
        val id = chatId ?: return
        when (command) {
            "pause-$id" -> pause()
            "resume-$id" -> resume()
            "end-$id" -> close()
        }
    }

    private fun takeoverError() = JSONObject().put("interrupted", true)
        .put("error", "User took over. Discard the old plan and inspect before continuing.")

    private fun pause() {
        if (paused || !active()) return
        paused = true
        takeover++
        wake = null
        revision++
        frame = null
        audio?.pauseInput()
        audio?.screen?.cancel()
        nodes.clear()
        // Never replay an input that was pending when the user took over.
        pending?.let { reply ->
            val interrupted = takeoverError()
                .put("accepted_count", completedTaps)
            waiting = { reply.complete(interrupted) }
        }
        overlay.updateState(paused = true)
        overlay.haptic()
        chatId?.let { activity.showChatControls(it, paused) }
    }

    private fun resume() {
        if (!paused || !checkGrant() || pending?.isDone == true) return
        paused = false
        audio?.resumeInput()
        overlay.updateState(paused = false)
        overlay.haptic()
        chatId?.let { activity.showChatControls(it, paused) }
        val next = waiting
        waiting = null
        pending = null
        next?.invoke()
    }

    private fun withApps(result: Reply, use: (List<MobileApp>) -> Unit) {
        pending = result
        // Resolving localized labels may load resources from every launcher package.
        CompletableFuture.supplyAsync { activity.launchableApps() }.whenComplete { apps, error ->
            main.post {
                if (pending !== result || paused || result.isDone) return@post
                pending = null
                when {
                    !checkGrant() || audio == null -> result.fail("Live session ended")
                    error != null -> result.fail("Could not read launchable apps")
                    else -> use(apps)
                }
            }
        }
    }

    private fun launcher(target: String): ActivityInfo? {
        if (target.isBlank() || target == activity.packageName) return null
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(target)
        return activity.packageManager.resolveActivity(intent, 0)?.activityInfo
            ?.takeIf { it.exported && it.packageName == target }
    }

    private fun launch(host: MobileService, info: ActivityInfo, result: Reply) {
        val target = info.packageName
        val label = runCatching { info.loadLabel(activity.packageManager).toString().trim() }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: target
        overlay.recordAction("📱 Open $label")
        overlay.haptic()
        val intent = Intent.makeMainActivity(ComponentName(target, info.name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        navigate(host, target, result) {
            host.startActivity(intent)
            true
        }
    }

    private fun navigate(
        host: MobileService, target: String?, result: Reply, start: () -> Boolean,
    ) {
        val firstLaunch = pending === result
        nodes.clear()
        pending = result
        fun failed(reason: String) {
            pending = null
            if (audio == null) pkg = ""
            if (audio != null) completeObserved(host, result, JSONObject().put("error", reason))
            else result.fail(reason)
            if (audio == null && firstLaunch) close()
        }
        try {
            if (!start()) {
                failed("Android rejected the navigation request")
                return
            }
        } catch (_: ActivityNotFoundException) {
            failed("App unavailable")
            return
        } catch (_: SecurityException) {
            failed("Android denied the app launch")
            return
        }

        // Android may silently ignore a background launch. Never resend the intent.
        val deadline = SystemClock.uptimeMillis() + 4000
        // Some system dialogs expose neither an accessibility root nor a window event.
        // Allow transient gaps during launch, then return control for visual inspection.
        var missingSince: Long? = null
        fun verify(poll: Boolean = true) {
            if (pending !== result || paused || result.isDone) return
            if (!active()) {
                close()
                return
            }
            val foreground = host.rootInActiveWindow?.packageName?.toString()
            val now = SystemClock.uptimeMillis()
            missingSince = if (foreground == null) missingSince ?: now else null
            when {
                target != null && foreground == target -> {
                    pending = null
                    pkg = target
                    val response = JSONObject().put("accepted", true).put("package", target).put("mode", "control")
                    if (audio != null) completeObserved(host, result, response)
                    else result.complete(response)
                }
                audio != null && missingSince?.let { now - it >= 600 } == true -> failed(
                    "No accessible foreground. Launch unverified. Inspect the screenshot before continuing. " +
                    "Do not repeat the launch or grant permissions without confirmation."
                )
                now >= deadline -> failed(
                    "Could not verify ${target ?: "Home"} in the foreground. Do not assume it is loading. " +
                    "Inspect the actual foreground before deciding how to continue."
                )
                poll -> main.postDelayed({ verify() }, UI_OBSERVATION_DELAY_MS)
            }
        }
        if (audio != null) {
            wake = { event ->
                if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                    event.packageName == target) verify(poll = false)
            }
        }
        verify()
    }

    private fun open(run: String, target: String, result: Reply) {
        if (!unlocked() || !activity.hasWindowFocus() || activity.isFinishing || activity.isDestroyed) {
            result.fail("Bring a13n Go to the foreground")
            return
        }
        dialog?.dismiss()
        val host = MobileService.current
        if (host == null) {
            dialog = AlertDialog.Builder(activity).setTitle(R.string.mobile_chat)
                .setMessage(R.string.mobile_access)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.live_open_accessibility) { _, _ ->
                    if (!openMobileAccessibilitySettings(activity)) {
                        Toast.makeText(activity, R.string.mobile_access, Toast.LENGTH_LONG).show()
                    }
                }
                .show()
            result.fail(activity.getString(R.string.mobile_access))
            return
        }
        if (host.session != null) {
            result.fail("Another mobile session is active")
            return
        }
        val info = launcher(target)
        if (info == null) {
            result.fail("No external launcher for that package")
            return
        }
        owner = run
        pending = result
        service = host
        host.session = this
        chatRevocation = activity.watchMobileGrant(::close)
        dialog = AlertDialog.Builder(activity).setTitle(R.string.mobile_chat)
            .setMessage(activity.getString(R.string.mobile_share, info.loadLabel(activity.packageManager), target))
            .setNegativeButton(android.R.string.cancel) { _, _ -> close() }
            .setOnCancelListener { close() }
            .setPositiveButton(R.string.mobile_allow, null)
            .create()
        val prompt = checkNotNull(dialog)
        prompt.show()
        fun grant() {
            if (result.isDone || pending !== result || !unlocked() || host !== MobileService.current ||
                activity.isFinishing || activity.isDestroyed) {
                close()
                return
            }
            if (!activity.ensureMobileChannel()) {
                result.fail(activity.getString(R.string.mobile_need_notifications))
                close()
                return
            }
            val id = UUID.randomUUID().toString()
            chatId = id
            activity.showChatControls(id, paused)
            overlay.attach(
                host = host,
                session = null,
                onPause = { if (paused) resume() else pause() },
                onEnd = { close() },
            )
            launch(host, info, result)
        }
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            filterTouchesWhenObscured = true
            setOnClickListener {
                if (!prompt.window!!.decorView.hasWindowFocus()) return@setOnClickListener close()
                prompt.dismiss()
                if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(POST_NOTIFICATIONS) != PERMISSION_GRANTED) {
                    afterPermission = ::grant
                    activity.requestPermissions(arrayOf(POST_NOTIFICATIONS), CHAT_PERMISSION)
                } else grant()
            }
        }
    }

    internal fun onPermission(code: Int) {
        if (code == CHAT_PERMISSION) {
            val grant = afterPermission
            afterPermission = null
            grant?.invoke()
        } else voice.onPermission(code)
    }

    fun cancel(result: Reply) {
        if (pending === result) close()
    }

    fun close() {
        main.removeCallbacksAndMessages(null)
        overlay.detach()
        dialog?.dismiss()
        dialog = null
        chatRevocation?.let { activity.unregisterReceiver(it) }
        chatRevocation = null
        owner = null
        frame = null
        pkg = ""
        val session = audio
        if (session != null) {
            displays.unregisterDisplayListener(displayListener)
            service?.liveEvents(false)
        }
        wake = null
        audio?.canShowReply = null
        audio?.setPaused = null
        audio?.onOverlayUpdate = null
        audio = null
        paused = false
        waiting = null
        nodes.clear()
        afterPermission = null
        if (chatId != null) activity.cancelChatControls()
        chatId = null
        service?.session = null
        service = null
        session?.stop()
        pending?.complete(JSONObject().put("error", "Sharing stopped or declined").put("accepted_count", completedTaps))
        completedTaps = 0
        pending = null
    }
}
