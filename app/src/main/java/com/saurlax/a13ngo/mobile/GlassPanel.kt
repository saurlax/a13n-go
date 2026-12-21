package com.saurlax.a13ngo.mobile

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

// Response and bounce match COUI's FloatingNavigationSelectionLens. Use local
// highlights because the accessibility overlay has no shared backdrop texture.
internal class GlassPanel(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(0f, 0f, 90f * density, 0x88D3F4FF.toInt(), 0x00B2CAFF, Shader.TileMode.CLAMP)
    }
    private val face = GradientDrawable(GradientDrawable.Orientation.TL_BR,
        intArrayOf(0xF333354A.toInt(), 0xED141422.toInt(), 0xEE242030.toInt())).apply {
        cornerRadius = 32f * density
    }
    private var lift = 0f
    private var shineX = 0f
    private var animator: ValueAnimator? = null

    init {
        background = face
        setWillNotDraw(false)
        rim.alpha = 130
        elevation = 6f * density
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        rim.shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xE0DEFAFF.toInt(), 0x558990D8, 0x277579AD, 0xB5FFE0C1.toInt()),
            floatArrayOf(0f, .3f, .64f, 1f), Shader.TileMode.CLAMP)
    }

    private val textClip = Rect()
    private val outgoing = Paint(Paint.ANTI_ALIAS_FLAG)
    private var previousContent: Bitmap? = null
    private lateinit var text: ScrollView
    private lateinit var stop: ImageButton

    // Retain just the outgoing capsule labels and stop icon during reflow. They
    // are drawn into the panel, so an outgoing stop icon has no touch target.
    fun beginReflow(labels: ScrollView, stopButton: ImageButton) {
        text = labels
        stop = stopButton
        if (!ValueAnimator.areAnimatorsEnabled() || width == 0 || height == 0) return
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawChild(canvas, labels, drawingTime)
        if (stop.visibility == View.VISIBLE) drawChild(canvas, stop, drawingTime)
        previousContent = bitmap
    }

    // LinearLayout measures the final text block once. Keep trailing controls pinned
    // to the moving edge and clip the label instead of reflowing it on each frame.
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        val delta = width - measuredWidth
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            when (child) {
                is ImageButton -> child.offsetLeftAndRight(delta)
                is ScrollView -> {
                    textClip.set(0, maxOf(0, -child.top), (child.width + delta).coerceAtLeast(0), height - child.top)
                    child.clipBounds = if (delta >= 0 && child.top >= 0) null else textClip
                }
            }
        }
    }

    fun reveal(fraction: Float) {
        if (!::text.isInitialized) return
        // Stagger the two text layouts so wrapped lines never fully overlap a marquee.
        val fade = (fraction / .19f).coerceIn(0f, 1f)
        val appear = ((fraction - .105f) / .235f).coerceIn(0f, 1f)
        outgoing.alpha = (255 * (1f - fade)).toInt()
        if (fade == 1f) previousContent = null
        text.alpha = appear
        stop.alpha = appear
        stop.isEnabled = appear >= .9f
        if (stop.visibility == View.VISIBLE) {
            val scale = if (fraction >= .5f) 1f else .6f + .4f * response(fraction * .49f, .26f, .48f)
            stop.scaleX = scale
            stop.scaleY = scale
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val edge = density / 2f
        val radius = minOf(32f * density, height / 2f)
        canvas.drawRoundRect(edge, edge, width - edge, height - edge, radius, radius, rim)
        if (lift > 0f) {
            val x = width * (.35f + shineX * .38f)
            canvas.save()
            canvas.translate(x, 0f)
            canvas.drawRoundRect(-x, 0f, width - x, height.toFloat(), radius, radius, light)
            canvas.restore()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        // Stretch only the glass. Keep the icons and text at their natural proportions.
        canvas.save()
        canvas.scale(1f / scaleX, 1f / scaleY, width / 2f, height / 2f)
        previousContent?.let {
            canvas.save()
            canvas.clipRect(text.left, paddingTop, width - paddingRight - stop.measuredWidth, height - paddingBottom)
            canvas.drawBitmap(it, 0f, (height - it.height) / 2f, outgoing)
            canvas.restore()
        }
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    private fun illuminate(value: Float, direction: Float) {
        lift = value.coerceIn(0f, 1f)
        shineX = direction
        light.alpha = (85 * lift).toInt()
        rim.alpha = (130 + 125 * lift).toInt()
        face.alpha = (255 - 20 * lift).toInt()
        elevation = (6 + 5 * lift) * density
        invalidate()
    }

    // The content stays legible while the glass stretches into the window padding.
    private fun shape(x: Float, y: Float) {
        scaleX = x.coerceAtMost(1f + 14f * density / width.coerceAtLeast(1))
        scaleY = y.coerceAtMost(1f + 14f * density / height.coerceAtLeast(1))
    }

    private fun animateShape(durationMs: Long, repeat: Boolean = false, update: (Float) -> Unit) {
        animator?.cancel()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            if (repeat) repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { update(it.animatedFraction) }
            start()
        }
    }

    fun press() {
        moving = false
        animator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) return
        val x = scaleX
        val y = scaleY
        val from = lift
        animateShape(320) { fraction ->
            val t = response(fraction * .32f, .30f, .2f)
            illuminate(from + (1f - from) * t, 0f)
            shape(x + (1.025f - x) * t, y + (1.085f - y) * t)
        }
    }

    private val trailX = Follower()
    private val trailY = Follower()
    private var edgeX = 0f
    private var edgeY = 0f

    fun pull(dx: Int, dy: Int, overX: Int, overY: Int) {
        trailX.target = dx.toFloat()
        trailY.target = dy.toFloat()
        edgeX = overX / (48f * density + abs(overX))
        edgeY = overY / (48f * density + abs(overY))
    }

    fun beginDrag() {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        trailX.reset()
        trailY.reset()
        pull(0, 0, 0, 0)
        val initialLift = lift
        var lastTime = 0f
        var held = 0f
        animateShape(1000, repeat = true) { time ->
            val dt = if (time < lastTime) time + 1f - lastTime else time - lastTime
            held = (held + dt).coerceAtMost(.4f)
            lastTime = time
            val lagX = trailX.advance(dt) / (65f * density)
            val lagY = trailY.advance(dt) / (65f * density)
            val strain = (abs(lagX) - abs(lagY)).coerceIn(-1f, 1f)
            val raised = initialLift + (1f - initialLift) * response(held, .30f, .2f)
            illuminate(raised, (lagX + edgeX).coerceIn(-1f, 1f))
            val stretch = strain * raised - 1.6f * abs(edgeX) + 1.6f * abs(edgeY)
            shape(1f + .024f * raised + .044f * stretch, 1f + .075f * raised - .115f * stretch)
        }
    }

    val settling get() = moving && animator?.isRunning == true
    private var moving = false

    fun release(dx: Int = 0, dy: Int = 0, move: ((Float) -> Unit)? = null) {
        if (!ValueAnimator.areAnimatorsEnabled()) {
            reset()
            move?.invoke(0f)
            return
        }
        moving = move != null
        val x = scaleX
        val y = scaleY
        val from = lift
        val direction = shineX
        val impact = ((abs(dy) - abs(dx)) / (85f * density)).coerceIn(-1f, 1f)
        animateShape(470) { fraction ->
            val remaining = if (fraction == 1f) 0f else 1f - response(fraction * .47f, .35f, .35f)
            val squash = impact * sin(fraction * PI * 2).toFloat() * (1f - fraction)
            shape(1f + (x - 1f) * remaining + .05f * squash,
                1f + (y - 1f) * remaining - .105f * squash)
            illuminate(from * remaining, direction * remaining)
            move?.invoke(remaining)
        }
    }

    fun reset() {
        moving = false
        animator?.cancel()
        shape(1f, 1f)
        illuminate(0f, 0f)
    }

    fun response(time: Float, period: Float, bounce: Float): Float {
        val phase = 2.0 * PI * time / period
        val damping = 1.0 - bounce
        val frequency = sqrt(1.0 - damping * damping)
        return (1.0 - exp(-damping * phase) * (cos(frequency * phase) +
            damping / frequency * sin(frequency * phase))).toFloat()
    }

    // Exact critically damped follow step. The lag decays even if the finger stops.
    private class Follower {
        var target = 0f
        private var position = 0f
        private var velocity = 0f

        fun reset() {
            position = 0f
            velocity = 0f
        }

        fun advance(dt: Float): Float {
            val omega = (2 * PI / .14).toFloat()
            val decay = exp(-omega * dt)
            val offset = position - target
            val v = velocity + omega * offset
            position = target + (offset + v * dt) * decay
            velocity = (velocity - omega * v * dt) * decay
            return target - position
        }
    }
}
