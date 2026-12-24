package com.saurlax.a13ngo

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun AnimatedGoLogo(modifier: Modifier) {
    AndroidView(factory = { context -> A13nLogoView(context) }, modifier = modifier)
}

internal class A13nLogoView(context: Context) : View(context) {
    private val logo = (context.getDrawable(R.drawable.live_mobile_logo) as AnimatedVectorDrawable).apply {
        callback = this@A13nLogoView
        setBounds(-24, -24, 24, 24)
    }

    override fun verifyDrawable(who: Drawable) = who === logo || super.verifyDrawable(who)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (ValueAnimator.areAnimatorsEnabled()) logo.start()
    }

    override fun onDetachedFromWindow() {
        logo.stop()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.translate(width / 2f, height / 2f)
        val scale = minOf(width, height) / 48f
        canvas.scale(scale, scale)
        logo.draw(canvas)
    }
}
