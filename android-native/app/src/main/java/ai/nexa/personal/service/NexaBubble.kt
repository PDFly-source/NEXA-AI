package ai.nexa.personal.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The live floating glassmorphism controller.
 *
 * Uses the active Appearance theme accent/secondary colors for its Orb glow, translucent glass
 * surface, 1px luminous border, inner highlight, and 48dp+ touch-target controls:
 * 1. Resume / Pause
 * 2. Mute / Unmute
 * 3. Stop
 * 4. Open NEXA
 */
class NexaBubble private constructor(
    private val ctx: Context,
    private val host: Host
) {
    interface Host {
        fun onBubblePause()
        fun onBubbleMute()
        fun onBubbleStop()
        fun onBubbleOpen()
    }

    private val main = Handler(Looper.getMainLooper())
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
        return true
    }

    fun hide() {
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
        this.state = state
        this.amplitude = amplitude
        this.muted = muted
        main.post {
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
        bubble.animateMenu(menuOpen)
        resize()
    }

    private fun resize() {
        val bubble = view ?: return
        val layout = params ?: return
        val metrics = ctx.resources.displayMetrics
        val prevWidth = layout.width
        layout.width = if (menuOpen) dp(WINDOW_WIDTH) else dp(BUBBLE_SIZE)
        layout.height = if (menuOpen) dp(BUBBLE_SIZE + MENU_HEIGHT + 16f) else dp(BUBBLE_SIZE)
        if (layout.x + prevWidth / 2 > metrics.widthPixels / 2) {
            layout.x = (metrics.widthPixels - layout.width - dp(6f)).coerceAtLeast(0)
        }
        if (layout.y + layout.height > metrics.heightPixels) {
            layout.y = (metrics.heightPixels - layout.height - dp(12f)).coerceAtLeast(0)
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
        val target = if (layout.x + width / 2 < metrics.widthPixels / 2) dp(6f) else metrics.widthPixels - width - dp(6f)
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
            ACTION_PAUSE -> host.onBubblePause()
            ACTION_MUTE -> host.onBubbleMute()
            ACTION_STOP -> host.onBubbleStop()
            ACTION_OPEN -> host.onBubbleOpen()
        }
        menuOpen = false
        view?.menuOpen = false
        view?.animateMenu(false)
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
        private var menuAlpha: Float = 0f

        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeCap = Paint.Cap.ROUND
            style = Paint.Style.STROKE
        }
        private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val panelBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val menuBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF8FAFC.toInt()
            textSize = dp(13f).toFloat()
            isFakeBoldText = true
        }
        private val barLevels = FloatArray(5)

        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        fun animateMenu(open: Boolean) {
            val anim = android.animation.ValueAnimator.ofFloat(menuAlpha, if (open) 1f else 0f)
            anim.duration = 170
            anim.addUpdateListener {
                menuAlpha = it.animatedValue as Float
                invalidate()
            }
            anim.start()
        }

        private fun accent(): Int = NexaPrefs.orbColor.toInt()
        private fun secondaryAccent(): Int = NexaPrefs.orbSecondaryColor.toInt()

        private fun withAlpha(color: Int, alpha: Int): Int =
            Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

        private fun stateColor(): Int = when {
            muted -> 0xFF64748B.toInt()
            state == NexaState.SPEAKING_WITH_BARGE_IN -> accent()
            state == NexaState.THINKING_OR_EXECUTING -> secondaryAccent()
            state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S -> accent()
            else -> accent()
        }

        override fun onDraw(canvas: Canvas) {
            val size = dp(BUBBLE_SIZE).toFloat()
            val cx = width / 2f
            val cy = size / 2f
            val radius = size / 2f - dp(6f)
            val color = stateColor()

            // Outer Orb-colored soft glass glow
            glowPaint.shader = RadialGradient(
                cx, cy, radius * 1.32f,
                intArrayOf(withAlpha(color, if (muted) 40 else 95), Color.TRANSPARENT),
                floatArrayOf(0.4f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius * 1.25f, glowPaint)

            // Translucent deep glass sphere
            bubblePaint.shader = RadialGradient(
                cx - radius * 0.28f, cy - radius * 0.32f, radius * 1.45f,
                intArrayOf(withAlpha(color, if (muted) 60 else 110), 0xE20C1326.toInt(), 0xEE060914.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, bubblePaint)

            // Luminous 1dp border + top inner highlight
            val pulse = if (!muted && state == NexaState.SPEAKING_WITH_BARGE_IN) 1f + 0.08f * amplitude else 1f
            ringPaint.color = withAlpha(color, if (muted) 150 else (175 + (75 * amplitude).toInt()).coerceIn(175, 255))
            ringPaint.strokeWidth = dp(1.5f).toFloat()
            canvas.drawCircle(cx, cy, radius * pulse, ringPaint)

            highlightPaint.color = Color.argb(90, 255, 255, 255)
            highlightPaint.strokeWidth = dp(1.0f).toFloat()
            canvas.drawArc(
                RectF(cx - radius + dp(2f), cy - radius + dp(2f), cx + radius - dp(2f), cy + radius - dp(2f)),
                210f, 120f, false, highlightPaint
            )

            if (state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S ||
                state == NexaState.SPEAKING_WITH_BARGE_IN
            ) {
                for (i in barLevels.indices) {
                    val target = if (muted) 0.08f else {
                        val envelope = 0.45f + 0.55f * cos((i - 2) / 2f * 1.2f)
                        (0.16f + amplitude * envelope * (0.7f + 0.3f * sin((System.currentTimeMillis() / 90.0) + i).toFloat()))
                            .coerceIn(0.08f, 1f)
                    }
                    barLevels[i] += (target - barLevels[i]) * 0.35f
                }
                val barWidth = dp(2.4f).toFloat()
                val gap = dp(5.2f).toFloat()
                val totalWidth = barLevels.size * gap
                val startX = cx - totalWidth / 2f + gap / 2f
                barPaint.strokeWidth = barWidth
                barPaint.color = if (muted) 0xFF94A3B8.toInt() else Color.WHITE
                for (i in barLevels.indices) {
                    val half = dp(10.5f) * barLevels[i]
                    val x = startX + i * gap
                    canvas.drawLine(x, cy - half, x, cy + half, barPaint)
                }
            } else {
                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
                canvas.drawCircle(cx, cy, dp(3.8f).toFloat(), dotPaint)
            }

            if (menuOpen || menuAlpha > 0.01f) {
                drawGlassMenu(canvas, cx, size, accent(), secondaryAccent())
            }
            if (state != NexaState.PASSIVE_WAKE || menuAlpha in 0.01f..0.99f) {
                postInvalidateOnAnimation()
            }
        }

        private fun drawGlassMenu(canvas: Canvas, cx: Float, top: Float, primary: Int, secondary: Int) {
            val alphaScale = if (menuOpen && menuAlpha == 0f) 1f else menuAlpha
            val pad = dp(8f).toFloat()
            val itemHeight = dp(48f).toFloat()
            val gap = dp(6f).toFloat()
            val panelWidth = dp(WINDOW_WIDTH - 8f).toFloat()
            val panelLeft = cx - panelWidth / 2f
            val panelTop = top + dp(4f)
            val panelHeight = pad * 2 + itemHeight * 4 + gap * 3
            val panelRect = RectF(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight)

            // Outer glass panel backdrop
            panelPaint.shader = LinearGradient(
                panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight,
                intArrayOf(0xEB0B1224.toInt(), 0xEB070A16.toInt()),
                null, Shader.TileMode.CLAMP
            )
            panelPaint.alpha = (238 * alphaScale).toInt()
            canvas.drawRoundRect(panelRect, dp(22f).toFloat(), dp(22f).toFloat(), panelPaint)

            panelBorderPaint.color = withAlpha(primary, (120 * alphaScale).toInt())
            panelBorderPaint.strokeWidth = dp(1f).toFloat()
            canvas.drawRoundRect(panelRect, dp(22f).toFloat(), dp(22f).toFloat(), panelBorderPaint)

            val innerWidth = panelWidth - pad * 2
            val innerLeft = cx - innerWidth / 2f
            var y = panelTop + pad

            val pauseLabel = if (NexaPrefs.bubblePaused) "Resume" else "Pause"
            val labels = listOf(pauseLabel, if (muted) "Unmute" else "Mute", "Stop", "Open NEXA")
            val fills = listOf(
                withAlpha(primary, (64 * alphaScale).toInt()),
                if (muted) withAlpha(0xFFF59E0B.toInt(), (64 * alphaScale).toInt()) else Color.argb((28 * alphaScale).toInt(), 255, 255, 255),
                withAlpha(0xFFEF4444.toInt(), (60 * alphaScale).toInt()),
                withAlpha(secondary, (70 * alphaScale).toInt())
            )
            val borders = listOf(
                withAlpha(primary, (165 * alphaScale).toInt()),
                if (muted) withAlpha(0xFFF59E0B.toInt(), (165 * alphaScale).toInt()) else Color.argb((68 * alphaScale).toInt(), 255, 255, 255),
                withAlpha(0xFFEF4444.toInt(), (165 * alphaScale).toInt()),
                withAlpha(primary, (175 * alphaScale).toInt())
            )

            labels.forEachIndexed { index, label ->
                val rect = RectF(innerLeft, y, innerLeft + innerWidth, y + itemHeight)
                menuPaint.color = fills[index]
                canvas.drawRoundRect(rect, dp(16f).toFloat(), dp(16f).toFloat(), menuPaint)

                menuBorderPaint.color = borders[index]
                menuBorderPaint.strokeWidth = dp(1f).toFloat()
                canvas.drawRoundRect(rect, dp(16f).toFloat(), dp(16f).toFloat(), menuBorderPaint)

                textPaint.alpha = (255 * alphaScale).toInt()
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
            val pad = dp(8f).toFloat()
            val itemHeight = dp(48f).toFloat()
            val gap = dp(6f).toFloat()
            var start = top + dp(4f) + pad
            for (i in 0 until 4) {
                if (y >= start && y <= start + itemHeight) return i
                start += itemHeight + gap
            }
            return -1
        }
    }

    companion object {
        const val BUBBLE_SIZE = 58f
        const val WINDOW_WIDTH = 166f
        const val MENU_HEIGHT = 232f
        const val ACTION_PAUSE = 0
        const val ACTION_MUTE = 1
        const val ACTION_STOP = 2
        const val ACTION_OPEN = 3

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

        fun visible(): Boolean = instance != null
    }
}
