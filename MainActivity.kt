package com.example.camwatch

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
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

    private lateinit var col: LinearLayout
    private lateinit var status: TextView
    private lateinit var toggle: Button
    private lateinit var camBox: LinearLayout
    private lateinit var logBox: LinearLayout
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.US)
    private val dateFmt = SimpleDateFormat("dd.MM HH:mm", Locale.US)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        title = "Страж камер"
        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(col) })

        status = TextView(this).apply { textSize = 14f; setPadding(0, dp(4), 0, dp(8)) }
        col.addView(status)
        toggle = Button(this).apply { isAllCaps = false; setOnClickListener { toggleWatching() } }
        col.addView(toggle)

        header("Камеры")
        camBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(camBox)
        button("＋ Добавить камеру") { editCamera(null) }

        header("Сервер модели")
        edit("Адрес сервера", "srv_url", "http://127.0.0.1:8760/v1")
        edit("Ключ клиента (с экрана сервера)", "srv_key", "")
        val srvOut = TextView(this).apply { textSize = 12f; setTextIsSelectable(true) }
        button("Проверить связь с сервером") {
            srvOut.text = "Проверяю…"
            lifecycleScope.launch { srvOut.text = withContext(Dispatchers.IO) { Server.health(this@MainActivity) } }
        }
        col.addView(srvOut)
        checkbox("Модель сама вызывает инструменты тревоги (alarm / all_clear)", "tools_mode", true)
        checkbox("Разрешить внешние адреса (камеры или сервер вне вашей сети)", "allow_external", false)
        hint("Запросы идут на сервер с низким приоритетом: голосовой агент не ждёт камеры. Но запрос камер " +
            "заменяет на сервере диалог агента, поэтому после проверки агент отвечает чуть дольше.")

        header("Сигналы")
        checkbox("Звук при тревоге", "sig_alarm_sound", true)
        checkbox("Уведомление при тревоге (с кадром)", "sig_alarm_notif", true)
        checkbox("Короткий сигнал, когда всё нормально", "sig_ok_beep", false)
        numberEdit("Длительность звука тревоги, секунд", "alarm_secs", 6)
        button("Проверить сигналы") { Signals.test(this) }
        hint("Для каждой камеры сигналы можно отключить отдельно в её настройках.")

        header("Работа в фоне")
        button("Отключить экономию батареи") {
            val pm = getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            button("Разрешить точные будильники (для точного расписания)") {
                if (!getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) {
                    startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                }
            }
        }

        header("Журнал проверок")
        logBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(logBox)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        render()
        lifecycleScope.launch { while (true) { delay(4000); render() } }
    }

    // ---------- состояние ----------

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
        render()
    }

    private fun render() {
        val on = Prefs.bool(this, "watching", false)
        toggle.text = if (on) "Остановить наблюдение" else "Запустить наблюдение"
        val cams = Cams.all(this)
        val next = Scheduler.nextAt(this)
        status.text = "Наблюдение: " + (if (on) "включено" else "выключено") +
            (if (on && next != null) "\nСледующая проверка: ${timeFmt.format(Date(next))}" else "") +
            "\nКамер: ${cams.size}, включено: ${cams.count { it.enabled }}"
        renderCams(cams)
        renderLog()
    }

    private fun decisionText(d: String) = when (d) {
        "alarm" -> "🔴 ТРЕВОГА"
        "ok" -> "🟢 норма"
        "unclear" -> "🟡 ответ неясен"
        "error" -> "⚠ ошибка"
        else -> "ещё не проверялась"
    }

    private fun kindText(c: Camera) = when (Capture.kindOf(c)) {
        "hls" -> "HLS"
        "mjpeg" -> "MJPEG"
        else -> "JPEG"
    }

    private fun renderCams(cams: List<Camera>) {
        camBox.removeAllViews()
        if (cams.isEmpty()) {
            camBox.addView(TextView(this).apply { text = "Камер пока нет."; alpha = 0.7f })
            return
        }
        for (c in cams) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(10))
            }
            card.addView(TextView(this).apply {
                text = "${c.name} · ${kindText(c)} · каждые ${c.intervalMin} мин" +
                    (if (c.group.isNotBlank()) " · группа ${c.group}" else "") +
                    (if (!c.enabled) " · ВЫКЛЮЧЕНА" else "")
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
            })
            card.addView(TextView(this).apply { text = c.prompt.take(160); textSize = 13f; alpha = 0.8f })
            val resRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            if (c.lastThumb.isNotEmpty()) {
                val f = Thumbs.file(this, c.lastThumb)
                if (f.exists()) {
                    val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 })
                    if (bmp != null) resRow.addView(ImageView(this).apply {
                        setImageBitmap(bmp)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }, LinearLayout.LayoutParams(dp(88), dp(66)).apply { setMargins(0, dp(4), dp(8), dp(4)) })
                }
            }
            resRow.addView(TextView(this).apply {
                text = decisionText(c.lastDecision) +
                    (if (c.lastAt > 0) " · ${dateFmt.format(Date(c.lastAt))}" else "") +
                    (if (c.lastAnswer.isNotBlank()) "\n${c.lastAnswer.take(160)}" else "")
                textSize = 13f
                setTextColor(if (c.lastDecision == "alarm") Color.rgb(229, 57, 53) else Color.GRAY)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            card.addView(resRow)

            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun b(t: String, f: () -> Unit) = row.addView(Button(this).apply {
                text = t; isAllCaps = false; textSize = 11f; setPadding(dp(2), 0, dp(2), 0); setOnClickListener { f() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            b("Кадр") { previewFrame(c) }
            b("Проверить") { checkNow(c) }
            b("Промпт") { editPrompt(c) }
            b("Изменить") { editCamera(c) }
            b("Удалить") {
                AlertDialog.Builder(this).setTitle("Удалить «${c.name}»?")
                    .setPositiveButton("Удалить") { _, _ -> Cams.remove(this, c.id); render() }
                    .setNegativeButton("Отмена", null).show()
            }
            card.addView(row)
            camBox.addView(card)
        }
    }

    private fun renderLog() {
        logBox.removeAllViews()
        val items = EventLog.last(this, 30)
        if (items.isEmpty()) {
            logBox.addView(TextView(this).apply { text = "Пока пусто."; alpha = 0.7f })
            return
        }
        for (e in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            if (e.thumb.isNotEmpty()) {
                val f = Thumbs.file(this, e.thumb)
                if (f.exists()) {
                    val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 4 })
                    if (bmp != null) row.addView(ImageView(this).apply {
                        setImageBitmap(bmp)
                        scaleType = ImageView.ScaleType.CENTER_CROP
                    }, LinearLayout.LayoutParams(dp(56), dp(42)).apply { setMargins(0, 0, dp(8), 0) })
                }
            }
            row.addView(TextView(this).apply {
                text = "${dateFmt.format(Date(e.ts))} · ${e.cam} · ${decisionText(e.decision)}\n${e.answer.take(140)}"
                textSize = 12f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            logBox.addView(row)
        }
    }

    // ---------- действия с камерой ----------

    private fun previewFrame(c: Camera) {
        Toast.makeText(this, "Получаю кадр…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val (jpeg, err) = withContext(Dispatchers.IO) {
                try { Capture.frames(this@MainActivity, c).first() to null } catch (t: Throwable) { null to (t.message ?: t.toString()) }
            }
            if (jpeg == null) {
                AlertDialog.Builder(this@MainActivity).setTitle("Кадр не получен").setMessage(err)
                    .setPositiveButton("Понятно", null).show()
            } else {
                val iv = ImageView(this@MainActivity).apply {
                    setImageBitmap(BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size))
                    adjustViewBounds = true
                }
                AlertDialog.Builder(this@MainActivity).setTitle(c.name).setView(iv)
                    .setPositiveButton("Закрыть", null).show()
            }
        }
    }

    private fun checkNow(c: Camera) {
        Toast.makeText(this, "Проверяю: кадр и запрос к серверу…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try { Cycle.runNow(this@MainActivity, c.id) } catch (t: Throwable) { "ошибка: ${t.message}" }
            }
            render()
            AlertDialog.Builder(this@MainActivity).setTitle("Результат проверки").setMessage(r)
                .setPositiveButton("Понятно", null).show()
        }
    }

    private fun editPrompt(c: Camera) {
        val e = EditText(this).apply {
            setText(c.prompt)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
        }
        AlertDialog.Builder(this).setTitle("Промпт для «${c.name}»").setView(e)
            .setPositiveButton("Сохранить") { _, _ ->
                Cams.update(this, c.id) { it.prompt = e.text.toString().trim() }
                render()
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
        fun label(t: String) = form.addView(TextView(this).apply { text = t; textSize = 13f; setPadding(0, dp(10), 0, 0) })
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
        label("Название камеры"); val fName = field(c.name, "например: Двор")
        label("Ссылка на камеру (снимок JPEG, MJPEG или HLS .m3u8)")
        val fUrl = field(c.url, "http://192.168.1.20/snapshot.jpg")
        label("Тип ссылки")
        val kinds = listOf("auto", "jpeg", "mjpeg", "hls")
        val sKind = spinner(listOf("Определить по ссылке", "JPEG-снимок", "MJPEG-поток", "HLS (.m3u8, MPEG-TS)"), kinds.indexOf(c.kind))
        form.addView(sKind)
        label("Промпт: вопрос к кадру")
        val fPrompt = field(c.prompt, "Есть ли на фото красная машина?", multi = true)
        label("Когда поднимать тревогу")
        val alarms = listOf("yes", "no", "never")
        val sAlarm = spinner(listOf("Если ответ ДА", "Если ответ НЕТ", "Не сигналить (только записывать)"), alarms.indexOf(c.alarmOn))
        form.addView(sAlarm)
        label("Как часто, минут (1–1440)"); val fInt = field(c.intervalMin.toString(), number = true)
        label("Кадров за раз (1–4)"); val fFr = field(c.frames.toString(), number = true)
        label("Пауза между кадрами, секунд"); val fGap = field(c.gapSec.toString(), number = true)
        label("Группа (камеры с одинаковой группой уходят одним запросом; пусто — отдельно)")
        val fGroup = field(c.group)
        label("Сколько прошлых отправок помнить (0–20)"); val fCtx = field(c.ctxN.toString(), number = true)
        val cImg = CheckBox(this).apply { text = "Прикладывать к памяти прошлые кадры (дольше)"; isChecked = c.ctxImages }
        val cSig = CheckBox(this).apply { text = "Сигналы этой камеры включены"; isChecked = c.signals }
        val cOn = CheckBox(this).apply { text = "Камера включена"; isChecked = c.enabled }
        form.addView(cImg); form.addView(cSig); form.addView(cOn)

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
                    t.ctxN = (fCtx.text.toString().toIntOrNull() ?: 3).coerceIn(0, 20)
                    t.ctxImages = cImg.isChecked
                    t.signals = cSig.isChecked
                    t.enabled = cOn.isChecked
                }
                if (existing == null) {
                    apply(c)
                    Cams.upsert(this, c)
                } else {
                    Cams.update(this, c.id) { apply(it) }   // не затираем результаты, которые обновил сервис
                }
                render()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------- элементы ----------

    private fun header(t: String) {
        col.addView(TextView(this).apply {
            text = t; textSize = 16f; setTypeface(null, Typeface.BOLD); setPadding(0, dp(18), 0, dp(4))
        })
    }

    private fun hint(t: String) {
        col.addView(TextView(this).apply { text = t; textSize = 13f; alpha = 0.75f; setPadding(0, dp(6), 0, dp(2)) })
    }

    private fun button(label: String, onClick: () -> Unit) {
        col.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { onClick() } })
    }

    private fun checkbox(label: String, key: String, def: Boolean) {
        col.addView(CheckBox(this).apply {
            text = label
            isChecked = Prefs.bool(this@MainActivity, key, def)
            setOnCheckedChangeListener { _, on -> Prefs.put(this@MainActivity, key, on) }
        })
    }

    private fun edit(label: String, key: String, def: String) {
        col.addView(TextView(this).apply { text = label; setPadding(0, dp(8), 0, 0) })
        col.addView(EditText(this).apply {
            setText(Prefs.str(this@MainActivity, key, def))
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { Prefs.put(this@MainActivity, key, s?.toString().orEmpty()) }
            })
        })
    }

    private fun numberEdit(label: String, key: String, def: Int) {
        col.addView(TextView(this).apply { text = label; setPadding(0, dp(8), 0, 0) })
        col.addView(EditText(this).apply {
            setText(Prefs.int(this@MainActivity, key, def).toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { s?.toString()?.toIntOrNull()?.let { Prefs.put(this@MainActivity, key, it) } }
            })
        })
    }
}
