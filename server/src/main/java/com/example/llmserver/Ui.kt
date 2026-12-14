package com.example.llmserver

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.TextViewCompat

/** Небольшой набор готовых элементов, чтобы экраны выглядели единообразно. */
object Ui {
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

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun bg(ctx: Context, color: Int, radiusDp: Int): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(ctx, radiusDp).toFloat()
    }

    fun lp(ctx: Context, w: Int, h: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { setMargins(dp(ctx, l), dp(ctx, t), dp(ctx, r), dp(ctx, b)) }

    /** Белая карточка с тенью. */
    fun card(ctx: Context) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = bg(ctx, WHITE, 14)
        setPadding(dp(ctx, 14), dp(ctx, 12), dp(ctx, 14), dp(ctx, 12))
        elevation = dp(ctx, 2).toFloat()
        layoutParams = lp(ctx, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 6, 12, 6)
    }

    fun text(ctx: Context, s: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    /** Подпись раздела внутри карточки или страницы. */
    fun section(ctx: Context, s: String) = text(ctx, s, 13f, MUTED, true).apply {
        setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 2))
    }

    fun chip(ctx: Context, s: String, color: Int) = TextView(ctx).apply {
        text = s
        textSize = 11f
        setTextColor(WHITE)
        setTypeface(null, Typeface.BOLD)
        background = bg(ctx, color, 10)
        setPadding(dp(ctx, 9), dp(ctx, 3), dp(ctx, 9), dp(ctx, 3))
    }

    /** Кнопка для ряда одинаковых кнопок: одна строка, текст сам сжимается и не переносится. Высоту задаёт контейнер. */
    fun rowButton(ctx: Context, label: String) = Button(ctx).apply {
        text = label
        isAllCaps = false
        maxLines = 1
        setTextColor(TEXT)
        background = bg(ctx, LIGHT, 10)
        stateListAnimator = null
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(ctx, 4), 0, dp(ctx, 4), 0)
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(this, 10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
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
