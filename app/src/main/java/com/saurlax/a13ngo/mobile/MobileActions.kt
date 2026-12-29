package com.saurlax.a13ngo.mobile

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.*
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Rect
import android.os.Build
import android.util.Size
import android.view.ViewConfiguration
import kotlin.math.roundToInt
import org.json.JSONObject

// Keep system actions separate from launch intents and accessibility node IDs.
@Suppress("DEPRECATION")
internal fun systemAction(key: String): Int? = when (key) {
    "back" -> GLOBAL_ACTION_BACK
    "recents" -> GLOBAL_ACTION_RECENTS
    "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
    "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
    "split_screen" -> GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
    "all_apps" -> if (Build.VERSION.SDK_INT >= 31) GLOBAL_ACTION_ACCESSIBILITY_ALL_APPS else null
    "dismiss_shade" -> if (Build.VERSION.SDK_INT >= 31) GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE else null
    "up" -> if (Build.VERSION.SDK_INT >= 33) GLOBAL_ACTION_DPAD_UP else null
    "down" -> if (Build.VERSION.SDK_INT >= 33) GLOBAL_ACTION_DPAD_DOWN else null
    "left" -> if (Build.VERSION.SDK_INT >= 33) GLOBAL_ACTION_DPAD_LEFT else null
    "right" -> if (Build.VERSION.SDK_INT >= 33) GLOBAL_ACTION_DPAD_RIGHT else null
    "select" -> if (Build.VERSION.SDK_INT >= 33) GLOBAL_ACTION_DPAD_CENTER else null
    "menu" -> if (Build.VERSION.SDK_INT >= 36) GLOBAL_ACTION_MENU else null
    "media_play_pause" -> if (Build.VERSION.SDK_INT >= 36) GLOBAL_ACTION_MEDIA_PLAY_PAUSE else null
    else -> null
}

internal data class GestureFrame(val pkg: String?, val window: Int?, val bounds: Rect, val rotation: Int, val screenRevision: Long) {
    val imageSize: Size = run {
        val scale = minOf(1f, 1280f / maxOf(bounds.width(), bounds.height()))
        Size((bounds.width() * scale).roundToInt(), (bounds.height() * scale).roundToInt())
    }

    fun describe(result: JSONObject): JSONObject = result
        .put("width", imageSize.width).put("height", imageSize.height)
        .put("orientation", if (bounds.width() > bounds.height()) "landscape" else "portrait")
        .put("rotation", rotation * 90).put("screen_revision", screenRevision)

    fun pixelX(x: Int) = (x * (imageSize.width - 1f) / (bounds.width() - 1)).roundToInt()
    fun pixelY(y: Int) = (y * (imageSize.height - 1f) / (bounds.height() - 1)).roundToInt()

    fun displayPoint(x: Float, y: Float): PointF? {
        if (x !in 0f..(imageSize.width - 1f) || y !in 0f..(imageSize.height - 1f)) return null
        return PointF(x * (bounds.width() - 1) / (imageSize.width - 1),
            y * (bounds.height() - 1) / (imageSize.height - 1))
    }
}

internal class MobileGesture(
    private val host: MobileService,
    private val frame: GestureFrame,
    private val current: () -> Boolean,
    private val overlay: MobileOverlay? = null,
    private val finish: (error: String?) -> Unit,
) {
    private fun rejected() = finish("Gesture rejected or interrupted")

    private fun point(args: JSONObject, x: String, y: String): PointF? {
        val u = args.optInt(x, -1)
        val v = args.optInt(y, -1)
        return frame.displayPoint(u.toFloat(), v.toFloat())
    }

    private fun path(from: PointF, to: PointF? = null) = Path().apply {
        moveTo(from.x, from.y)
        if (to != null) lineTo(to.x, to.y)
    }

    fun start(args: JSONObject, tapDuration: Long = 60) {
        val kind = args.optString("kind")
        if (kind == "path") {
            val path = frame.drawingPath(args.getString("d"))
                ?: return finish("Use one nonzero M/L/Q/C/Z path with all points inside the screenshot")
            overlay?.showPathIndicator(path, "🎨")
            overlay?.recordAction("🎨 Draw path")
            val stroke = StrokeDescription(path, 0, args.getLong("duration_ms"))
            return dispatch(GestureDescription.Builder().addStroke(stroke).build())
        }
        val first = point(args, "x", "y") ?: return finish("Point outside screenshot bounds")
        val hold = ViewConfiguration.getLongPressTimeout() + 150L
        val builder = GestureDescription.Builder()
        fun stroke(from: PointF, to: PointF? = null, duration: Long = 60, delay: Long = 0) {
            builder.addStroke(StrokeDescription(path(from, to), delay, duration))
        }
        when (kind) {
            "tap" -> {
                overlay?.showTapIndicator(first.x, first.y, "👆")
                overlay?.recordAction("👆 Tap (${args.optInt("x")}, ${args.optInt("y")})")
                stroke(first, duration = tapDuration)
            }
            "double_tap" -> {
                overlay?.showTapIndicator(first.x, first.y, "👆👆")
                overlay?.recordAction("👆👆 Double tap")
                stroke(first)
                stroke(first, delay = 150)
            }
            "long_press" -> {
                overlay?.showTapIndicator(first.x, first.y, "✊")
                overlay?.recordAction("✊ Long press")
                stroke(first, duration = hold)
            }
            else -> {
                val last = point(args, "end_x", "end_y") ?: return finish("Missing or out-of-bounds endpoint")
                if (first == last) return rejected()
                when (kind) {
                    "swipe" -> {
                        overlay?.showSwipeIndicator(first.x, first.y, last.x, last.y, "➡️")
                        overlay?.recordAction("➡️ Swipe")
                        stroke(first, last, 320)
                    }
                    "drag" -> {
                        overlay?.showSwipeIndicator(first.x, first.y, last.x, last.y, "🤏")
                        overlay?.recordAction("🤏 Drag")
                        val press = StrokeDescription(path(first), 0, hold, true)
                        builder.addStroke(press)
                        val move = press.continueStroke(path(first, last), 0, 550, false)
                        return dispatch(builder.build(), GestureDescription.Builder().addStroke(move).build())
                    }
                    "zoom_in", "zoom_out" -> {
                        overlay?.showSwipeIndicator(first.x, first.y, last.x, last.y, "🔍")
                        overlay?.recordAction(if (kind == "zoom_in") "🔍 Zoom in" else "🔍 Zoom out")
                        val a = PointF(first.x * .6f + last.x * .4f, first.y * .6f + last.y * .4f)
                        val b = PointF(first.x * .4f + last.x * .6f, first.y * .4f + last.y * .6f)
                        if (kind == "zoom_in") {
                            stroke(a, first, 400)
                            stroke(b, last, 400)
                        } else {
                            stroke(first, a, 400)
                            stroke(last, b, 400)
                        }
                    }
                    else -> return rejected()
                }
            }
        }
        dispatch(builder.build())
    }

    private fun dispatch(gesture: GestureDescription, continuation: GestureDescription? = null) {
        val callback = object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(description: GestureDescription) {
                if (continuation == null) finish(null)
                else if (current()) dispatch(continuation)
                else rejected()
            }

            override fun onCancelled(description: GestureDescription) = rejected()
        }
        if (!host.dispatchGesture(gesture, callback, null)) rejected()
    }
}
