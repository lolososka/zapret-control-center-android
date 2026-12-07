package io.github.dovecoteescapee.byedpi.activities

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.Build
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import io.github.dovecoteescapee.byedpi.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Power dial of the main screen, drawn to match the power button of the PC app and the site:
 * an accent arc fills the ring when the tunnel starts, a soft glow breathes behind it, and a
 * highlight runs around the ring while traffic flows. Busy shows a short spinning segment.
 *
 * All motion follows the system animation scale and stops while the view is hidden.
 */
class RouteDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {
    private val track = ContextCompat.getColor(context, R.color.dial_quiet)
    private val tick = ContextCompat.getColor(context, R.color.dial_quiet_strong)
    private val surface = ContextCompat.getColor(context, R.color.zapret_raised)
    private val line = ContextCompat.getColor(context, R.color.zapret_line_strong)
    private val muted = ContextCompat.getColor(context, R.color.zapret_muted)

    private var accent = ZapretAccent.current(context).color(context)

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = RectF()
    private val inner = RectF()
    private var glowShader: RadialGradient? = null
    private var arcShader: SweepGradient? = null
    private var shaderColor = 0
    private var shaderWidth = -1
    private var shaderHeight = -1
    private val packetOffsets = floatArrayOf(0f, 120f, 230f)
    private val packetSizes = floatArrayOf(3f, 2.2f, 2.6f)

    private var running = false
    private var busy = false
    /** 0 = off, 1 = on. Drives the arc fill and colour blend. */
    private var activeAmount = 0f
    /** Free-running phase in [0, 1) for the highlight, glow pulse and packets. */
    private var phase = 0f

    private var loop: ValueAnimator? = null
    private var stateAnimator: ValueAnimator? = null
    private var accentAnimator: ValueAnimator? = null

    override fun performClick(): Boolean = super.performClick()

    override fun setPressed(pressed: Boolean) {
        super.setPressed(pressed)
        animate().cancel()
        val amount = if (pressed && isEnabled) 0.95f else 1f
        if (!animationsEnabled()) {
            scaleX = amount
            scaleY = amount
            return
        }
        animate().scaleX(amount).scaleY(amount)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
            .setDuration(if (pressed) 120L else 420L).start()
    }

    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        animateActive(if (value) 1f else 0f)
        updateLoop()
        invalidate()
    }

    /** A short spinning segment while a probe or a transition is in progress. */
    fun setBusy(value: Boolean) {
        if (busy == value) return
        busy = value
        updateLoop()
        invalidate()
    }

    fun setAccent(color: Int, animated: Boolean = true) {
        accentAnimator?.cancel()
        if (!animated || !animationsEnabled() || !isAttachedToWindow) {
            accent = color
            invalidate()
            return
        }
        accentAnimator = ValueAnimator.ofObject(ArgbEvaluator(), accent, color).apply {
            duration = 520L
            interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener {
                accent = it.animatedValue as Int
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateLoop()
    }

    override fun onDetachedFromWindow() {
        animate().cancel()
        stopLoop()
        stateAnimator?.cancel()
        stateAnimator = null
        accentAnimator?.cancel()
        accentAnimator = null
        activeAmount = if (running) 1f else 0f
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            activeAmount = if (running) 1f else 0f
            updateLoop()
        } else {
            stopLoop()
            stateAnimator?.cancel()
            stateAnimator = null
            activeAmount = if (running) 1f else 0f
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val radius = size * 0.355f
        val active = activeAmount
        if (shaderColor != accent || shaderWidth != width || shaderHeight != height) {
            shaderColor = accent
            shaderWidth = width
            shaderHeight = height
            glowShader = RadialGradient(cx, cy, size * 0.5f,
                intArrayOf(accent, withAlpha(accent, 0.35f), Color.TRANSPARENT, Color.TRANSPARENT),
                floatArrayOf(0.3f, 0.62f, 0.9f, 1f), Shader.TileMode.CLAMP)
            arcShader = SweepGradient(cx, cy,
                intArrayOf(withAlpha(accent, 0.35f), accent, Color.WHITE, accent, withAlpha(accent, 0.35f)),
                floatArrayOf(0f, 0.55f, 0.62f, 0.7f, 1f))
        }

        drawGlow(canvas, cx, cy, size, active)
        drawTicks(canvas, cx, cy, radius, active)

        ring.set(cx - radius, cy - radius, cx + radius, cy + radius)
        stroke.shader = null
        stroke.strokeWidth = dp(3f)
        stroke.color = track
        canvas.drawArc(ring, 0f, 360f, false, stroke)

        if (active > 0.001f) drawActiveArc(canvas, cx, cy, active)
        if (busy) drawBusy(canvas)

        drawCore(canvas, cx, cy, radius, active)
        if (active > 0.4f && running) drawPackets(canvas, cx, cy, radius, active)
    }

    private fun drawGlow(canvas: Canvas, cx: Float, cy: Float, size: Float, active: Float) {
        if (active <= 0.01f) return
        val pulse = if (running) 0.82f + 0.18f * sin(phase * 2f * PI.toFloat() * 3f) else 1f
        val alpha = (0.34f * active * pulse).coerceIn(0f, 1f)
        val glowRadius = size * 0.5f
        glow.shader = glowShader
        glow.alpha = (alpha * 255).toInt()
        // Keep the circle edge inside the transparent band: some renderers sample the
        // gradient at t >= 1 on the anti-aliased rim and paint the centre colour there.
        canvas.drawCircle(cx, cy, glowRadius * 0.94f, glow)
        glow.shader = null
    }

    private fun drawTicks(canvas: Canvas, cx: Float, cy: Float, radius: Float, active: Float) {
        stroke.shader = null
        stroke.strokeWidth = dp(1.2f)
        val count = 60
        val head = phase * count
        repeat(count) { index ->
            val angle = Math.toRadians((index * 6f - 90f).toDouble())
            val major = index % 5 == 0
            val start = radius + dp(if (major) 10f else 12.5f)
            val end = radius + dp(17f)
            // A comet of lit ticks trails the highlight while the tunnel is up.
            val distance = ((head - index) % count + count) % count
            val lit = if (running) (1f - distance / 14f).coerceIn(0f, 1f) * active else 0f
            stroke.color = ColorUtils.blendARGB(tick, accent, lit)
            stroke.alpha = ((if (major) 170 else 90) + 85 * lit).toInt().coerceAtMost(255)
            canvas.drawLine(
                cx + cos(angle).toFloat() * start, cy + sin(angle).toFloat() * start,
                cx + cos(angle).toFloat() * end, cy + sin(angle).toFloat() * end,
                stroke,
            )
        }
    }

    private fun drawActiveArc(canvas: Canvas, cx: Float, cy: Float, active: Float) {
        stroke.strokeWidth = dp(3.4f)
        stroke.color = accent
        stroke.alpha = 255
        if (running && active > 0.98f) {
            // Rotating sweep highlight once the arc is complete.
            val rotation = phase * 360f
            stroke.shader = arcShader
            canvas.save()
            canvas.rotate(rotation - 90f, cx, cy)
            canvas.drawArc(ring, 0f, 360f, false, stroke)
            canvas.restore()
            stroke.shader = null
        } else {
            canvas.drawArc(ring, -90f, 360f * active, false, stroke)
        }
    }

    private fun drawBusy(canvas: Canvas) {
        stroke.shader = null
        stroke.strokeWidth = dp(3.4f)
        stroke.color = accent
        stroke.alpha = 255
        val start = phase * 360f * 4f - 90f
        canvas.drawArc(ring, start, 70f, false, stroke)
    }

    private fun drawCore(canvas: Canvas, cx: Float, cy: Float, radius: Float, active: Float) {
        val coreRadius = radius * 0.66f
        fill.shader = null
        fill.color = surface
        canvas.drawCircle(cx, cy, coreRadius, fill)
        stroke.shader = null
        stroke.strokeWidth = dp(1f)
        stroke.color = ColorUtils.blendARGB(line, accent, active * 0.55f)
        stroke.alpha = 255
        canvas.drawCircle(cx, cy, coreRadius, stroke)

        // Power glyph.
        val icon = coreRadius * 0.36f
        stroke.strokeWidth = dp(3f)
        stroke.color = ColorUtils.blendARGB(muted, accent, active)
        inner.set(cx - icon, cy - icon, cx + icon, cy + icon)
        canvas.drawArc(inner, -60f, 300f, false, stroke)
        canvas.drawLine(cx, cy - icon * 1.28f, cx, cy - icon * 0.18f, stroke)
    }

    private fun drawPackets(canvas: Canvas, cx: Float, cy: Float, radius: Float, active: Float) {
        val orbit = radius - dp(10f)
        val base = phase * 360f * 2f
        for (index in packetOffsets.indices) {
            val offset = packetOffsets[index]
            val sizeDp = packetSizes[index]
            val angle = Math.toRadians((base + offset - 90f).toDouble())
            fill.color = accent
            fill.alpha = (220 * ((active - 0.4f) / 0.6f)).toInt().coerceIn(0, 255)
            canvas.drawCircle(
                cx + cos(angle).toFloat() * orbit,
                cy + sin(angle).toFloat() * orbit,
                dp(sizeDp),
                fill,
            )
        }
        fill.alpha = 255
    }

    private fun updateLoop() {
        if ((running || busy) && isAttachedToWindow && windowVisibility == VISIBLE) startLoop() else stopLoop()
    }

    private fun startLoop() {
        if (loop != null || !animationsEnabled()) return
        loop = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 9_000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                phase = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun stopLoop() {
        loop?.cancel()
        loop = null
    }

    private fun animateActive(target: Float) {
        stateAnimator?.cancel()
        stateAnimator = null
        if (!animationsEnabled() || activeAmount == target) {
            activeAmount = target
            invalidate()
            return
        }
        stateAnimator = ValueAnimator.ofFloat(activeAmount, target).apply {
            duration = if (target > activeAmount) 900L else 420L
            interpolator = PathInterpolator(0.65f, 0f, 0.15f, 1f)
            addUpdateListener {
                activeAmount = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        ColorUtils.setAlphaComponent(color, (alpha.coerceIn(0f, 1f) * 255).toInt())

    private fun animationsEnabled(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled()

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
