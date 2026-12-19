package com.example.camwatch

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var headerStatus: TextView
    private lateinit var pages: List<ScrollView>
    private lateinit var tabViews: List<TextView>
    private lateinit var statusText: TextView
    private lateinit var toggle: android.widget.Button
    private lateinit var camList: LinearLayout
    private lateinit var logList: LinearLayout
    private lateinit var settingsBox: LinearLayout

    private var onlyAlarms = false
    private var sigCams = ""
    private var sigLog = ""
    private var pickKey = ""
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("dd.MM HH:mm", Locale.US)
    private val bmpCache = object : LruCache<String, Bitmap>(48) {}

    private val pickTone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        @Suppress("DEPRECATION")
        val u = r.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        if (u != null && pickKey.isNotEmpty()) {
            Prefs.put(this, pickKey, u.toString())
            buildSettings()
        }
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        title = "Страж камер"
        window.statusBarColor = Ui.NAVY

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Ui.NAVY)
            setPadding(dp(16), dp(14), dp(8), dp(12))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.text(this, "Страж камер", 20f, Ui.WHITE, true))
        headerStatus = Ui.text(this, "", 12f, 0xFFB8C7D9.toInt())
        titles.addView(headerStatus)
        titles.addView(Ui.text(this, versionText(), 11f, 0xFF7F95AB.toInt()))
        header.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(Ui.text(this, "⚙", 26f, Ui.WHITE).apply {
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener { showTab(2) }
        })
        root.addView(header)

        pages = listOf(cameraPage(), logPage(), settingsPage())
        val content = FrameLayout(this)
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.WHITE)
            elevation = dp(8).toFloat()
        }
        val labels = listOf("📷\nКамеры", "🕘\nЖурнал", "⚙\nНастройки")
        tabViews = labels.mapIndexed { i, label ->
            TextView(this).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 12f
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { showTab(i) }
            }.also { nav.addView(it, LinearLayout.LayoutParams(0, WRAP, 1f)) }
        }
        root.addView(View(this).apply { setBackgroundColor(Ui.LIGHT) }, LinearLayout.LayoutParams(MATCH, dp(1)))
        root.addView(nav)
        setContentView(root)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        showTab(0)
        render(true)
        lifecycleScope.launch { while (true) { delay(4000); render(false) } }
    }

    /** Номер сборки совпадает с номером запуска в Actions: по нему видно, какая версия установлена. */
    private fun versionText(): String = try {
        val p = packageManager.getPackageInfo(packageName, 0)
        "сборка №${p.longVersionCode} · v${p.versionName}"
    } catch (_: Throwable) {
        ""
    }

    private fun showTab(i: Int) {
        pages.forEachIndexed { k, p -> p.visibility = if (k == i) View.VISIBLE else View.GONE }
        tabViews.forEachIndexed { k, t ->
            t.setTextColor(if (k == i) Ui.BLUE else Ui.MUTED)
            t.setTypeface(null, if (k == i) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        }
    }

    private fun page(build: LinearLayout.() -> Unit): ScrollView {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(24))
        }
        col.build()
        return ScrollView(this).apply { addView(col) }
    }

    // ---------- страница «Камеры» ----------

    private fun cameraPage(): ScrollView = page {
        val ctx = this@MainActivity
        val top = Ui.card(ctx)
        statusText = Ui.text(ctx, "", 14f)
        top.addView(statusText)
        toggle = Ui.button(ctx, "", primary = true) { toggleWatching() }
        top.addView(toggle, Ui.lp(ctx, MATCH, WRAP, 0, 10, 0, 0))
        addView(top)
        camList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        addView(camList)
        addView(Ui.button(ctx, "＋  Добавить камеру", primary = true) { editCamera(null) }, Ui.lp(ctx, MATCH, WRAP, 12, 6, 12, 6))
    }

    private fun toggleWatching() {
        if (Prefs.bool(this, "watching", false)) {
            Prefs.put(this, "watching", false)
            WatchService.stop(this)
        } else {
            if (Cams.all(this).none { it.enabled }) {
                Toast.makeText(this, "Сначала добавьте и включите хотя бы одну камеру", Toast.LENGTH_LONG).show()
                return
            }
            val l = Cams.all(this)
            l.forEach { if (it.enabled) it.nextAt = 0 }
            Cams.save(this, l)
            Prefs.put(this, "watching", true)
            WatchService.start(this)
        }
        render(true)
    }

    private fun decisionText(d: String) = when (d) {
        "alarm" -> "🔴 ТРЕВОГА"
        "ok" -> "🟢 норма"
        "unclear" -> "🟡 ответ неясен"
        "error" -> "⚠ ошибка"
        else -> "не проверялась"
    }

    /** Короткая подпись для чипа статуса. */
    private fun chipText(d: String) = when (d) {
        "alarm" -> "ТРЕВОГА"
        "ok" -> "норма"
        "unclear" -> "неясно"
        "error" -> "ошибка"
        else -> "нет данных"
    }

    private fun decisionColor(d: String) = when (d) {
        "alarm" -> Ui.RED
        "ok" -> Ui.GREEN
        "unclear" -> Ui.AMBER
        "error" -> Ui.MUTED
        else -> Ui.MUTED
    }

    private fun kindText(c: Camera) = when (Capture.kindOf(c)) {
        "hls" -> "HLS"
        "mjpeg" -> "MJPEG"
        else -> "JPEG"
    }

    private fun memText(c: Camera) = when (c.memMode) {
        "answers" -> "ответы, ${c.ctxN} пров."
        "frames" -> "ответы и кадры, ${c.ctxN} пров."
        else -> "нет"
    }

    private fun thumbsOf(s: String) = s.split('|').filter { it.isNotBlank() }

    private fun thumbBitmap(name: String): Bitmap? {
        bmpCache.get(name)?.let { return it }
        val f = Thumbs.file(this, name)
        if (!f.exists()) return null
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 })
        if (b != null) bmpCache.put(name, b)
        return b
    }

    /** Превью кадра с закруглёнными углами; по нажатию открывается просмотр с увеличением. */
    private fun thumbView(name: String?, wDp: Int, hDp: Int, onClick: () -> Unit): ImageView? {
        val bmp = name?.let { thumbBitmap(it) } ?: return null
        return ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = Ui.bg(this@MainActivity, Ui.LIGHT, 8)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            layoutParams = Ui.lp(this@MainActivity, dp(wDp), dp(hDp), 0, 0, 10, 0)
            setOnClickListener { onClick() }
        }
    }

    private val bigCache = object : LruCache<String, Bitmap>(10) {}

    /** Кадр покрупнее (до ~1100 px) для больших превью. */
    private fun bigBitmap(name: String): Bitmap? {
        bigCache.get(name)?.let { return it }
        val f = Thumbs.file(this, name)
        if (!f.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var s = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / s > 1100) s *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        bigCache.put(name, b)
        return b
    }

    /** Крупный кадр на всю ширину, целиком (без обрезки); по нажатию открывается просмотр с увеличением. */
    private fun previewBox(names: List<String>, title: String, caption: String, widthPx: Int): View? {
        val bmp = names.firstOrNull()?.let { bigBitmap(it) } ?: return null
        val h = minOf(widthPx * bmp.height / bmp.width, dp(300))
        val box = FrameLayout(this).apply {
            background = Ui.bg(this@MainActivity, 0xFF0B1B2B.toInt(), 10)
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            setOnClickListener { openViewer(title, names, caption) }
            layoutParams = Ui.lp(this@MainActivity, widthPx, h, 0, 4, 0, 6)
        }
        box.addView(ImageView(this).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        box.addView(Ui.text(this, "🔍 увеличить" + (if (names.size > 1) " · кадров: ${names.size}" else ""), 11f, Ui.WHITE, true).apply {
            background = Ui.bg(this@MainActivity, 0x99000000.toInt(), 10)
            setPadding(dp(8), dp(3), dp(8), dp(3))
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.END or Gravity.BOTTOM).apply { setMargins(0, 0, dp(8), dp(8)) })
        return box
    }

    private fun caption(c: Camera): String =
        decisionText(c.lastDecision) + (if (c.lastAt > 0) " · ${dateFmt.format(Date(c.lastAt))}" else "") +
            (if (c.lastAnswer.isNotBlank()) "\n${c.lastAnswer}" else "") +
            (if (c.lastStats.isNotBlank()) "\n${c.lastStats}" else "") +
            "\n\nПромпт: ${c.prompt}"

    private fun openViewer(title: String, names: List<String>, caption: String) {
        if (names.isEmpty()) return
        startActivity(Intent(this, ImageViewerActivity::class.java)
            .putExtra("names", names.toTypedArray()).putExtra("title", title).putExtra("caption", caption))
    }

    private fun renderCameras(force: Boolean) {
        val cams = Cams.all(this)
        val showTiming = Prefs.bool(this, "show_timing", true)
        val sig = cams.joinToString("|") {
            listOf(it.id, it.name, it.url, it.prompt, it.lastAt, it.lastDecision, it.enabled, it.intervalMin, it.group, it.kind).joinToString(",")
        } + showTiming
        if (!force && sig == sigCams) return
        sigCams = sig
        camList.removeAllViews()
        if (cams.isEmpty()) {
            camList.addView(Ui.card(this).apply {
                addView(Ui.text(this@MainActivity, "Камер пока нет", 15f, Ui.TEXT, true))
                addView(Ui.text(this@MainActivity, "Нажмите «Добавить камеру», вставьте ссылку на снимок, MJPEG-поток или HLS и " +
                    "напишите вопрос к кадру, например: «Есть ли на фото красная машина?»", 13f, Ui.MUTED))
            })
            return
        }
        cams.forEach { camList.addView(cameraCard(it, showTiming)) }
    }

    private fun cameraCard(c: Camera, showTiming: Boolean): View {
        val card = Ui.card(this)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(Ui.text(this, c.name, 16f, Ui.TEXT, true), LinearLayout.LayoutParams(0, WRAP, 1f))
        head.addView(if (!c.enabled) Ui.chip(this, "выключена", Ui.MUTED) else Ui.chip(this, chipText(c.lastDecision), decisionColor(c.lastDecision)))
        card.addView(head)
        card.addView(Ui.text(this, "${kindText(c)} · каждые ${c.intervalMin} мин · кадров: ${c.frames}" +
            (if (c.group.isNotBlank()) " · группа «${c.group}»" else "") +
            " · память: ${memText(c)}", 12f, Ui.MUTED))
        card.addView(Ui.text(this, "«${c.prompt.ifBlank { "(промпт не задан)" }}»", 13f, Ui.TEXT).apply {
            setPadding(0, dp(8), 0, dp(8))
        })

        if (c.lastAt > 0) {
            val names = thumbsOf(c.lastThumb)
            previewBox(names, c.name, caption(c), resources.displayMetrics.widthPixels - dp(52))?.let { card.addView(it) }
            card.addView(Ui.text(this, dateFmt.format(Date(c.lastAt)) +
                (if (names.size > 1) " · кадров: ${names.size}" else ""), 12f, Ui.MUTED))
            if (c.lastAnswer.isNotBlank()) card.addView(Ui.text(this, c.lastAnswer.take(220), 14f, Ui.TEXT))
            if (showTiming && c.lastStats.isNotBlank()) card.addView(Ui.text(this, c.lastStats, 11f, Ui.MUTED))
        } else {
            card.addView(Ui.text(this, "Кадра ещё нет: нажмите «Кадр», чтобы увидеть, что снимает камера.", 13f, Ui.MUTED))
        }

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun b(label: String, f: (View) -> Unit) {
            val v = Ui.rowButton(this, label)
            v.setOnClickListener { f(v) }
            buttons.addView(v, Ui.lp(this, 0, dp(44), 0, 0, 6, 0).apply { weight = 1f })
        }
        b("Кадр") { previewFrame(c) }
        b("Проверить") { checkNow(c) }
        b("Промпт") { editPrompt(c) }
        b("⋯") { anchor ->
            PopupMenu(this, anchor).apply {
                menu.add(0, 1, 0, "Изменить")
                menu.add(0, 2, 1, if (c.enabled) "Выключить" else "Включить")
                menu.add(0, 4, 2, "Сбросить память")
                menu.add(0, 3, 3, "Удалить")
                setOnMenuItemClickListener {
                    when (it.itemId) {
                        1 -> editCamera(c)
                        2 -> { Cams.update(this@MainActivity, c.id) { x -> x.enabled = !x.enabled }; render(true) }
                        4 -> {
                            Hist.clear(this@MainActivity, c.groupKey())
                            Toast.makeText(this@MainActivity, "Память камеры сброшена", Toast.LENGTH_SHORT).show()
                        }
                        else -> AlertDialog.Builder(this@MainActivity).setTitle("Удалить «${c.name}»?")
                            .setPositiveButton("Удалить") { _, _ -> Cams.remove(this@MainActivity, c.id); render(true) }
                            .setNegativeButton("Отмена", null).show()
                    }
                    true
                }
                show()
            }
        }
        (buttons.getChildAt(buttons.childCount - 1).layoutParams as LinearLayout.LayoutParams).rightMargin = 0
        card.addView(buttons, Ui.lp(this, MATCH, WRAP, 0, 10, 0, 0))
        return card
    }

    // ---------- страница «Журнал» ----------

    private fun logPage(): ScrollView = page {
        val ctx = this@MainActivity
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        var fb: android.widget.Button? = null
        fb = Ui.button(ctx, "Только тревоги: выкл") {
            onlyAlarms = !onlyAlarms
            fb?.text = if (onlyAlarms) "Только тревоги: вкл" else "Только тревоги: выкл"
            render(true)
        }
        bar.addView(fb!!, LinearLayout.LayoutParams(0, WRAP, 1f))
        bar.addView(Ui.button(ctx, "Очистить журнал") {
            AlertDialog.Builder(ctx).setTitle("Очистить журнал?")
                .setPositiveButton("Очистить") { _, _ -> EventLog.clear(ctx); render(true) }
                .setNegativeButton("Отмена", null).show()
        }, Ui.lp(ctx, 0, WRAP, 8, 0, 0, 0).apply { weight = 1f })
        addView(bar)
        logList = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        addView(logList)
    }

    private fun renderLog(force: Boolean) {
        val items = EventLog.last(this, 60).filter { !onlyAlarms || it.decision == "alarm" }
        val showTiming = Prefs.bool(this, "show_timing", true)
        val sig = items.joinToString("|") { "${it.ts}${it.decision}" } + showTiming + onlyAlarms
        if (!force && sig == sigLog) return
        sigLog = sig
        logList.removeAllViews()
        if (items.isEmpty()) {
            logList.addView(Ui.card(this).apply {
                addView(Ui.text(this@MainActivity, if (onlyAlarms) "Тревог пока не было" else "Журнал пуст", 14f, Ui.MUTED))
            })
            return
        }
        for (e in items) {
            val card = Ui.card(this)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val names = thumbsOf(e.thumb)
            val cap = decisionText(e.decision) + " · ${dateFmt.format(Date(e.ts))}\n${e.answer}" +
                (if (e.stats.isNotBlank()) "\n${e.stats}" else "")
            thumbView(names.firstOrNull(), 150, 100) { openViewer(e.cam, names, cap) }?.let { row.addView(it) }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(Ui.text(this, e.cam, 14f, Ui.TEXT, true), LinearLayout.LayoutParams(0, WRAP, 1f))
            head.addView(Ui.chip(this, chipText(e.decision), decisionColor(e.decision)))
            info.addView(head)
            info.addView(Ui.text(this, dateFmt.format(Date(e.ts)) + (if (names.size > 1) " · кадров: ${names.size}" else ""), 11f, Ui.MUTED))
            info.addView(Ui.text(this, e.answer.take(160), 13f, Ui.TEXT))
            if (showTiming && e.stats.isNotBlank()) info.addView(Ui.text(this, e.stats, 11f, Ui.MUTED))
            row.addView(info, LinearLayout.LayoutParams(0, WRAP, 1f))
            card.addView(row)
            logList.addView(card)
        }
    }

    // ---------- страница «Настройки» ----------

    private fun settingsPage(): ScrollView = page {
        settingsBox = this
        buildSettings()
    }

    private fun label(t: String) = Ui.text(this, t, 12f, Ui.MUTED).apply { setPadding(0, dp(10), 0, dp(2)) }

    private fun prefEdit(key: String, def: String, number: Boolean = false): EditText = EditText(this).apply {
        setText(if (number) Prefs.int(this@MainActivity, key, def.toIntOrNull() ?: 0).toString() else Prefs.str(this@MainActivity, key, def))
        setSingleLine()
        if (number) inputType = InputType.TYPE_CLASS_NUMBER
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val v = s?.toString().orEmpty()
                if (number) v.toIntOrNull()?.let { Prefs.put(this@MainActivity, key, it) } else Prefs.put(this@MainActivity, key, v)
            }
        })
    }

    private fun prefCheck(label: String, key: String, def: Boolean) = CheckBox(this).apply {
        text = label
        textSize = 14f
        isChecked = Prefs.bool(this@MainActivity, key, def)
        setOnCheckedChangeListener { _, on -> Prefs.put(this@MainActivity, key, on) }
    }

    private fun prefSpinner(items: List<Pair<String, String>>, key: String, def: String, onChange: () -> Unit): Spinner =
        Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items.map { it.second })
            setSelection(items.indexOfFirst { it.first == Prefs.str(this@MainActivity, key, def) }.coerceAtLeast(0))
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                    val value = items[pos].first
                    if (value != Prefs.str(this@MainActivity, key, def)) {   // реагируем только на настоящий выбор
                        Prefs.put(this@MainActivity, key, value)
                        onChange()
                    }
                }
                override fun onNothingSelected(p: AdapterView<*>?) {}
            }
        }

    private fun prefSeek(key: String, def: Int) = SeekBar(this).apply {
        max = 100
        progress = Prefs.int(this@MainActivity, key, def)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (fromUser) Prefs.put(this@MainActivity, key, p)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun toneTitle(key: String): String {
        val s = Prefs.str(this, key, "")
        if (s.isEmpty()) return "Мелодия не выбрана"
        return try { RingtoneManager.getRingtone(this, Uri.parse(s))?.getTitle(this) ?: "Мелодия выбрана" } catch (_: Throwable) { "Мелодия выбрана" }
    }

    private fun pickTone(key: String) {
        pickKey = key
        val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
        Prefs.str(this, key, "").takeIf { it.isNotEmpty() }?.let { i.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it)) }
        pickTone.launch(i)
    }

    private fun buildSettings() {
        val ctx = this
        val b = settingsBox
        b.removeAllViews()

        b.addView(Ui.section(ctx, "СЕРВЕР МОДЕЛИ"))
        b.addView(Ui.card(ctx).apply {
            addView(label("Адрес сервера"))
            addView(prefEdit("srv_url", "http://127.0.0.1:8760/v1"))
            addView(label("Ключ клиента (с экрана сервера)"))
            addView(prefEdit("srv_key", ""))
            val out = Ui.text(ctx, "", 12f, Ui.MUTED).apply { setTextIsSelectable(true) }
            addView(Ui.button(ctx, "Проверить связь") {
                out.text = "Проверяю…"
                lifecycleScope.launch { out.text = withContext(Dispatchers.IO) { Server.health(ctx) } }
            }, Ui.lp(ctx, MATCH, WRAP, 0, 10, 0, 0))
            addView(out)
            addView(prefCheck("Модель сама вызывает инструменты тревоги (alarm / all_clear)", "tools_mode", true))
            addView(prefCheck("Показывать время обработки под результатами", "show_timing", true))
            addView(prefCheck("Разрешить внешние адреса (камеры или сервер вне вашей сети)", "allow_external", false))
        })

        b.addView(Ui.section(ctx, "КАДРЫ ДЛЯ МОДЕЛИ"))
        b.addView(Ui.card(ctx).apply {
            addView(label("Размер кадра, который уходит модели (длинная сторона)"))
            addView(prefSpinner(listOf(
                "768" to "768 px (быстрее)",
                "1024" to "1024 px",
                "1280" to "1280 px (как у камеры 1280×720)",
                "1600" to "1600 px (максимум)",
            ), "model_side", "1280") { })
            addView(Ui.text(ctx, "Кадр не увеличивается: если камера отдаёт меньше, уйдёт как есть. Чем крупнее кадр, тем дольше " +
                "обработка. Сравните время в замере под результатом: если на 768 и на 1280 оно одинаковое, " +
                "модель сама уменьшает картинку и крупнее не нужно.", 12f, Ui.MUTED).apply { setPadding(0, dp(8), 0, 0) })
        })

        b.addView(Ui.section(ctx, "СИГНАЛ ТРЕВОГИ"))
        b.addView(Ui.card(ctx).apply {
            addView(label("Звук"))
            addView(prefSpinner(Tones.ALARM_KINDS, "alarm_kind", "siren") { buildSettings() })
            if (Prefs.str(ctx, "alarm_kind", "siren") == "picked") {
                addView(Ui.text(ctx, toneTitle("alarm_uri"), 13f, Ui.TEXT).apply { setPadding(0, dp(6), 0, dp(4)) })
                addView(Ui.button(ctx, "Выбрать мелодию…") { pickTone("alarm_uri") })
            }
            addView(label("Длительность звука, секунд"))
            addView(prefEdit("alarm_secs", "6", number = true))
            addView(label("Громкость"))
            addView(prefSeek("sig_vol", 100))
            addView(prefCheck("Вибрация", "sig_vibrate", true))
            addView(prefCheck("Уведомление с кадром", "sig_alarm_notif", true))
            addView(Ui.button(ctx, "▶  Проверить тревогу", primary = true) { Signals.testAlarm(ctx) }, Ui.lp(ctx, MATCH, WRAP, 0, 8, 0, 0))
        })

        b.addView(Ui.section(ctx, "СИГНАЛ «ВСЁ НОРМАЛЬНО»"))
        b.addView(Ui.card(ctx).apply {
            addView(prefCheck("Подавать сигнал, когда всё в порядке", "sig_ok_beep", false))
            addView(label("Звук"))
            addView(prefSpinner(Tones.OK_KINDS, "ok_kind", "beep") { buildSettings() })
            if (Prefs.str(ctx, "ok_kind", "beep") == "picked") {
                addView(Ui.text(ctx, toneTitle("ok_uri"), 13f, Ui.TEXT).apply { setPadding(0, dp(6), 0, dp(4)) })
                addView(Ui.button(ctx, "Выбрать мелодию…") { pickTone("ok_uri") })
            }
            addView(Ui.button(ctx, "▶  Проверить сигнал", primary = false) { Signals.testOk(ctx) }, Ui.lp(ctx, MATCH, WRAP, 0, 8, 0, 0))
            addView(Ui.text(ctx, "Для каждой камеры сигналы можно отключить отдельно в её настройках.", 12f, Ui.MUTED).apply {
                setPadding(0, dp(8), 0, 0)
            })
        })

        b.addView(Ui.section(ctx, "РАБОТА В ФОНЕ"))
        b.addView(Ui.card(ctx).apply {
            addView(Ui.button(ctx, "Отключить экономию батареи") {
                val pm = getSystemService(PowerManager::class.java)
                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } else Toast.makeText(ctx, "Уже отключена", Toast.LENGTH_SHORT).show()
            })
            if (Build.VERSION.SDK_INT >= 31) {
                addView(Ui.button(ctx, "Разрешить точные будильники") {
                    if (!getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    } else Toast.makeText(ctx, "Уже разрешены", Toast.LENGTH_SHORT).show()
                }, Ui.lp(ctx, MATCH, WRAP, 0, 8, 0, 0))
            }
            addView(Ui.text(ctx, "Без этих двух разрешений проверки по расписанию могут запаздывать.", 12f, Ui.MUTED).apply {
                setPadding(0, dp(8), 0, 0)
            })
        })

        b.addView(Ui.section(ctx, "О ПРОГРАММЕ"))
        b.addView(Ui.card(ctx).apply {
            addView(Ui.text(ctx, "Страж камер, ${versionText()}", 14f, Ui.TEXT, true))
            addView(Ui.text(ctx, "Размер кадра для модели сейчас: ${Capture.modelSide(ctx)} px. Менять: блок «Кадры для модели» " +
                "выше. Если такого блока нет, у вас старая сборка: сравните номер сборки с номером последнего зелёного запуска " +
                "в Actions.", 12f, Ui.MUTED).apply { setPadding(0, dp(6), 0, 0) })
        })
    }

    // ---------- состояние ----------

    private fun render(force: Boolean) {
        val on = Prefs.bool(this, "watching", false)
        val cams = Cams.all(this)
        val next = Scheduler.nextAt(this)
        toggle.text = if (on) "■  Остановить наблюдение" else "▶  Запустить наблюдение"
        toggle.background = Ui.bg(this, if (on) Ui.RED else Ui.BLUE, 10)
        val nextText = if (on && next != null) "следующая проверка в ${timeFmt.format(Date(next))}" else ""
        statusText.text = "Наблюдение: " + (if (on) "включено" else "выключено") +
            (if (nextText.isNotEmpty()) "\n$nextText" else "") +
            "\nКамер: ${cams.size}, включено: ${cams.count { it.enabled }}"
        headerStatus.text = (if (on) "● наблюдение включено" else "○ наблюдение выключено") +
            (if (nextText.isNotEmpty()) " · $nextText" else "")
        renderCameras(force)
        renderLog(force)
    }

    // ---------- действия с камерой ----------

    private fun previewFrame(c: Camera) {
        Toast.makeText(this, "Получаю кадр…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val (names, err) = withContext(Dispatchers.IO) {
                try {
                    Capture.frames(this@MainActivity, c).map { Thumbs.save(this@MainActivity, it.view) } to null
                } catch (t: Throwable) {
                    null to (t.message ?: t.toString())
                }
            }
            if (names == null) {
                AlertDialog.Builder(this@MainActivity).setTitle("Кадр не получен").setMessage(err)
                    .setPositiveButton("Понятно", null).show()
            } else {
                openViewer("${c.name} — тестовый кадр", names, "Получено кадров: ${names.size}. Двойное касание или щипок — увеличение.")
            }
        }
    }

    private fun checkNow(c: Camera) {
        val dlg = AlertDialog.Builder(this).setTitle("Проверяю «${c.name}»")
            .setMessage("Получаю кадр и жду ответ сервера…").setCancelable(false).show()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try { Cycle.runNow(this@MainActivity, c.id) } catch (t: Throwable) { "ошибка: ${t.message}" }
            }
            dlg.dismiss()
            render(true)
            val cam = Cams.all(this@MainActivity).firstOrNull { it.id == c.id }
            if (cam != null && cam.lastDecision != "error" && cam.lastThumb.isNotEmpty()) {
                openViewer(cam.name, thumbsOf(cam.lastThumb), caption(cam))
            } else {
                AlertDialog.Builder(this@MainActivity).setTitle("Результат проверки").setMessage(r)
                    .setPositiveButton("Понятно", null).show()
            }
        }
    }

    private fun editPrompt(c: Camera) {
        val e = EditText(this).apply {
            setText(c.prompt)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        var names = thumbsOf(c.lastThumb)
        val holder = FrameLayout(this)
        fun showPreview() {
            holder.removeAllViews()
            holder.addView(previewBox(names, c.name, "Кадр камеры «${c.name}»", resources.displayMetrics.widthPixels - dp(80))
                ?: Ui.text(this, "Кадра ещё нет. Нажмите «Свежий кадр».", 13f, Ui.MUTED))
        }
        showPreview()
        box.addView(holder)
        box.addView(Ui.button(this, "📷  Свежий кадр") {
            Toast.makeText(this, "Получаю кадр…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val (n, err) = withContext(Dispatchers.IO) {
                    try {
                        Capture.frames(this@MainActivity, c).map { Thumbs.save(this@MainActivity, it.view) } to null
                    } catch (t: Throwable) {
                        null to (t.message ?: t.toString())
                    }
                }
                if (n != null) { names = n; showPreview() } else Toast.makeText(this@MainActivity, err, Toast.LENGTH_LONG).show()
            }
        }, Ui.lp(this, MATCH, WRAP, 0, 4, 0, 8))
        box.addView(e)
        AlertDialog.Builder(this).setTitle("Промпт для «${c.name}»").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Сохранить") { _, _ ->
                Cams.update(this, c.id) { it.prompt = e.text.toString().trim() }
                render(true)
            }
            .setNegativeButton("Отмена", null).show()
    }

    private fun spinner(items: List<String>, selected: Int): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected.coerceAtLeast(0))
    }

    private fun editCamera(existing: Camera?) {
        val c = existing ?: Camera(Cams.newId())
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        fun lab(t: String) = form.addView(label(t))
        fun field(init: String, hint: String = "", number: Boolean = false, multi: Boolean = false): EditText {
            val e = EditText(this).apply {
                setText(init)
                this.hint = hint
                if (number) inputType = InputType.TYPE_CLASS_NUMBER
                if (multi) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 3
                }
            }
            form.addView(e)
            return e
        }
        lab("Название камеры"); val fName = field(c.name, "например: Двор")
        lab("Ссылка на камеру (снимок JPEG, MJPEG или HLS .m3u8)")
        val fUrl = field(c.url, "http://192.168.1.20/snapshot.jpg")
        lab("Тип ссылки")
        val kinds = listOf("auto", "jpeg", "mjpeg", "hls")
        val sKind = spinner(listOf("Определить по ссылке", "JPEG-снимок", "MJPEG-поток", "HLS (.m3u8, MPEG-TS)"), kinds.indexOf(c.kind))
        form.addView(sKind)
        lab("Кадр с камеры: смотрите на него, когда пишете промпт (нажмите на кадр, чтобы увеличить)")
        var pNames = thumbsOf(c.lastThumb)
        val pHolder = FrameLayout(this)
        fun showP() {
            pHolder.removeAllViews()
            pHolder.addView(previewBox(pNames, fName.text.toString().ifBlank { "Камера" }, "Кадр камеры",
                resources.displayMetrics.widthPixels - dp(80))
                ?: Ui.text(this, "Кадра ещё нет. Вставьте ссылку и нажмите «Получить кадр».", 13f, Ui.MUTED))
        }
        showP()
        form.addView(pHolder)
        form.addView(Ui.button(this, "📷  Получить кадр по этой ссылке") {
            val tmp = Camera("tmp").apply {
                url = fUrl.text.toString().trim()
                kind = kinds[sKind.selectedItemPosition]
                frames = 1
            }
            if (tmp.url.isEmpty()) {
                Toast.makeText(this, "Сначала вставьте ссылку", Toast.LENGTH_SHORT).show()
                return@button
            }
            Toast.makeText(this, "Получаю кадр…", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val (n, err) = withContext(Dispatchers.IO) {
                    try {
                        Capture.frames(this@MainActivity, tmp).map { Thumbs.save(this@MainActivity, it.view) } to null
                    } catch (t: Throwable) {
                        null to (t.message ?: t.toString())
                    }
                }
                if (n != null) { pNames = n; showP() } else Toast.makeText(this@MainActivity, err, Toast.LENGTH_LONG).show()
            }
        }, Ui.lp(this, MATCH, WRAP, 0, 4, 0, 4))
        lab("Размер кадра для модели: ${Capture.modelSide(this)} px (меняется во вкладке «Настройки», блок «Кадры для модели»)")
        lab("Промпт: вопрос к кадру")
        val fPrompt = field(c.prompt, "Есть ли на фото красная машина?", multi = true)
        lab("Когда поднимать тревогу")
        val alarms = listOf("yes", "no", "never")
        val sAlarm = spinner(listOf("Если ответ ДА", "Если ответ НЕТ", "Не сигналить (только записывать)"), alarms.indexOf(c.alarmOn))
        form.addView(sAlarm)
        lab("Как часто, минут (1–1440)"); val fInt = field(c.intervalMin.toString(), number = true)
        lab("Кадров за раз (1–4)"); val fFr = field(c.frames.toString(), number = true)
        lab("Пауза между кадрами, секунд"); val fGap = field(c.gapSec.toString(), number = true)
        lab("Группа (камеры с одинаковой группой уходят одним запросом; пусто — отдельно)")
        val fGroup = field(c.group)
        lab("Память нужна только если вопрос сравнивает с прошлым, например «это тот же человек, что раньше?». " +
            "Обычно оставляйте «Нет»: тогда каждый запрос одноразовый.")
        val mems = listOf("off", "answers", "frames")
        val sMem = spinner(listOf("Нет: каждый запрос с чистого листа", "Помнить только ответы модели",
            "Помнить ответы и прошлые кадры (дольше)"), mems.indexOf(c.memMode))
        form.addView(sMem)
        lab("Сколько прошлых проверок помнить (1–20). В группе действует наибольшее значение среди её камер")
        val fCtx = field(c.ctxN.toString(), number = true)
        val cSig = CheckBox(this).apply { text = "Сигналы этой камеры включены"; isChecked = c.signals }
        val cOn = CheckBox(this).apply { text = "Камера включена"; isChecked = c.enabled }
        form.addView(cSig); form.addView(cOn)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Новая камера" else "Камера «${c.name}»")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Сохранить") { _, _ ->
                val name = fName.text.toString().trim()
                val url = fUrl.text.toString().trim()
                if (name.isEmpty() || url.isEmpty()) {
                    Toast.makeText(this, "Нужны название и ссылка", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                fun apply(t: Camera) {
                    t.name = name
                    t.url = url
                    t.kind = kinds[sKind.selectedItemPosition]
                    t.prompt = fPrompt.text.toString().trim()
                    t.alarmOn = alarms[sAlarm.selectedItemPosition]
                    t.intervalMin = (fInt.text.toString().toIntOrNull() ?: 10).coerceIn(1, 1440)
                    t.frames = (fFr.text.toString().toIntOrNull() ?: 1).coerceIn(1, 4)
                    t.gapSec = (fGap.text.toString().toIntOrNull() ?: 3).coerceIn(1, 60)
                    t.group = fGroup.text.toString().trim()
                    t.memMode = mems[sMem.selectedItemPosition]
                    t.ctxN = (fCtx.text.toString().toIntOrNull() ?: 3).coerceIn(1, 20)
                    t.signals = cSig.isChecked
                    t.enabled = cOn.isChecked
                }
                if (existing == null) {
                    apply(c)
                    Cams.upsert(this, c)
                } else {
                    Cams.update(this, c.id) { apply(it) }   // не затираем результаты, которые обновил сервис
                }
                render(true)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
