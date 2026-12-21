package com.saurlax.a13ngo.mobile

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.saurlax.a13ngo.R
import kotlin.math.cos
import kotlin.math.roundToInt

internal class MobileCapsule(
    private val context: Activity,
    host: MobileService,
    private val pause: () -> Unit,
    stop: () -> Unit,
) {
    private var app: CharSequence = ""
    private val wm = host.getSystemService(WindowManager::class.java)
    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
    private fun pill(color: String) = GradientDrawable().apply {
        setColor(Color.parseColor(color))
        cornerRadius = dp(32).toFloat()
    }

    private val panel = GlassPanel(context).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), dp(5), dp(6), dp(5))
    }
    private val window = CapsuleWindow(context, wm, panel) {
        // Sending another command in Go must not pause the active grant.
        if (!context.hasWindowFocus()) pause()
    }.apply {
        clipToPadding = false
        setPadding(dp(8), dp(8), dp(8), dp(8))
        addView(panel, FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER))
    }
    private val title = TextView(context).apply {
        setTextColor(Color.WHITE)
        textSize = 15f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val subtitle = TextView(context).apply {
        textSize = 12f
        setTextColor(Color.parseColor("#C2C0D5"))
    }
    private var expanded = false
    private val labels = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(48)
        addView(title)
        addView(subtitle)
        setOnClickListener {
            panel.beginReflow(detail, stopButton)
            expanded = !expanded
            layoutText()
            updateControls()
            window.resize(expanded)
        }
    }
    private val detail: ScrollView = object : ScrollView(context) {
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN &&
                (canScrollVertically(1) || canScrollVertically(-1))) {
                parent.requestDisallowInterceptTouchEvent(true)
            }
            return super.dispatchTouchEvent(event)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val limit = wm.currentWindowMetrics.bounds.height() / 3
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
        }
    }.apply {
        setPadding(dp(6), 0, dp(10), 0)
        addView(labels)
    }


    private fun layoutText() {
        labels.minimumWidth = if (expanded) dp(180) else 0
        val padding = if (expanded) dp(8) else 0
        labels.setPadding(0, padding, 0, padding)
        labels.stateDescription = context.getString(if (expanded) R.string.mobile_expanded else R.string.mobile_collapsed)
        for (line in listOf(title, subtitle)) {
            line.isSelected = false
            line.setSingleLine(!expanded)
            line.ellipsize = if (expanded) null else TextUtils.TruncateAt.MARQUEE
            line.marqueeRepeatLimit = -1
            line.setFadingEdgeLength(dp(9))
            line.isHorizontalFadingEdgeEnabled = !expanded
            line.isSelected = !expanded
        }
        detail.scrollTo(0, 0)
    }

    private fun control(color: String) = object : ImageButton(context) {
        override fun setPressed(pressed: Boolean) {
            if (isPressed != pressed && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
                if (!pressed) {
                    scaleX = minOf(scaleX, .86f)
                    scaleY = minOf(scaleY, .86f)
                }
                val size = if (pressed) .79f else 1f
                animate().scaleX(size).scaleY(size)
                    .setInterpolator(OvershootInterpolator(if (pressed) 0f else 2.8f))
                    .setDuration(if (pressed) 85 else 310).start()
            }
            super.setPressed(pressed)
        }
    }.apply {
        filterTouchesWhenObscured = true
        background = InsetDrawable(pill(color), dp(6))
        setPadding(0, 0, 0, 0)
        panel.addView(this, dp(48), dp(48))
    }

    private val stopButton: ImageButton
    private val action: ImageButton
    private val confirm: ImageButton
    private var awaitingApproval = false
    private var caption: CharSequence = app
    init {
        panel.addView(Beacon(context).apply {
            contentDescription = context.getString(R.string.mobile_move)
            setOnClickListener { window.swapEdges() }
        }, dp(48), dp(48))
        layoutText()
        panel.setOnClickListener { labels.performClick() }
        panel.addView(detail, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        stopButton = control("#40242F").apply {
            setImageResource(R.drawable.ic_mobile_stop)
            contentDescription = context.getString(R.string.mobile_stop)
            setOnClickListener { stop() }
        }
        action = control("#DCD7FF")
        // Keep approval on a distinct view so a gesture begun on Pause cannot approve.
        confirm = control("#DCD7FF").apply {
            setImageResource(R.drawable.ic_mobile_allow)
            contentDescription = context.getString(R.string.mobile_allow)
        }
        updateControls()
    }

    private fun updateControls() {
        val allow = expanded && awaitingApproval
        stopButton.visibility = if (expanded) View.VISIBLE else View.GONE
        action.visibility = if (allow) View.GONE else View.VISIBLE
        confirm.visibility = if (allow) View.VISIBLE else View.GONE
        val text = if (awaitingApproval && !expanded) context.getString(R.string.mobile_review, app) else caption
        if (subtitle.text.toString() != text.toString()) subtitle.text = text
    }

    fun covers(point: android.graphics.PointF): Boolean {
        val location = IntArray(2)
        window.getLocationOnScreen(location)
        return point.x >= location[0] && point.x < location[0] + window.width &&
            point.y >= location[1] && point.y < location[1] + window.height
    }

    fun expectTouches(count: Int) {
        window.injectedTouches = count
    }

    fun switchApp(label: CharSequence, mode: Int) {
        app = label
        show(mode)
    }

    fun show(status: Int, input: Input? = null, summary: String? = null, resume: (() -> Unit)? = null, approve: (() -> Unit)? = null) {
        val mode = context.getString(status)
        val heading = input?.description ?: summary ?: mode
        caption = if (heading == mode) app else context.getString(R.string.mobile_context, app, mode)
        if (title.text.toString() != heading) {
            title.text = heading
            detail.scrollTo(0, 0)
        }
        awaitingApproval = approve != null
        confirm.setOnClickListener(if (approve == null) null else View.OnClickListener { approve() })
        action.setImageResource(if (resume == null) R.drawable.ic_mobile_pause else R.drawable.ic_mobile_resume)
        action.contentDescription = context.getString(if (resume == null) R.string.mobile_pause else R.string.mobile_resume)
        action.setOnClickListener { (resume ?: pause).invoke() }
        updateControls()
        window.show(input?.bounds)
    }

    fun reply(mode: Int, text: String) {
        show(mode, summary = text)
        title.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun dismiss() = window.dismiss()
}

private class Beacon(context: Context) : View(context) {
    private val logo = (context.getDrawable(R.drawable.live_mobile_logo) as AnimatedVectorDrawable).apply {
        callback = this@Beacon
        setBounds(-18, -18, 18, 18)
    }

    override fun verifyDrawable(who: Drawable) = who === logo || super.verifyDrawable(who)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val animation = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3200
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { invalidate() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (ValueAnimator.areAnimatorsEnabled()) {
            animation.start()
            logo.start()
        }
    }

    override fun onDetachedFromWindow() {
        logo.stop()
        animation.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val phase = animation.animatedFraction
        val pulse = (1f - cos(phase * 2f * Math.PI.toFloat())) / 2
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(width / 48f, height / 48f)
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
