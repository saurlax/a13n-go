package com.saurlax.a13ngo

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.abs

internal class RefreshableWebView(
    context: Context,
    private val canRefresh: () -> Boolean,
    private val refresh: () -> Unit,
) : WebView(context) {
    private class Pull(val x: Float, val y: Float, val page: String?) {
        var checking = false
        var atTop = false
    }

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val refreshDistance = 80 * resources.displayMetrics.density
    private var pull: Pull? = null

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pull = if (canRefresh() && !canScrollVertically(-1)) Pull(event.x, event.y, url) else null
            }
            MotionEvent.ACTION_MOVE -> pull?.let { gesture ->
                val dx = abs(event.x - gesture.x)
                val dy = event.y - gesture.y
                when {
                    dy < -touchSlop || dx > maxOf(touchSlop.toFloat(), dy) -> pull = null
                    dy > touchSlop && !gesture.checking -> checkPageTop(gesture)
                }
            }
            MotionEvent.ACTION_UP -> {
                val gesture = pull
                pull = null
                if (gesture != null && gesture.atTop && gesture.page == url && canRefresh() &&
                    event.y - gesture.y >= refreshDistance
                ) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    try {
                        super.onTouchEvent(cancel)
                    } finally {
                        cancel.recycle()
                    }
                    refresh()
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> pull = null
        }
        return super.onTouchEvent(event)
    }

    private fun checkPageTop(gesture: Pull) {
        gesture.checking = true
        if (width == 0 || height == 0) return
        // The Harness shell can scroll an inner pane even when the WebView itself is at the top.
        val x = gesture.x / width
        val y = gesture.y / height
        evaluateJavascript(
            """
            (() => {
                const target = document.elementFromPoint($x * innerWidth, $y * innerHeight);
                if (!target || target.closest('input, textarea, iframe, [contenteditable]:not([contenteditable="false"])')) return false;
                for (let element = target; element; element = element.parentElement) {
                    if (element.scrollTop > 1) return false;
                }
                return scrollY <= 1;
            })()
            """.trimIndent(),
        ) { result ->
            if (pull === gesture) gesture.atTop = result == "true"
        }
    }
}
