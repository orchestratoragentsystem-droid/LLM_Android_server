package com.example.agent

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.view.View
import kotlinx.coroutines.flow.MutableStateFlow

/** Уровень сигнала микрофона и последняя услышанная фраза (для индикаторов на экране). */
object Level {
    val level = MutableStateFlow(0f)
    val heard = MutableStateFlow("")

    fun rms(b: ByteArray, n: Int): Float {
        var sum = 0.0
        var cnt = 0
        var i = 0
        while (i + 1 < n) {
            val s = ((b[i + 1].toInt() shl 8) or (b[i].toInt() and 0xFF)).toShort().toInt()
            sum += s.toDouble() * s
            cnt++
            i += 2
        }
        if (cnt == 0) return 0f
        return (Math.sqrt(sum / cnt) / 32768.0 * 6.0).toFloat().coerceIn(0f, 1f)
    }
}

object Ui {
    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radius: Float = 28f) = GradientDrawable().apply {
        cornerRadius = radius
        setColor(color)
    }

    // ---- общий стиль приложений (как у «Стража камер») ----
    const val NAVY = 0xFF102A43.toInt()
    const val BG = 0xFFF2F5F8.toInt()
    const val TEXT = 0xFF1B2733.toInt()
    const val MUTED = 0xFF627D98.toInt()
    const val BLUE = 0xFF1E88E5.toInt()
    const val RED = 0xFFE53935.toInt()
    const val GREEN = 0xFF2E9E5B.toInt()
    const val AMBER = 0xFFF59E0B.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val LIGHT = 0xFFE4EAF1.toInt()

    fun bg(ctx: Context, color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(ctx, radiusDp).toFloat()
    }

    fun lp(ctx: Context, w: Int, h: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { setMargins(dp(ctx, l), dp(ctx, t), dp(ctx, r), dp(ctx, b)) }

    fun text(ctx: Context, s: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    fun button(ctx: Context, label: String, primary: Boolean = false, onClick: () -> Unit) = Button(ctx).apply {
        text = label
        isAllCaps = false
        textSize = 13f
        setTextColor(if (primary) WHITE else TEXT)
        background = bg(ctx, if (primary) BLUE else LIGHT, 10)
        stateListAnimator = null
        minHeight = dp(ctx, 40)
        minimumHeight = dp(ctx, 40)
        setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0)
        setOnClickListener { onClick() }
    }
}

/** Вместо кнопки в режиме «по имени»: показывает уровень сигнала, по нажатию включает/выключает слушание. */
class LevelView(ctx: Context) : View(ctx) {
    var active = false
        set(v) { field = v; invalidate() }
    var label = ""
        set(v) { field = v; invalidate() }

    private val levels = FloatArray(32)
    private var pos = 0
    private val density = ctx.resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF9CCC65.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 13f * density
    }

    fun push(v: Float) {
        levels[pos] = v
        pos = (pos + 1) % levels.size
        if (active) invalidate()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        bg.color = if (active) 0xFF1B5E20.toInt() else 0xFF424242.toInt()
        c.drawRoundRect(0f, 0f, w, h, 14f * density, 14f * density, bg)
        if (!active) {
            c.drawText("👂 нажмите, чтобы слушать по имени", w / 2, h / 2 + txt.textSize / 3, txt)
            return
        }
        val n = levels.size
        val bw = w / n
        for (i in 0 until n) {
            val v = levels[(pos + i) % n].coerceIn(0f, 1f)
            val bh = h * 0.12f + h * 0.55f * v
            val l = i * bw
            c.drawRoundRect(l + bw * 0.2f, (h - bh) / 2 - h * 0.08f, l + bw * 0.8f, (h + bh) / 2 - h * 0.08f,
                4f * density, 4f * density, bar)
        }
        if (label.isNotEmpty()) c.drawText(label, w / 2, h - 6f * density, txt)
    }
}
