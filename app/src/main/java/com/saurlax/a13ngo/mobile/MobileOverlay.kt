package com.saurlax.a13ngo.mobile

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.saurlax.a13ngo.R
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal class MobileOverlay(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val prefs = context.getSharedPreferences("live_mobile", Context.MODE_PRIVATE)
    private var windowManager: WindowManager? = null

    private var pillView: LinearLayout? = null
    private var pillParams: WindowManager.LayoutParams? = null
    private var pillEmoji: TextView? = null
    private var pillLabel: TextView? = null
    private var pillPauseBtn: TextView? = null

    private var cardView: LinearLayout? = null
    private var cardParams: WindowManager.LayoutParams? = null
    private var cardEmoji: TextView? = null
    private var cardStatus: TextView? = null
    private var cardMuteBtn: TextView? = null
    private var cardPauseBtn: TextView? = null
    private var cardFeedText: TextView? = null
    private var cardReplyText: TextView? = null
    private var cardReplyBox: LinearLayout? = null
    private var typePanel: LinearLayout? = null
    private var modePromptPanel: LinearLayout? = null
    private var commandInput: EditText? = null
    private var chipsRow: LinearLayout? = null

    private var touchView: TouchIndicatorView? = null
    private var touchParams: WindowManager.LayoutParams? = null

    private var voiceSession: VoiceSession? = null
    private var onPauseToggle: (() -> Unit)? = null
    private var onEndSession: (() -> Unit)? = null
    private var isPausedState = false
    private var isChatOnly = false
    private var typingMode = false

    private val feedEntries = ArrayDeque<String>()
    private var latestReply = ""
    private var lastEmoji = "🎙️"
    private var lastLabel = ""
    private var pulseAnimator: ValueAnimator? = null
    private val dimRunnable = Runnable { pillView?.animate()?.alpha(0.72f)?.setDuration(350)?.start() }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    private fun enabledOverlay(): Boolean = prefs.getBoolean("floating_overlay", true)
    private fun enabledHaptics(): Boolean = prefs.getBoolean("haptics_enabled", true)

    fun haptic(strong: Boolean = false) {
        if (!enabledHaptics()) return
        val ms = if (strong) 35L else 16L
        val amp = if (strong) 180 else 95
        runCatching {
            val effect = VibrationEffect.createOneShot(ms, amp)
            if (Build.VERSION.SDK_INT >= 31) {
                context.getSystemService(VibratorManager::class.java)?.defaultVibrator?.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Vibrator::class.java)?.vibrate(effect)
            }
        }
    }

    fun attach(
        host: MobileService,
        session: VoiceSession?,
        onPause: () -> Unit,
        onEnd: () -> Unit,
    ) {
        detach()
        voiceSession = session
        isChatOnly = session == null
        isPausedState = false
        onPauseToggle = onPause
        onEndSession = onEnd
        feedEntries.clear()
        latestReply = ""
        windowManager = host.getSystemService(WindowManager::class.java)
        if (!enabledOverlay()) return
        ensureTouchView()
        ensurePillView()
        updateState()
        haptic(strong = true)
    }

    fun detach() {
        main.removeCallbacksAndMessages(null)
        pulseAnimator?.cancel()
        pulseAnimator = null
        closeCard()
        pillView?.let { runCatching { windowManager?.removeViewImmediate(it) } }
        touchView?.let { runCatching { windowManager?.removeViewImmediate(it) } }
        pillView = null
        pillParams = null
        touchView = null
        touchParams = null
        windowManager = null
        voiceSession = null
        onPauseToggle = null
        onEndSession = null
    }

    fun updateState(paused: Boolean = isPausedState) {
        isPausedState = paused
        val session = voiceSession
        val emoji: String
        val label: String
        val animatePulse: Boolean
        when {
            paused -> {
                emoji = "⏸️"
                label = context.getString(R.string.overlay_status_paused)
                animatePulse = false
            }
            isChatOnly -> {
                emoji = "⚡"
                label = context.getString(R.string.mobile_control)
                animatePulse = true
            }
            session == null || !session.recording -> {
                emoji = "🔄"
                label = context.getString(R.string.overlay_status_connecting)
                animatePulse = true
            }
            session.work == VoiceSession.Work.ACTING -> {
                emoji = "⚡"
                label = session.lastAction.takeIf { it.isNotEmpty() }
                    ?.removePrefix("mobile_")?.replace('_', ' ')
                    ?.replaceFirstChar { it.uppercase() }
                    ?: context.getString(R.string.overlay_status_acting)
                animatePulse = true
            }
            session.work == VoiceSession.Work.THINKING -> {
                emoji = "🤔"
                label = context.getString(R.string.overlay_status_thinking)
                animatePulse = true
            }
            session.toolFailed -> {
                emoji = "⚠️"
                label = context.getString(R.string.overlay_status_failed)
                animatePulse = false
            }
            session.muted -> {
                emoji = "🔇"
                label = context.getString(R.string.overlay_status_muted)
                animatePulse = false
            }
            else -> {
                emoji = "🎙️"
                label = context.getString(R.string.overlay_status_listening)
                animatePulse = true
            }
        }
        lastEmoji = emoji
        lastLabel = label
        if (session != null && session.reply.isNotBlank()) {
            latestReply = session.reply.trim()
        }
        pillEmoji?.text = emoji
        pillLabel?.text = label
        pillPauseBtn?.text = if (paused) "▶️" else "⏸️"
        cardEmoji?.text = emoji
        cardStatus?.text = label
        cardPauseBtn?.text = if (paused) "▶️" else "⏸️"
        cardMuteBtn?.text = if (session?.muted == true) "🔇" else "🎙️"
        refreshCardFeed()
        wakePill()
        if (animatePulse) startPulse() else stopPulse()
    }

    fun recordAction(summary: String) {
        if (summary.isBlank()) return
        main.post {
            if (feedEntries.size >= 6) feedEntries.removeFirst()
            feedEntries.addLast(summary)
            refreshCardFeed()
        }
    }

    fun hideIndicatorsForCapture() {
        touchView?.clearNow()
        pillView?.visibility = View.INVISIBLE
        cardView?.visibility = View.INVISIBLE
    }

    fun restoreAfterCapture() {
        pillView?.visibility = View.VISIBLE
        cardView?.visibility = View.VISIBLE
    }

    fun showTapIndicator(x: Float, y: Float, emoji: String = "👆") {
        if (!enabledOverlay()) return
        haptic()
        ensureTouchView()?.showTap(x, y, emoji)
    }

    fun showSwipeIndicator(x1: Float, y1: Float, x2: Float, y2: Float, emoji: String = "➡️") {
        if (!enabledOverlay()) return
        haptic()
        ensureTouchView()?.showSwipe(x1, y1, x2, y2, emoji)
    }

    fun showBoundsIndicator(bounds: Rect, emoji: String) {
        if (!enabledOverlay() || bounds.isEmpty) return
        haptic()
        ensureTouchView()?.showBounds(bounds, emoji)
    }

    fun showPathIndicator(path: Path, emoji: String = "🎨") {
        if (!enabledOverlay()) return
        haptic()
        ensureTouchView()?.showPath(path, emoji)
    }

    private fun wakePill() {
        main.removeCallbacks(dimRunnable)
        pillView?.animate()?.alpha(1f)?.setDuration(150)?.start()
        if (cardView == null) {
            main.postDelayed(dimRunnable, 4200L)
        }
    }

    private fun startPulse() {
        if (pulseAnimator?.isRunning == true) return
        val target = pillEmoji ?: return
        pulseAnimator = ValueAnimator.ofFloat(1f, 1.18f, 1f).apply {
            duration = 1200L
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { anim ->
                val s = anim.animatedValue as Float
                target.scaleX = s
                target.scaleY = s
            }
            start()
        }
    }

    private fun stopPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        pillEmoji?.apply {
            scaleX = 1f
            scaleY = 1f
        }
    }

    private fun ensureTouchView(): TouchIndicatorView? {
        val wm = windowManager ?: return null
        touchView?.let { return it }
        val view = TouchIndicatorView(context)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        runCatching { wm.addView(view, params) }.onSuccess {
            touchView = view
            touchParams = params
        }
        return touchView
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensurePillView() {
        val wm = windowManager ?: return
        if (pillView != null) return
        val metrics = context.resources.displayMetrics
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(8), dp(6))
            elevation = dp(8).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E61C1829"))
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), Color.parseColor("#667C71E5"))
            }
        }
        val emojiView = TextView(context).apply {
            text = lastEmoji
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setPadding(dp(2), 0, dp(6), 0)
        }
        val labelView = TextView(context).apply {
            text = lastLabel
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(104)
            setPadding(0, 0, dp(6), 0)
        }
        fun miniButton(symbol: String, desc: Int, bg: Int, onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = symbol
                contentDescription = context.getString(desc)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(bg)
                }
                val size = dp(30)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginStart = dp(4)
                }
                setOnClickListener {
                    haptic()
                    onClick()
                }
            }
        }
        val pauseBtn = miniButton("⏸️", R.string.mobile_pause, Color.parseColor("#33FFFFFF")) {
            onPauseToggle?.invoke()
        }
        val stopBtn = miniButton("⏹️", R.string.voice_end, Color.parseColor("#88D94A4A")) {
            onEndSession?.invoke()
        }

        container.addView(emojiView)
        container.addView(labelView)
        container.addView(pauseBtn)
        container.addView(stopBtn)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("overlay_x", dp(12))
            y = prefs.getInt("overlay_y", (metrics.heightPixels * 0.18f).toInt())
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var dragging = false
        val dragTouchListener = View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wakePill()
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - touchX
                    val dy = event.rawY - touchY
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) dragging = true
                    if (dragging) {
                        val maxX = (metrics.widthPixels - container.width).coerceAtLeast(0)
                        val maxY = (metrics.heightPixels - container.height - dp(24)).coerceAtLeast(0)
                        params.x = (startX + dx.toInt()).coerceIn(0, maxX)
                        params.y = (startY + dy.toInt()).coerceIn(dp(24), maxY)
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        val maxX = (metrics.widthPixels - container.width).coerceAtLeast(0)
                        val targetX = if (params.x + container.width / 2 < metrics.widthPixels / 2) dp(10) else (maxX - dp(10)).coerceAtLeast(0)
                        ValueAnimator.ofInt(params.x, targetX).apply {
                            duration = 200L
                            interpolator = DecelerateInterpolator()
                            addUpdateListener { anim ->
                                params.x = anim.animatedValue as Int
                                runCatching { wm.updateViewLayout(container, params) }
                            }
                            start()
                        }
                        prefs.edit().putInt("overlay_x", targetX).putInt("overlay_y", params.y).apply()
                    } else {
                        haptic()
                        toggleCard()
                    }
                    wakePill()
                    true
                }
                else -> false
            }
        }
        emojiView.setOnTouchListener(dragTouchListener)
        labelView.setOnTouchListener(dragTouchListener)

        runCatching { wm.addView(container, params) }.onSuccess {
            pillView = container
            pillParams = params
            pillEmoji = emojiView
            pillLabel = labelView
            pillPauseBtn = pauseBtn
        }
    }

    private fun toggleCard() {
        if (cardView != null) closeCard() else openCard()
    }

    private fun openCard() {
        val wm = windowManager ?: return
        if (cardView != null) return
        typingMode = false
        main.removeCallbacks(dimRunnable)
        pillView?.alpha = 1f

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            elevation = dp(12).toFloat()
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F51A1726"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#668A7FF0"))
            }
        }

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val emoji = TextView(context).apply {
            text = lastEmoji
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(0, 0, dp(8), 0)
        }
        val status = TextView(context).apply {
            text = lastLabel
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        fun actionChip(textStr: String, bg: Int, click: () -> Unit) = TextView(context).apply {
            text = textStr
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(6) }
            setOnClickListener {
                haptic()
                click()
            }
        }

        val muteBtn = actionChip(if (voiceSession?.muted == true) "🔇" else "🎙️", Color.parseColor("#2EFFFFFF")) {
            voiceSession?.toggleMute()
        }
        val pauseBtn = actionChip(if (isPausedState) "▶️" else "⏸️", Color.parseColor("#2EFFFFFF")) {
            onPauseToggle?.invoke()
        }
        val endBtn = actionChip("⏹️", Color.parseColor("#99D94A4A")) {
            closeCard()
            onEndSession?.invoke()
        }
        val closeBtn = actionChip("✕", Color.parseColor("#22FFFFFF")) { closeCard() }

        header.addView(emoji)
        header.addView(status)
        if (!isChatOnly) header.addView(muteBtn)
        header.addView(pauseBtn)
        header.addView(endBtn)
        header.addView(closeBtn)
        card.addView(header)

        // Live mini reply + action feed
        val replyBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#228A7FF0"))
                cornerRadius = dp(14).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        val replyText = TextView(context).apply {
            setTextColor(Color.parseColor("#EAE6FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        }
        replyBox.addView(replyText)
        card.addView(replyBox)

        val feedScroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        val feedText = TextView(context).apply {
            setTextColor(Color.parseColor("#B8B2CC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
            maxLines = 5
        }
        feedScroll.addView(feedText)
        card.addView(feedScroll)

        // Voice vs Type prompt (for Live Mobile voice sessions)
        val promptPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        val promptTitle = TextView(context).apply {
            text = context.getString(R.string.overlay_choose_mode)
            setTextColor(Color.parseColor("#D5CFF0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, 0, 0, dp(8))
        }
        val buttonsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val voiceChoice = TextView(context).apply {
            text = context.getString(R.string.overlay_voice)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF5143B1"))
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
            setOnClickListener {
                haptic()
                voiceSession?.setMicListening(true)
                closeCard()
            }
        }
        val typeChoice = TextView(context).apply {
            text = context.getString(R.string.overlay_type)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#38FFFFFF"))
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
            setOnClickListener {
                haptic()
                switchToTypingMode()
            }
        }
        buttonsRow.addView(voiceChoice)
        buttonsRow.addView(typeChoice)
        promptPanel.addView(promptTitle)
        promptPanel.addView(buttonsRow)

        val typingBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        val chipScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val chips = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        chipScroll.addView(chips)
        typingBox.addView(chipScroll)

        val inputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        val input = EditText(context).apply {
            hint = context.getString(R.string.overlay_type_hint)
            setHintTextColor(Color.parseColor("#8F89A3"))
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            imeOptions = EditorInfo.IME_ACTION_SEND
            maxLines = 3
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#24FFFFFF"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#4DFFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
            setOnEditorActionListener { _, actionId, event ->
                if (actionId == EditorInfo.IME_ACTION_SEND ||
                    (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    submitTypedCommand()
                    true
                } else false
            }
        }
        val sendBtn = TextView(context).apply {
            text = "🚀"
            contentDescription = context.getString(R.string.overlay_send)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            val size = dp(40)
            layoutParams = LinearLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF5143B1"))
            }
            setOnClickListener { submitTypedCommand() }
        }
        inputRow.addView(input)
        inputRow.addView(sendBtn)
        typingBox.addView(inputRow)

        if (!isChatOnly) {
            card.addView(promptPanel)
            card.addView(typingBox)
        }

        val width = (context.resources.displayMetrics.widthPixels * 0.90f).toInt().coerceAtMost(dp(420))
        val params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(64)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }

        card.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                closeCard()
                true
            } else false
        }

        runCatching { wm.addView(card, params) }.onSuccess {
            cardView = card
            cardParams = params
            cardEmoji = emoji
            cardStatus = status
            cardMuteBtn = muteBtn
            cardPauseBtn = pauseBtn
            cardFeedText = feedText
            cardReplyText = replyText
            cardReplyBox = replyBox
            modePromptPanel = promptPanel
            typePanel = typingBox
            commandInput = input
            chipsRow = chips
            populateQuickChips()
            refreshCardFeed()
        }
    }

    private fun populateQuickChips() {
        val row = chipsRow ?: return
        row.removeAllViews()
        val recents = prefs.getString("recent_overlay_cmds", null)
            ?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val presets = listOf("What's on my screen?", "Go Home", "Scroll down", "Open Settings")
        val all = (recents + presets).distinct().take(6)
        all.forEach { cmd ->
            val chip = TextView(context).apply {
                text = cmd
                setTextColor(Color.parseColor("#E3DEFF"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#2A8A7FF0"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.parseColor("#448A7FF0"))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    haptic()
                    sendAndClose(cmd)
                }
            }
            row.addView(chip)
        }
    }

    private fun switchToTypingMode() {
        val wm = windowManager ?: return
        val card = cardView ?: return
        val params = cardParams ?: return
        typingMode = true
        modePromptPanel?.visibility = View.GONE
        typePanel?.visibility = View.VISIBLE
        params.flags = WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        runCatching { wm.updateViewLayout(card, params) }
        commandInput?.let { edit ->
            edit.requestFocus()
            edit.postDelayed({
                context.getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
            }, 80L)
        }
    }

    private fun submitTypedCommand() {
        val text = commandInput?.text?.toString()?.trim().orEmpty()
        if (text.isEmpty()) return
        haptic()
        val recents = prefs.getString("recent_overlay_cmds", null)
            ?.split('\n')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val updated = (listOf(text) + recents.filterNot { it == text }).take(4)
        prefs.edit().putString("recent_overlay_cmds", updated.joinToString("\n")).apply()
        sendAndClose(text)
    }

    private fun sendAndClose(text: String) {
        recordAction("⌨️ $text")
        voiceSession?.sendCommandText(text)
        closeCard()
    }

    private fun closeCard() {
        val card = cardView ?: return
        commandInput?.let { edit ->
            context.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(edit.windowToken, 0)
        }
        runCatching { windowManager?.removeViewImmediate(card) }
        cardView = null
        cardParams = null
        cardEmoji = null
        cardStatus = null
        cardMuteBtn = null
        cardPauseBtn = null
        cardFeedText = null
        cardReplyText = null
        cardReplyBox = null
        modePromptPanel = null
        typePanel = null
        commandInput = null
        chipsRow = null
        typingMode = false
        wakePill()
    }

    private fun refreshCardFeed() {
        val replyBox = cardReplyBox
        val replyView = cardReplyText
        if (replyBox != null && replyView != null) {
            if (latestReply.isNotBlank()) {
                replyBox.visibility = View.VISIBLE
                replyView.text = "🤖 $latestReply"
            } else {
                replyBox.visibility = View.GONE
            }
        }
        val feedView = cardFeedText
        if (feedView != null) {
            if (feedEntries.isEmpty()) {
                feedView.visibility = View.GONE
            } else {
                feedView.visibility = View.VISIBLE
                feedView.text = feedEntries.joinToString("\n")
            }
        }
    }

    private class TouchIndicatorView(context: Context) : View(context) {
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.parseColor("#FF6E61FF")
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#336E61FF")
        }
        private val badgeBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#E61C1829")
        }
        private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, context.resources.displayMetrics)
        }
        private var animator: ValueAnimator? = null
        private var progress = 0f
        private var mode = 0 // 0 none, 1 tap, 2 swipe, 3 bounds, 4 path
        private var p1 = PointF()
        private var p2 = PointF()
        private var rect = RectF()
        private var strokePath: Path? = null
        private var emoji = "👆"
        private val density = context.resources.displayMetrics.density

        fun clearNow() {
            animator?.cancel()
            mode = 0
            invalidate()
        }

        fun showTap(x: Float, y: Float, symbol: String) {
            mode = 1
            p1.set(x, y)
            emoji = symbol
            animate(650L)
        }

        fun showSwipe(x1: Float, y1: Float, x2: Float, y2: Float, symbol: String) {
            mode = 2
            p1.set(x1, y1)
            p2.set(x2, y2)
            emoji = symbol
            animate(700L)
        }

        fun showBounds(bounds: Rect, symbol: String) {
            mode = 3
            rect.set(bounds)
            emoji = symbol
            animate(650L)
        }

        fun showPath(path: Path, symbol: String) {
            mode = 4
            strokePath = Path(path)
            emoji = symbol
            animate(750L)
        }

        private fun animate(durationMs: Long) {
            animator?.cancel()
            progress = 0f
            animator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = durationMs
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    progress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            if (mode == 0 || progress >= 1f) return
            val alpha = ((1f - progress) * 255).toInt().coerceIn(0, 255)
            ringPaint.alpha = alpha
            fillPaint.alpha = (alpha * 0.35f).toInt()
            badgeBg.alpha = alpha
            emojiPaint.alpha = alpha
            ringPaint.strokeWidth = 3f * density

            when (mode) {
                1 -> {
                    val radius = (14f + 34f * progress) * density
                    canvas.drawCircle(p1.x, p1.y, radius, fillPaint)
                    canvas.drawCircle(p1.x, p1.y, radius, ringPaint)
                    drawEmojiBadge(canvas, p1.x, p1.y - radius - 14f * density)
                }
                2 -> {
                    ringPaint.strokeWidth = 4.5f * density
                    canvas.drawLine(p1.x, p1.y, p2.x, p2.y, ringPaint)
                    val angle = atan2(p2.y - p1.y, p2.x - p1.x)
                    val head = 14f * density
                    canvas.drawLine(
                        p2.x, p2.y,
                        p2.x - head * cos(angle - 0.5f), p2.y - head * sin(angle - 0.5f), ringPaint,
                    )
                    canvas.drawLine(
                        p2.x, p2.y,
                        p2.x - head * cos(angle + 0.5f), p2.y - head * sin(angle + 0.5f), ringPaint,
                    )
                    val curX = p1.x + (p2.x - p1.x) * progress
                    val curY = p1.y + (p2.y - p1.y) * progress
                    canvas.drawCircle(curX, curY, 10f * density, fillPaint)
                    drawEmojiBadge(canvas, curX, curY - 22f * density)
                }
                3 -> {
                    val corner = 12f * density
                    canvas.drawRoundRect(rect, corner, corner, fillPaint)
                    canvas.drawRoundRect(rect, corner, corner, ringPaint)
                    drawEmojiBadge(canvas, rect.centerX(), (rect.top - 16f * density).coerceAtLeast(32f * density))
                }
                4 -> {
                    strokePath?.let { path ->
                        ringPaint.strokeWidth = 4f * density
                        canvas.drawPath(path, ringPaint)
                        val len = hypot(width.toFloat(), height.toFloat())
                        if (len > 0f) drawEmojiBadge(canvas, width / 2f, 80f * density)
                    }
                }
            }
        }

        private fun drawEmojiBadge(canvas: Canvas, cx: Float, cy: Float) {
            val r = 18f * density
            val x = cx.coerceIn(r + 8f * density, (width - r - 8f * density).coerceAtLeast(r + 8f * density))
            val y = cy.coerceIn(r + 8f * density, (height - r - 8f * density).coerceAtLeast(r + 8f * density))
            canvas.drawCircle(x, y, r, badgeBg)
            canvas.drawText(emoji, x, y + 7f * density, emojiPaint)
        }
    }
}
