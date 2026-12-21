package com.example.llmserver

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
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
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL

class MainActivity : AppCompatActivity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private lateinit var headerStatus: TextView
    private lateinit var pages: List<ScrollView>
    private lateinit var tabViews: List<TextView>
    private lateinit var toggle: Button
    private lateinit var serverInfo: TextView
    private lateinit var modelInfo: TextView
    private lateinit var queueView: TextView
    private lateinit var clientsBox: LinearLayout
    private lateinit var logView: TextView
    private val modelButtons = ArrayList<View>()

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        title = "LLM-сервер"
        window.statusBarColor = Ui.NAVY

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Ui.BG) }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Ui.NAVY)
            setPadding(dp(16), dp(14), dp(8), dp(12))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(Ui.text(this, "LLM-сервер", 20f, Ui.WHITE, true))
        headerStatus = Ui.text(this, "", 12f, 0xFFB8C7D9.toInt()).apply { maxLines = 2 }
        titles.addView(headerStatus)
        titles.addView(Ui.text(this, versionText(), 11f, 0xFF7F95AB.toInt()))
        header.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(Ui.text(this, "⚙", 26f, Ui.WHITE).apply {
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener { showTab(2) }
        })
        root.addView(header)

        pages = listOf(serverPage(), clientsPage(), settingsPage(), logPage())
        val content = FrameLayout(this)
        pages.forEach { content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH)) }
        root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.WHITE)
            elevation = dp(8).toFloat()
        }
        val labels = listOf("🖥\nСервер", "🔑\nКлиенты", "⚙\nНастройки", "📜\nЖурнал")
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
        renderClients()
        renderInfo()
        lifecycleScope.launch { ServerState.running.collect { renderInfo() } }
        lifecycleScope.launch { ServerState.error.collect { renderInfo() } }
        lifecycleScope.launch { Llm.status.collect { renderInfo() } }
        lifecycleScope.launch { Queue.changed.collect { renderQueue() } }
        lifecycleScope.launch { ServerLog.lines.collect { logView.text = it.joinToString("\n") } }
        lifecycleScope.launch { while (true) { delay(2000); renderQueue() } }
    }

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
            t.setTypeface(null, if (k == i) Typeface.BOLD else Typeface.NORMAL)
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

    private fun label(t: String) = Ui.text(this, t, 12f, Ui.MUTED).apply { setPadding(0, dp(10), 0, dp(2)) }

    // ---------- вкладка «Сервер» ----------

    private fun serverPage(): ScrollView = page {
        val ctx = this@MainActivity
        val c1 = Ui.card(ctx)
        serverInfo = Ui.text(ctx, "", 14f).apply { setTextIsSelectable(true) }
        c1.addView(serverInfo)
        toggle = Ui.button(ctx, "", primary = true) {
            if (ServerState.running.value) ServerService.stop(ctx) else ServerService.start(ctx)
        }
        c1.addView(toggle, Ui.lp(ctx, MATCH, WRAP, 0, 10, 0, 0))
        addView(c1)

        addView(Ui.section(ctx, "МОДЕЛЬ"))
        val c2 = Ui.card(ctx)
        modelInfo = Ui.text(ctx, "", 14f)
        c2.addView(modelInfo)
        val dl = Ui.button(ctx, "Скачать модель (2,6 ГБ, лучше по Wi-Fi)") {
            ServerService.start(ctx, ServerService.ACTION_DOWNLOAD)
        }
        val rl = Ui.button(ctx, "Перезагрузить модель (применить окно и движок)") {
            ServerService.start(ctx, ServerService.ACTION_RELOAD)
        }
        modelButtons += dl
        modelButtons += rl
        c2.addView(dl, Ui.lp(ctx, MATCH, WRAP, 0, 10, 0, 0))
        c2.addView(rl, Ui.lp(ctx, MATCH, WRAP, 0, 8, 0, 0))
        val testOut = Ui.text(ctx, "", 12f, Ui.MUTED).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        c2.addView(Ui.button(ctx, "Проверка: запрос к самому себе", primary = true) { selfTest(testOut) },
            Ui.lp(ctx, MATCH, WRAP, 0, 8, 0, 0))
        c2.addView(testOut)
        addView(c2)

        addView(Ui.section(ctx, "ОЧЕРЕДЬ ЗАПРОСОВ"))
        val c3 = Ui.card(ctx)
        queueView = Ui.text(ctx, "", 12f).apply { typeface = Typeface.MONOSPACE }
        c3.addView(queueView)
        addView(c3)
    }

    private fun renderInfo() {
        if (!::serverInfo.isInitialized || !::modelInfo.isInitialized || !::toggle.isInitialized) return
        val running = ServerState.running.value
        toggle.text = if (running) "■  Остановить сервер" else "▶  Запустить сервер"
        toggle.background = Ui.bg(this, if (running) Ui.RED else Ui.BLUE, 10)
        val sb = StringBuilder(if (running) "● Сервер работает" else "○ Сервер остановлен")
        if (ServerState.error.value.isNotEmpty()) sb.append("\n⚠ ").append(ServerState.error.value)
        if (running) {
            sb.append("\nНа этом телефоне: http://127.0.0.1:${Cfg.port(this)}/v1")
            if (Cfg.lan(this)) localIps().forEach { sb.append("\nВ сети: http://$it:${Cfg.port(this)}/v1") }
            else sb.append("\nДоступ из сети выключен")
        }
        serverInfo.text = sb.toString()
        val proxy = Cfg.mode(this) == "proxy"
        modelInfo.text = if (proxy) "Режим: прокси (очередь здесь, модель на другом сервере)\nСостояние: ${Llm.status.value}"
        else "Состояние: ${Llm.status.value}\nLiteRT-LM ${BuildConfig.LITERT_VERSION} · память телефона ${Cfg.totalRamMb(this)} МБ"
        modelButtons.forEach { it.isEnabled = !proxy; it.alpha = if (proxy) 0.4f else 1f }
        headerStatus.text = (if (running) "● работает" else "○ остановлен") + " · " + (if (proxy) "" else "модель: ") + Llm.status.value
    }

    private fun renderQueue() {
        if (!::queueView.isInitialized) return
        val now = System.currentTimeMillis()
        val sb = StringBuilder()
        val run = Queue.running
        sb.append(if (run == null) "Выполняется: ничего\n"
        else "Выполняется: ${run.client.name} (${(now - run.startedAt) / 1000} с)\n")
        val w = Queue.snapshot()
        if (w.isEmpty()) sb.append("Ожидают: никого") else {
            sb.append("Ожидают:")
            w.forEachIndexed { i, j ->
                sb.append("\n  ${i + 1}. ${j.client.name} · ${Clients.priorityName(j.priority)} · ${(now - j.created) / 1000} с")
            }
        }
        if (Queue.stats.isNotEmpty()) {
            sb.append("\n\nСтатистика:")
            for ((k, v) in Queue.stats) {
                val n = v[0] + v[1]
                sb.append("\n  $k: ответов ${v[0]}, ошибок ${v[1]}, ожидание в среднем ${"%.1f".format(if (n > 0) v[2] / n / 1000.0 else 0.0)} с")
            }
        }
        queueView.text = sb.toString()
    }

    private fun localIps(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
            .filter { !it.isLoopbackAddress && it.hostAddress?.contains(':') == false }
            .mapNotNull { it.hostAddress }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun selfTest(out: TextView) {
        out.text = "Проверяю…"
        lifecycleScope.launch {
            val r = withContext(Dispatchers.IO) {
                try {
                    val u = URL("http://127.0.0.1:${Cfg.port(this@MainActivity)}/v1/chat/completions")
                    val c = u.openConnection() as HttpURLConnection
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.connectTimeout = 5000
                    c.readTimeout = 300_000
                    c.setRequestProperty("Content-Type", "application/json")
                    c.setRequestProperty("Authorization", "Bearer ${Clients.all(this@MainActivity).first().token}")
                    val body = JSONObject().put("messages", JSONArray().put(
                        JSONObject().put("role", "user").put("content", "Ответь одним словом: привет")))
                    c.outputStream.use { it.write(body.toString().toByteArray()) }
                    val code = c.responseCode
                    val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
                    "HTTP $code\n" + txt.take(900)
                } catch (e: Throwable) {
                    "Ошибка: ${e.message}"
                }
            }
            out.text = r
        }
    }

    // ---------- вкладка «Клиенты» ----------

    private fun clientsPage(): ScrollView = page {
        val ctx = this@MainActivity
        addView(Ui.text(ctx, "У каждого клиента свой ключ и приоритет. Ключ нужно вписать в приложение-клиент " +
            "(агент, страж камер или любая программа с OpenAI-совместимым API).", 13f, Ui.MUTED).apply {
            setPadding(dp(16), dp(6), dp(16), dp(2))
        })
        clientsBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        addView(clientsBox)
        addView(Ui.section(ctx, "НОВЫЙ КЛИЕНТ"))
        val c = Ui.card(ctx)
        val nameEdit = EditText(ctx).apply { hint = "Имя, например camera"; setSingleLine() }
        c.addView(nameEdit)
        c.addView(Ui.button(ctx, "Добавить клиента", primary = true) {
            if (Clients.add(ctx, nameEdit.text.toString()) == null) {
                Toast.makeText(ctx, "Имя пустое или уже занято", Toast.LENGTH_SHORT).show()
            }
            nameEdit.setText("")
            renderClients()
        }, Ui.lp(ctx, MATCH, WRAP, 0, 8, 0, 0))
        addView(c)
    }

    private fun renderClients() {
        if (!::clientsBox.isInitialized) return
        clientsBox.removeAllViews()
        for (c in Clients.all(this)) {
            val card = Ui.card(this)
            val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            head.addView(Ui.text(this, c.name, 16f, Ui.TEXT, true), LinearLayout.LayoutParams(0, WRAP, 1f))
            head.addView(Ui.chip(this, "приоритет: ${Clients.priorityName(c.priority)}",
                when (c.priority) { 0 -> Ui.BLUE; 2 -> Ui.AMBER; else -> Ui.MUTED }))
            card.addView(head)
            card.addView(Ui.text(this, c.token, 12f, Ui.MUTED).apply {
                typeface = Typeface.MONOSPACE
                setTextIsSelectable(true)
                setPadding(0, dp(8), 0, dp(8))
            })
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun b(t: String, f: () -> Unit) {
                val v = Ui.rowButton(this, t)
                v.setOnClickListener { f() }
                row.addView(v, Ui.lp(this, 0, dp(44), 0, 0, 6, 0).apply { weight = 1f })
            }
            b("Копировать") {
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("key", c.token))
                Toast.makeText(this, "Ключ скопирован", Toast.LENGTH_SHORT).show()
            }
            b("Приоритет") { Clients.cyclePriority(this, c.name); renderClients() }
            b("Новый ключ") { Clients.regenerate(this, c.name); renderClients() }
            b("Удалить") { Clients.remove(this, c.name); renderClients() }
            (row.getChildAt(row.childCount - 1).layoutParams as LinearLayout.LayoutParams).rightMargin = 0
            card.addView(row)
            clientsBox.addView(card)
        }
    }

    // ---------- вкладка «Настройки» ----------

    private fun numberRow(card: LinearLayout, title: String, value: Int, onChange: (Int) -> Unit) {
        card.addView(label(title))
        card.addView(EditText(this).apply {
            setText(value.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { s?.toString()?.toIntOrNull()?.let(onChange) }
            })
        })
    }

    private fun textRow(card: LinearLayout, title: String, key: String, def: String) {
        card.addView(label(title))
        card.addView(EditText(this).apply {
            setText(Cfg.getStr(this@MainActivity, key, def))
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { Cfg.putStr(this@MainActivity, key, s?.toString().orEmpty()) }
            })
        })
    }

    private fun checkRow(card: LinearLayout, label: String, value: Boolean, onChange: (Boolean) -> Unit) {
        card.addView(CheckBox(this).apply {
            text = label
            textSize = 14f
            isChecked = value
            setOnCheckedChangeListener { _, on -> onChange(on) }
        })
    }

    private fun radioRow(card: LinearLayout, base: Int, key: String, options: List<Pair<String, String>>, current: String) {
        val g = RadioGroup(this)
        options.forEachIndexed { i, (value, label) ->
            g.addView(RadioButton(this).apply { id = base + i; text = label; isChecked = value == current })
        }
        g.setOnCheckedChangeListener { _, id -> Cfg.putStr(this, key, options[id - base].first) }
        card.addView(g)
    }

    private fun settingsPage(): ScrollView = page {
        val ctx = this@MainActivity

        addView(Ui.section(ctx, "РЕЖИМ РАБОТЫ"))
        val modeCard = Ui.card(ctx)
        radioRow(modeCard, 3200, "mode", listOf(
            "local" to "Локальная модель на этом телефоне (LiteRT)",
            "proxy" to "Прокси: очередь здесь, запросы уходят на другой сервер (llama.cpp и др.)",
        ), Cfg.mode(ctx))
        textRow(modeCard, "Адрес сервера, например http://192.168.1.50:8080", "up_url", "")
        textRow(modeCard, "Ключ сервера (--api-key), если он задан", "up_key", "")
        numberRow(modeCard, "Параллельных запросов к серверу (1 — строго по одному)", Cfg.proxyParallel(ctx)) {
            Cfg.putInt(ctx, "up_par", it)
        }
        val upOut = Ui.text(ctx, "", 12f, Ui.MUTED).apply { setTextIsSelectable(true) }
        modeCard.addView(Ui.button(ctx, "Проверить связь с сервером") {
            upOut.text = "Проверяю…"
            lifecycleScope.launch { upOut.text = withContext(Dispatchers.IO) { Proxy.checkText(ctx) } }
        }, Ui.lp(ctx, MATCH, WRAP, 0, 10, 0, 0))
        modeCard.addView(upOut)
        modeCard.addView(Ui.text(ctx, "Режим, адрес и число запросов применяются после перезапуска сервера. " +
            "В режиме прокси модель на телефоне не загружается.", 12f, Ui.MUTED).apply { setPadding(0, dp(6), 0, 0) })
        addView(modeCard)

        addView(Ui.section(ctx, "СЕТЬ"))
        val net = Ui.card(ctx)
        numberRow(net, "Порт", Cfg.port(ctx)) { Cfg.putInt(ctx, "port", it) }
        checkRow(net, "Доступ из локальной сети (иначе только с этого телефона)", Cfg.lan(ctx)) { Cfg.putBool(ctx, "lan", it) }
        checkRow(net, "Принимать запросы с этого телефона без ключа (для сторонних клиентов)", Cfg.openLocal(ctx)) {
            Cfg.putBool(ctx, "open_local", it)
        }
        net.addView(Ui.text(ctx, "Порт и доступ из сети применяются после перезапуска сервера.", 12f, Ui.MUTED)
            .apply { setPadding(0, dp(6), 0, 0) })
        addView(net)

        addView(Ui.section(ctx, "МОДЕЛЬ"))
        val mdl = Ui.card(ctx)
        numberRow(mdl, "Окно модели, токенов (0 — автоматически по памяти)", Cfg.windowSaved(ctx)) { Cfg.putInt(ctx, "window", it) }
        mdl.addView(Ui.text(ctx, "Память телефона: ${Cfg.totalRamMb(ctx)} МБ, рекомендуемое окно: ${Cfg.recommended(ctx)} ток. " +
            "Если памяти не хватит, сервер сам попробует вдвое меньше.", 12f, Ui.MUTED).apply { setPadding(0, dp(6), 0, 0) })
        if (Cfg.winCap(ctx) > 0) {
            mdl.addView(Ui.text(ctx, "Автоограничение по памяти: ${Cfg.winCap(ctx)} ток.", 12f, Ui.MUTED)
                .apply { setPadding(0, dp(6), 0, 0) })
            mdl.addView(Ui.button(ctx, "Сбросить автоограничение") {
                Cfg.putInt(ctx, Cfg.WIN_CAP, 0)
                recreate()
            }, Ui.lp(ctx, MATCH, WRAP, 0, 6, 0, 0))
        }
        mdl.addView(label("Основной движок модели"))
        radioRow(mdl, 3000, "backend_main", listOf("gpu" to "GPU (быстрее)", "cpu" to "CPU (экономнее по памяти)"), Cfg.backendMain(ctx))
        mdl.addView(label("Обработка картинок и видео"))
        radioRow(mdl, 3100, "backend_vision", listOf("gpu" to "GPU", "cpu" to "CPU (экономнее)"), Cfg.backendVision(ctx))
        checkRow(mdl, "Потоковый ответ вместе с инструментами (экспериментально)", Cfg.streamTools(ctx)) {
            Cfg.putBool(ctx, "stream_tools", it)
        }
        mdl.addView(Ui.text(ctx, "Движок и окно применяются после кнопки «Перезагрузить модель» на вкладке «Сервер».", 12f, Ui.MUTED)
            .apply { setPadding(0, dp(6), 0, 0) })
        addView(mdl)

        addView(Ui.section(ctx, "РАБОТА В ФОНЕ"))
        val bg = Ui.card(ctx)
        checkRow(bg, "Запускать при включении телефона", Cfg.autostart(ctx)) { Cfg.putBool(ctx, "autostart", it) }
        bg.addView(Ui.button(ctx, "Отключить экономию батареи") {
            val pm = getSystemService(PowerManager::class.java)
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } else Toast.makeText(ctx, "Уже отключена", Toast.LENGTH_SHORT).show()
        }, Ui.lp(ctx, MATCH, WRAP, 0, 8, 0, 0))
        addView(bg)
    }

    // ---------- вкладка «Журнал» ----------

    private fun logPage(): ScrollView = page {
        val ctx = this@MainActivity
        val c = Ui.card(ctx)
        logView = Ui.text(ctx, "", 12f).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        c.addView(logView)
        c.addView(Ui.button(ctx, "Скопировать журнал") {
            getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("log", ServerLog.lines.value.joinToString("\n")))
            Toast.makeText(ctx, "Журнал скопирован", Toast.LENGTH_SHORT).show()
        }, Ui.lp(ctx, MATCH, WRAP, 0, 10, 0, 0))
        addView(c)
    }
}
