package com.example.camwatch

import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** Просмотр кадров на весь экран: увеличение, перетаскивание, листание, подпись с ответом модели. */
class ImageViewerActivity : AppCompatActivity() {
    private lateinit var iv: ZoomImageView
    private lateinit var counter: TextView
    private var names: List<String> = emptyList()
    private var idx = 0

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        names = intent.getStringArrayExtra("names")?.toList().orEmpty()
        idx = intent.getIntExtra("start", 0).coerceIn(0, (names.size - 1).coerceAtLeast(0))
        val title = intent.getStringExtra("title").orEmpty()
        val caption = intent.getStringExtra("caption").orEmpty()
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val shade = 0xAA000000.toInt()

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        iv = ZoomImageView(this)
        root.addView(iv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(shade)
            setPadding(dp(14), dp(10), dp(6), dp(10))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.text(this, title, 16f, Color.WHITE, true))
        titles.addView(Ui.text(this, "щипок или двойное касание — увеличить", 11f, 0xFFB0BEC5.toInt()))
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        counter = Ui.text(this, "", 13f, 0xFFCFD8DC.toInt())
        top.addView(counter)
        top.addView(Ui.text(this, "  ✕  ", 22f, Color.WHITE, true).apply { setOnClickListener { finish() } })
        root.addView(top, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(shade)
            setPadding(dp(14), dp(8), dp(14), dp(10))
        }
        if (names.size > 1) {
            val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            nav.addView(Ui.button(this, "‹  Назад") { move(-1) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            nav.addView(Ui.button(this, "Вперёд  ›") { move(1) }, Ui.lp(this, 0, ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0, 0, 0).apply { weight = 1f })
            bottom.addView(nav)
        }
        if (caption.isNotBlank()) {
            bottom.addView(ScrollView(this).apply {
                addView(Ui.text(this@ImageViewerActivity, caption, 13f, Color.WHITE))
            }, Ui.lp(this, ViewGroup.LayoutParams.MATCH_PARENT, dp(120), 0, 8, 0, 0))
        }
        root.addView(bottom, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))

        setContentView(root)
        show()
    }

    private fun move(delta: Int) {
        if (names.isEmpty()) return
        idx = (idx + delta + names.size) % names.size
        show()
    }

    private fun show() {
        if (names.isEmpty()) return
        val f = Thumbs.file(this, names[idx])
        if (f.exists()) iv.setImageBitmap(BitmapFactory.decodeFile(f.path))
        counter.text = if (names.size > 1) "${idx + 1} / ${names.size}" else ""
    }
}
