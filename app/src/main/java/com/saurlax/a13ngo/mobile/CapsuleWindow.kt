package com.saurlax.a13ngo.mobile

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt

/** Position is relative to the usable display, including after the capsule changes size. */
// Created only by the accessibility service. Dragging uses physical screen coordinates.
@SuppressLint("ViewConstructor", "RtlHardcoded")
internal class CapsuleWindow(
    context: Context,
    private val wm: WindowManager,
    private val panel: GlassPanel,
    private val pause: () -> Unit,
) : FrameLayout(context) {
    private val safeTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    private val params = WindowManager.LayoutParams(
        LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        setFitInsetsTypes(safeTypes)
        // The system move animation otherwise runs on top of our spring.
        if (android.os.Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
    }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var anchorX = .5f
    private var anchorY = 0f
    private var avoid: Rect? = null
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private var dragging = false
    private var interrupted = false
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()

    private fun safeArea(): Rect {
        val metrics = wm.currentWindowMetrics
        return Rect(metrics.bounds).apply {
            val bars = metrics.windowInsets.getInsetsIgnoringVisibility(safeTypes)
            left += bars.left
            top += bars.top
            right -= bars.right
            bottom -= bars.bottom
        }
    }

    fun show(target: Rect?, animate: Boolean = true) {
        avoid = target
        resize(animate = animate)
    }

    private var expanded = false
    private var resizeAnimator: ValueAnimator? = null
    private val frame = Rect()
    private val destination = Rect()

    fun resize(expand: Boolean = expanded, animate: Boolean = true) {
        val toggled = expanded != expand
        expanded = expand
        val area = safeArea()
        val start = Rect(params.x, params.y, params.x + params.width, params.y + params.height)
        if (resizeAnimator != null) {
            start.set(frame)
            resizeAnimator?.cancel()
            resizeAnimator = null
        }
        measure(MeasureSpec.makeMeasureSpec(minOf(area.width(), dp(if (expanded) 420 else 340)), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(area.height(), MeasureSpec.AT_MOST))
        val end = dockBounds(area, measuredWidth, measuredHeight)
        if (animate && parent != null && !dragging && !isInLayout && ValueAnimator.areAnimatorsEnabled() &&
            (start.width() != end.width() || start.height() != end.height()) && Rect.intersects(start, end)) {
            animateBounds(start, end, area, toggled)
            return
        }
        panel.reveal(1f)
        params.width = measuredWidth
        params.height = measuredHeight
        if (!dragging) dock(area, animate = animate && parent != null && !isInLayout)
        else move(params.x, params.y, area)
    }

    // Resize the Android surface only at the boundaries. Each frame moves the glass
    // within that surface, so the compositor never has to scale a stale buffer.
    private fun animateBounds(start: Rect, end: Rect, area: Rect, toggled: Boolean) {
        if (!toggled) panel.reveal(1f)
        val envelope = Rect(start).apply { union(end) }
        params.width = envelope.width()
        params.height = envelope.height()
        destination.set(end)
        frame.set(start)
        panel.reset()
        val animator = ValueAnimator.ofFloat(0f, 1f)
        resizeAnimator = animator
        move(envelope.left, envelope.top, area)
        val overshootLimit = dp(5).toFloat()
        animator.duration = 490
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener {
            val progress = it.animatedFraction
            val spring = if (progress == 1f) 1f else panel.response(progress * .49f, .39f, .385f)
            fun edge(a: Int, b: Int): Int {
                val delta = b - a
                val overshoot = (delta * (spring - 1f)).coerceIn(-overshootLimit, overshootLimit)
                return if (spring > 1f) b + overshoot.roundToInt() else a + (delta * spring).roundToInt()
            }
            frame.set(edge(start.left, end.left), edge(start.top, end.top),
                edge(start.right, end.right), edge(start.bottom, end.bottom))
            layoutFrame()
            if (toggled) panel.reveal(progress)
            if (progress == 1f) finishResize(area)
        }
        animator.start()
    }

    private fun finishResize(area: Rect) {
        val animator = resizeAnimator ?: return
        resizeAnimator = null
        if (animator.animatedFraction < 1f) animator.cancel()
        panel.reveal(1f)
        params.width = destination.width()
        params.height = destination.height()
        move(destination.left, destination.top, area)
        requestLayout()
    }

    private fun layoutFrame() {
        panel.layout(frame.left - params.x + paddingLeft, frame.top - params.y + paddingTop,
            frame.right - params.x - paddingRight, frame.bottom - params.y - paddingBottom)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (resizeAnimator == null) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        } else {
            setMeasuredDimension(params.width, params.height)
            // Wrap text once using the destination width, independent of spring motion.
            panel.measure(MeasureSpec.makeMeasureSpec(destination.width() - paddingLeft - paddingRight, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(destination.height() - paddingTop - paddingBottom, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        if (resizeAnimator == null) super.onLayout(changed, left, top, right, bottom)
        else layoutFrame()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        post { if (parent != null) resize() }
    }

    private fun move(x: Int, y: Int, area: Rect) {
        params.x = x.coerceIn(0, (area.width() - params.width).coerceAtLeast(0))
        params.y = y.coerceIn(0, (area.height() - params.height).coerceAtLeast(0))
        if (parent == null) wm.addView(this, params) else wm.updateViewLayout(this, params)
    }

    private fun dockBounds(area: Rect, w: Int, h: Int): Rect {
        val x = ((area.width() - w) * anchorX).roundToInt()
        val bottom = area.height() - h
        var y = (bottom * anchorY).roundToInt()
        avoid?.let { target ->
            val left = area.left + x
            val top = area.top + y
            if (target.intersects(left, top, left + w, top + h)) {
                y = if (target.centerY() < area.centerY()) bottom else 0
            }
        }
        return Rect(x, y, x + w, y + h)
    }

    private fun dock(area: Rect, animate: Boolean) {
        val end = dockBounds(area, params.width, params.height)
        val x = end.left
        val y = end.top
        val dx = x - params.x
        val dy = y - params.y
        if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
            panel.reset()
            return move(x, y, area)
        }
        if (dx == 0 && dy == 0) {
            panel.release()
            return move(x, y, area)
        }
        panel.release(dx, dy) { remaining ->
            move(x - (dx * remaining).roundToInt(), y - (dy * remaining).roundToInt(), area)
        }
    }

    fun swapEdges() {
        val area = safeArea()
        finishResize(area)
        avoid = null
        anchorY = if (params.y * 2 < area.height() - params.height) 1f else 0f
        dock(area, animate = true)
    }

    private fun release(area: Rect) {
        val dx = (area.width() - params.width).coerceAtLeast(1)
        val dy = (area.height() - params.height).coerceAtLeast(1)
        val x = params.x.toFloat() / dx
        val y = params.y.toFloat() / dy
        val edge = minOf(dp(24), dy / 4)
        anchorY = when {
            params.y <= edge -> 0f
            dy - params.y <= edge -> 1f
            else -> y
        }
        anchorX = when {
            (anchorY == 0f || anchorY == 1f) && x in 0.25f..0.75f -> .5f
            x < .5f -> 0f
            else -> 1f
        }
        avoid = null
        dock(area, animate = true)
    }

    var injectedTouches = 0

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            // Accessibility dispatch also produces outside touches. Physical devices keep takeover.
            if (injectedTouches > 0 && event.deviceId <= 0) injectedTouches-- else pause()
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            interrupted = panel.settling
            panel.press()
        }
        if (!dragging && (event.actionMasked == MotionEvent.ACTION_UP ||
                event.actionMasked == MotionEvent.ACTION_CANCEL)) {
            if (interrupted) dock(safeArea(), animate = true)
            else panel.release()
        }
        return super.dispatchTouchEvent(event)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.rawX
                downY = event.rawY
                startX = params.x
                startY = params.y
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.rawX - downX) > slop || abs(event.rawY - downY) > slop) {
                    if (resizeAnimator != null) {
                        finishResize(safeArea())
                        startX = params.x
                        startY = params.y
                    }
                    panel.beginDrag()
                    dragging = true
                    return true
                }
            }
        }
        return false
    }

    // Taps are handled by the logo, text and buttons. This view only handles dragging.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_MOVE && !dragging) onInterceptTouchEvent(event)
        if (!dragging) return true
        val area = safeArea()
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                val x = startX + (event.rawX - downX).roundToInt()
                val y = startY + (event.rawY - downY).roundToInt()
                move(x, y, area)
                panel.pull(params.x - startX, params.y - startY, x - params.x, y - params.y)
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    dragging = false
                    release(area)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                dock(area, animate = false)
            }
        }
        return true
    }

    fun dismiss() {
        resizeAnimator?.cancel()
        resizeAnimator = null
        panel.reset()
        if (parent != null) wm.removeView(this)
    }
}
