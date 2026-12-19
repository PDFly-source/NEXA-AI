package ai.nexa.personal.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * The live floating controller.
 *
 * Not a static badge: the ring colour follows the real session state, the five bars are driven
 * by actual microphone RMS while listening and by the speaking pulse while NEXA talks, and the
 * tap menu really mutes, really stops, and really reopens the app with the session intact.
 */
class NexaBubble private constructor(
    private val ctx: Context,
    private val host: Host
) {
    interface Host {
        fun onBubbleMute()
        fun onBubbleStop()
        fun onBubbleOpen()
    }

    private val main = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { hide() }
    private fun resetAutoClose() {
        main.removeCallbacks(autoClose)
        val minutes = NexaPrefs.bubbleAutoCloseMinutes
        if (minutes > 0 && view != null && state == NexaState.PASSIVE_WAKE) main.postDelayed(autoClose, minutes * 60_000L)
    }

    /** Apply a changed idle timeout immediately without touching the active voice session. */
    fun refreshAutoClose() {
        main.post { resetAutoClose() }
    }
    private var manager: WindowManager? = null
    private var view: BubbleView? = null
    private var params: WindowManager.LayoutParams? = null

    private var state: NexaState = NexaState.ACTIVE_LISTENING
    private var amplitude: Float = 0f
    private var muted: Boolean = false
    private var menuOpen: Boolean = false

    private fun dp(value: Float): Int = (value * ctx.resources.displayMetrics.density).toInt()

    fun show(): Boolean {
        if (view != null) return true
        val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return false
        manager = wm
        val bubble = BubbleView(ctx)
        bubble.onTap = { toggleMenu() }
        bubble.onDragEnd = { snapToEdge() }
        bubble.onMenuAction = { action -> handleAction(action) }
        val layout = WindowManager.LayoutParams(
            dp(BUBBLE_SIZE),
            dp(BUBBLE_SIZE),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ctx.resources.displayMetrics.widthPixels - dp(BUBBLE_SIZE + 8f)
            y = ctx.resources.displayMetrics.heightPixels / 2
        }
        view = bubble
        params = layout
        try {
            wm.addView(bubble, layout)
        } catch (e: Exception) {
            view = null
            params = null
            return false
        }
        bubble.state = state
        bubble.amplitude = amplitude
        bubble.muted = muted
        resetAutoClose()
        return true
    }

    fun hide() {
        main.removeCallbacks(autoClose)
        val bubble = view ?: return
        try {
            manager?.removeView(bubble)
        } catch (_: Exception) {
        }
        view = null
        params = null
        menuOpen = false
    }

    fun update(state: NexaState, amplitude: Float, muted: Boolean) {
        val previousState = this.state
        this.state = state
        this.amplitude = amplitude
        this.muted = muted
        main.post {
            if (state != NexaState.PASSIVE_WAKE) {
                main.removeCallbacks(autoClose)
            } else if (previousState != NexaState.PASSIVE_WAKE) {
                resetAutoClose()
            }
            view?.let {
                it.state = state
                it.amplitude = amplitude
                it.muted = muted
                it.invalidate()
            }
        }
    }

    private fun toggleMenu() {
        val bubble = view ?: return
        menuOpen = !menuOpen
        bubble.menuOpen = menuOpen
        resize()
    }

    private fun resize() {
        val bubble = view ?: return
        val layout = params ?: return
        layout.width = dp(WINDOW_WIDTH)
        layout.height = if (menuOpen) dp(BUBBLE_SIZE + MENU_HEIGHT + 16f) else dp(BUBBLE_SIZE)
        // Keep the bubble on screen when the window grows downwards.
        val metrics = ctx.resources.displayMetrics
        if (layout.y + layout.height > metrics.heightPixels) {
            layout.y = (metrics.heightPixels - layout.height).coerceAtLeast(0)
        }
        try {
            manager?.updateViewLayout(bubble, layout)
        } catch (_: Exception) {
        }
        bubble.invalidate()
    }

    private fun snapToEdge() {
        val layout = params ?: return
        val metrics = ctx.resources.displayMetrics
        val width = layout.width
        val target = if (layout.x + width / 2 < metrics.widthPixels / 2) dp(4f) else metrics.widthPixels - width - dp(4f)
        val start = layout.x
        val animator = android.animation.ValueAnimator.ofInt(start, target)
        animator.duration = 180
        animator.addUpdateListener {
            layout.x = it.animatedValue as Int
            view?.let { v -> try { manager?.updateViewLayout(v, layout) } catch (_: Exception) {} }
        }
        animator.start()
    }

    private fun handleAction(action: Int) {
        when (action) {
            ACTION_MUTE -> host.onBubbleMute()
            ACTION_STOP -> host.onBubbleStop()
            ACTION_OPEN -> host.onBubbleOpen()
        }
        menuOpen = false
        view?.menuOpen = false
        resize()
    }

    private inner class BubbleView(context: Context) : View(context) {
        var onTap: (() -> Unit)? = null
        var onDragEnd: (() -> Unit)? = null
        var onMenuAction: ((Int) -> Unit)? = null
        var state: NexaState = NexaState.ACTIVE_LISTENING
        var amplitude: Float = 0f
        var muted: Boolean = false
        var menuOpen: Boolean = false

        private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = dp(13f).toFloat()
            isFakeBoldText = true
        }
        private val barLevels = FloatArray(5)

        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        private fun accent(): Int {
            val stored = NexaPrefs.orbColor
            return stored.toInt()
        }

        private fun stateColor(): Int = when {
            muted -> 0xFFF59E0B.toInt()
            state == NexaState.SPEAKING_WITH_BARGE_IN -> accent()
            state == NexaState.THINKING_OR_EXECUTING -> 0xFF10B981.toInt()
            state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S -> accent()
            else -> 0xFF6366F1.toInt()
        }

        override fun onDraw(canvas: Canvas) {
            val size = dp(BUBBLE_SIZE).toFloat()
            val cx = width / 2f
            val cy = size / 2f
            val radius = size / 2f - dp(4f)

            bubblePaint.shader = RadialGradient(
                cx - radius * 0.3f, cy - radius * 0.35f, radius * 1.6f,
                intArrayOf(0xFF2A2A3AL.toInt(), 0xFF12121CL.toInt(), 0xFF07070DL.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, bubblePaint)

            val color = stateColor()
            val pulse = if (state == NexaState.SPEAKING_WITH_BARGE_IN) 1f + 0.12f * amplitude else 1f
            ringPaint.color = color
            ringPaint.strokeWidth = dp(2.2f).toFloat()
            ringPaint.alpha = if (muted) 235 else (150 + (105 * amplitude).toInt()).coerceIn(150, 255)
            canvas.drawCircle(cx, cy, radius * pulse, ringPaint)

            if (state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S ||
                state == NexaState.SPEAKING_WITH_BARGE_IN
            ) {
                for (i in barLevels.indices) {
                    val target = if (muted) 0.06f else {
                        val envelope = 0.45f + 0.55f * kotlin.math.cos((i - 2) / 2f * 1.2f)
                        (0.12f + amplitude * envelope * (0.7f + 0.3f * Math.sin((System.currentTimeMillis() / 90.0) + i).toFloat()))
                            .coerceIn(0.06f, 1f)
                    }
                    barLevels[i] += (target - barLevels[i]) * 0.35f
                }
                val barWidth = dp(2.6f).toFloat()
                val gap = dp(5.4f).toFloat()
                val totalWidth = barLevels.size * gap
                val startX = cx - totalWidth / 2f + gap / 2f
                barPaint.strokeWidth = barWidth
                barPaint.color = if (muted) 0xFFF59E0B.toInt() else Color.WHITE
                for (i in barLevels.indices) {
                    val half = (dp(11f) * barLevels[i])
                    val x = startX + i * gap
                    canvas.drawLine(x, cy - half, x, cy + half, barPaint)
                }
            } else {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
                canvas.drawCircle(cx, cy, dp(3.4f).toFloat(), dotPaint)
            }

            if (menuOpen) drawMenu(canvas, cx, size)
            postInvalidateOnAnimation()
        }

        private fun drawMenu(canvas: Canvas, cx: Float, top: Float) {
            val itemHeight = dp(44f).toFloat()
            val gap = dp(6f).toFloat()
            val width = dp(WINDOW_WIDTH - 12f).toFloat()
            val left = cx - width / 2f
            var y = top + gap
            val labels = listOf(if (muted) "Unmute" else "Mute", "Stop", "Open NEXA")
            val colors = listOf(
                if (muted) 0xFFF59E0B.toInt() else 0xFF1F2937.toInt(),
                0xFFDC2626.toInt(),
                accent()
            )
            labels.forEachIndexed { index, label ->
                menuPaint.color = colors[index]
                menuPaint.alpha = 240
                canvas.drawRoundRect(
                    RectF(left, y, left + width, y + itemHeight),
                    itemHeight / 2f, itemHeight / 2f, menuPaint
                )
                val textWidth = textPaint.measureText(label)
                canvas.drawText(label, cx - textWidth / 2f, y + itemHeight / 2f + textPaint.textSize / 3f, textPaint)
                y += itemHeight + gap
            }
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val layout = params ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resetAutoClose()
                    downX = event.rawX
                    downY = event.rawY
                    startX = layout.x
                    startY = layout.y
                    dragging = false
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && hypot(dx.toDouble(), dy.toDouble()) > dp(8f)) dragging = true
                    if (dragging) {
                        layout.x = startX + dx.toInt()
                        layout.y = startY + dy.toInt()
                        try {
                            manager?.updateViewLayout(this, layout)
                        } catch (_: Exception) {
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    resetAutoClose()
                    if (!dragging) {
                        val size = dp(BUBBLE_SIZE).toFloat()
                        if (menuOpen) {
                            val index = menuIndexAt(event.x, event.y, size)
                            if (index >= 0) {
                                onMenuAction?.invoke(index)
                                return true
                            }
                            if (event.y > size) return true
                        }
                        onTap?.invoke()
                    } else {
                        onDragEnd?.invoke()
                    }
                    return true
                }
            }
            return false
        }

        private fun menuIndexAt(x: Float, y: Float, top: Float): Int {
            val itemHeight = dp(44f).toFloat()
            val gap = dp(6f).toFloat()
            var start = top + gap
            for (i in 0 until 3) {
                if (y >= start && y <= start + itemHeight) return i
                start += itemHeight + gap
            }
            return -1
        }
    }

    companion object {
        const val BUBBLE_SIZE = 58f
        const val WINDOW_WIDTH = 148f
        const val MENU_HEIGHT = 150f
        const val ACTION_MUTE = 0
        const val ACTION_STOP = 1
        const val ACTION_OPEN = 2

        @Volatile private var instance: NexaBubble? = null

        fun show(context: Context, host: Host): Boolean {
            val existing = instance
            if (existing != null) return existing.show()
            val created = NexaBubble(context.applicationContext, host)
            val attached = created.show()
            if (attached) instance = created
            return attached
        }

        fun hide() {
            instance?.hide()
            instance = null
        }

        fun update(state: NexaState, amplitude: Float, muted: Boolean) {
            instance?.update(state, amplitude, muted)
        }

        /** Reschedule the visible bubble after the owner changes its auto-close preference. */
        fun refreshAutoClose() {
            instance?.refreshAutoClose()
        }

        fun visible(): Boolean = instance != null
    }
}
