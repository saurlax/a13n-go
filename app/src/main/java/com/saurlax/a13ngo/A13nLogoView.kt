package com.saurlax.a13ngo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.cos

@Composable
internal fun AnimatedGoLogo(modifier: Modifier) {
    AndroidView(factory = { context -> A13nLogoView(context) }, modifier = modifier)
}

internal class A13nLogoView(context: Context, private val capsule: Boolean = false) : View(context) {
    private val logo = (context.getDrawable(R.drawable.live_mobile_logo) as AnimatedVectorDrawable).apply {
        callback = this@A13nLogoView
        val radius = if (capsule) 18 else 24
        setBounds(-radius, -radius, radius, radius)
    }

    override fun verifyDrawable(who: Drawable) = who === logo || super.verifyDrawable(who)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val animation = if (capsule) {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3200
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { invalidate() }
        }
    } else null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (ValueAnimator.areAnimatorsEnabled()) {
            animation?.start()
            logo.start()
        }
    }

    override fun onDetachedFromWindow() {
        logo.stop()
        animation?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(width / 2f, height / 2f)
        val scale = minOf(width, height) / 48f
        canvas.scale(scale, scale)
        animation?.let { drawCapsuleRing(canvas, it.animatedFraction) }
        logo.draw(canvas)
    }

    private fun drawCapsuleRing(canvas: Canvas, phase: Float) {
        val pulse = (1f - cos(phase * 2f * Math.PI.toFloat())) / 2
        paint.style = Paint.Style.FILL
        paint.color = 0x444F46E5
        canvas.drawCircle(0f, 0f, 20f + pulse * 3, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(0f, 0f, 16f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0xFFAEA2FF.toInt()
        canvas.drawArc(-19f, -19f, 19f, 19f, 360f * phase - 90f, 85f + pulse * 90, false, paint)
        logo.draw(canvas)
    }
}
