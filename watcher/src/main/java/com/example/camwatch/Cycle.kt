package com.example.camwatch

import android.content.Context
import android.os.SystemClock
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Один проход наблюдения: снимает кадры, отправляет серверу вместе с промптом камеры,
 * разбирает ответ (ДА/НЕТ и/или инструменты alarm и all_clear) и включает сигналы.
 * Камеры с одной группой уходят одним запросом.
 */
object Cycle {
    private val lock = Any()

    private const val SYSTEM = "Ты — система видеонаблюдения. Тебе присылают кадры с камер и вопрос по каждой камере. " +
        "Отвечай только по тому, что видно на кадрах, ничего не выдумывай. " +
        "На каждую камеру дай одну строку: «имя камеры: ДА» или «имя камеры: НЕТ», затем через тире коротко " +
        "(до 12 слов), что видишь. Если есть прежние проверки, учитывай их и можешь отметить, что изменилось."
    private const val TOOLS_HINT = " Дополнительно: если по условию камеры нужна тревога, вызови инструмент alarm " +
        "(camera, reason); если всё спокойно, вызови инструмент all_clear (camera, note). " +
        "Условие тревоги указано в вопросе к камере."

    private val yn = Regex("(?<![\\p{L}])(да|нет)(?![\\p{L}])", RegexOption.IGNORE_CASE)

    fun runDue(ctx: Context): String = synchronized(lock) { run(ctx, null) }
    fun runNow(ctx: Context, camId: String): String = synchronized(lock) { run(ctx, camId) }

    private fun run(ctx: Context, only: String?): String {
        val now = System.currentTimeMillis()
        val all = Cams.all(ctx)
        val groups: List<List<Camera>> = if (only != null) {
            listOfNotNull(all.firstOrNull { it.id == only }?.let { listOf(it) })
        } else {
            val active = all.filter { it.enabled }
            val due = active.filter { it.nextAt <= now }.map { it.groupKey() }.toSet()
            active.filter { it.groupKey() in due }.groupBy { it.groupKey() }.values.toList()
        }
        if (groups.isEmpty()) return "нечего проверять"
        val sb = StringBuilder()
        for (g in groups) {
            try {
                sb.append(processGroup(ctx, g)).append('\n')
            } catch (t: Throwable) {
                val retry = System.currentTimeMillis() + minOf(g.minOf { it.intervalMin }, 5) * 60_000L
                for (c in g) fail(ctx, c, t.message ?: t.toString(), retry)
                sb.append("ошибка: ${t.message}\n")
            }
        }
        return sb.toString().trim()
    }

    private fun text(t: String) = JSONObject().put("type", "text").put("text", t)

    private fun image(b: ByteArray) = JSONObject().put("type", "image_url").put("image_url",
        JSONObject().put("url", "data:image/jpeg;base64," + Base64.encodeToString(b, Base64.NO_WRAP)))

    private fun tool(name: String, desc: String, second: String) = JSONObject().put("type", "function").put("function",
        JSONObject().put("name", name).put("description", desc).put("parameters",
            JSONObject().put("type", "object")
                .put("properties", JSONObject()
                    .put("camera", JSONObject().put("type", "string").put("description", "camera name"))
                    .put(second, JSONObject().put("type", "string").put("description", "short text")))
                .put("required", JSONArray().put("camera"))))

    private fun toolsJson() = JSONArray()
        .put(tool("alarm", "Raise an alarm for a camera", "reason"))
        .put(tool("all_clear", "Report that everything is fine on a camera", "note"))

    private fun verdict(s: String): String? =
        yn.find(s)?.value?.lowercase()?.let { if (it == "да") "yes" else "no" }

    /** Строка ответа, относящаяся к камере (для запросов с несколькими камерами). */
    private fun lineFor(reply: String, name: String): String? {
        val n = name.trim().lowercase()
        return reply.lines().map { it.trim().trimStart('*', '-', '•', ' ') }
            .firstOrNull { it.lowercase().replace("«", "").replace("»", "").startsWith(n) }
    }

    private fun sec(ms: Long) = String.format(Locale.US, "%.1f", ms / 1000.0).replace('.', ',')

    /** Замер: сколько ушло на кадры, на запрос, и данные сервера (очередь, работа модели, режим диалога). */
    private fun stats(capMs: Long, askMs: Long, t: JSONObject?, mem: String): String {
        val sb = StringBuilder("⏱ кадры ${sec(capMs)} с · запрос ${sec(askMs)} с")
        if (t != null && t.has("prompt_ms")) {
            // llama.cpp: точное разделение обработки запроса и генерации
            sb.append(" (обработка ${sec(t.optDouble("prompt_ms", 0.0).toLong())} с, ${t.optInt("prompt_n")} ток.")
            if (t.optInt("cache_n") > 0) sb.append(", из кэша ${t.optInt("cache_n")}")
            sb.append(", генерация ${sec(t.optDouble("predicted_ms", 0.0).toLong())} с, ${t.optInt("predicted_n")} ток.)")
        } else if (t != null) {
            sb.append(" (очередь ${sec(t.optLong("queue_ms"))} с, модель ${sec(t.optLong("run_ms"))} с")
            if (!t.isNull("ttft_ms")) sb.append(", до первого слова ${sec(t.optLong("ttft_ms"))} с")
            when (t.optString("mode")) {
                "delta" -> sb.append(", диалог продолжен")
                "cache" -> sb.append(", кэш диалога")
                "rebuild" -> sb.append(", диалог пересобран")
            }
            sb.append(")")
        }
        sb.append(" · ").append(mem)
        return sb.toString()
    }

    private fun label(d: String) = when (d) {
        "alarm" -> "ТРЕВОГА"
        "ok" -> "норма"
        "unclear" -> "ответ неясен"
        else -> "ошибка"
    }

    private fun fail(ctx: Context, c: Camera, msg: String, retryAt: Long) {
        val t = System.currentTimeMillis()
        Cams.update(ctx, c.id) {
            it.lastDecision = "error"
            it.lastAnswer = msg.take(200)
            it.lastAt = t
            it.nextAt = retryAt
        }
        EventLog.add(ctx, Entry(t, c.name, msg.take(200), "error", ""))
    }

    private fun processGroup(ctx: Context, members: List<Camera>): String {
        val key = members.first().groupKey()
        val interval = members.minOf { it.intervalMin }.coerceIn(1, 1440)
        val retry = System.currentTimeMillis() + minOf(interval, 5) * 60_000L

        val tCap0 = SystemClock.elapsedRealtime()
        val captured = ArrayList<Pair<Camera, List<Frame>>>()
        for (c in members) {
            try {
                captured += c to Capture.frames(ctx, c)
            } catch (t: Throwable) {
                fail(ctx, c, "кадр не получен: ${t.message}", retry)
            }
        }
        val capMs = SystemClock.elapsedRealtime() - tCap0
        if (captured.isEmpty()) return "кадры не получены"

        val lead = captured.first().first
        val useTools = Prefs.bool(ctx, "tools_mode", true)
        val msgs = JSONArray()
        msgs.put(JSONObject().put("role", "system").put("content", SYSTEM + if (useTools) TOOLS_HINT else ""))

        // память «авто-чата»: последние отправки этой камеры или группы
        // Память по умолчанию выключена: каждый запрос одноразовый. Если включена, то на всю группу действует
        // самый «широкий» режим и наибольшая длина среди её камер.
        val mem = when {
            members.any { it.memMode == "frames" } -> "frames"
            members.any { it.memMode == "answers" } -> "answers"
            else -> "off"
        }
        val keep = if (mem == "off") 0 else members.filter { it.memMode != "off" }.maxOf { it.ctxN }.coerceIn(1, 20)
        val past = Hist.last(ctx, key, keep)
        var histFrames = 0
        for (h in past) {
            val parts = JSONArray().put(text("Предыдущая проверка в ${h.t}."))
            if (mem == "frames") {
                var shown = 0
                for (item in h.th.split('|').filter { it.isNotBlank() }) {
                    if (shown >= 4) break
                    val file = Thumbs.file(ctx, item.substringAfter('§'))
                    if (!file.exists()) continue
                    if (item.contains('§')) parts.put(text("Камера «${item.substringBefore('§')}», кадр из той проверки:"))
                    parts.put(image(Capture.toModelSize(ctx, file.readBytes())))
                    shown++
                    histFrames++
                  }
            }
            msgs.put(JSONObject().put("role", "user").put("content", parts))
            msgs.put(JSONObject().put("role", "assistant").put("content", h.a.ifBlank { ""ееетекста)" }))
        }

        val parts = JSONArray()
        for ((c, fr) in captured) {
            val cond = when (c.alarmOn) {
                "yes" -> "Тревога, если ответ ДА."
                "no" -> "Тревога, если ответ НЕТ."
                else -> "Тревогга не поднимай, только отвечай."
            }
            parts.put(text("Камера «${c.name}». Вопрос: ${c.prompt.trim()} $cond" +
                if (fr.size > 1) " Ниже ${fr.size} текущих кадров подряд." else " Ниже текущий кадр."))
            fr.forEach { parts.put(image(it.model)) }
        }
        parts.put(text(if (captured.size > 1) "Ответь по строке на каждую камеру."
        else "Ответь: ДА или НЕТ и коротко что видишь."))
        msgs.put(JSONObject().put("role", "user").put("content", parts))

        val tAsk0 = SystemClock.elapsedRealtime()
        val reply = Server.ask(ctx, key, msgs, if (useTools) toolsJson() else null)
        val memInfo = if (mem == "off") "память: нет" else "память: прошлых проверок ${past.size}, кадров $histFrames"
        val statsText = stats(capMs, SystemClock.elapsedRealtime() - tAsk0, reply.timings, memInfo)

        val alarms = HashMap<String, String>()
        val clears = HashSet<String>()
        for ((name, args) in reply.calls) {
            val o = try { JSONObject(args) } catch (_: Throwable) { JSONObject() }
            val cam = o.optString("camera").trim().lowercase()
            if (name == "alarm") alarms[cam] = o.optString("reason")
            else if (name == "all_clear") clears += cam
        }

        val single = captured.size == 1
        val tNow = System.currentTimeMillis()
        val summary = StringBuilder()
        val refs = ArrayList<String>()     // «камера§файл»: по одному прошлому кадру на камеру для памяти
        for ((c, fr) in captured) {
            val nameKey = c.name.trim().lowercase()
            val line = if (single) reply.text.trim() else (lineFor(reply.text, c.name) ?: "")
            val v = verdict(if (single) line else line.replace(c.name, "", ignoreCase = true))
            val toolAlarm = if (single) alarms.isNotEmpty() else alarms.containsKey(nameKey)
            val toolClear = if (single) clears.isNotEmpty() else clears.contains(nameKey)
            val textAlarm = when (c.alarmOn) {
                "yes" -> v == "yes"
                "no" -> v == "no"
                else -> false
            }
            // тревога, если её назвал инструмент или ответ совпал с условием камеры (лучше лишняя тревога)
            val decision = when {
                toolAlarm || textAlarm -> "alarm"
                v == null && !toolClear -> "unclear"
                else -> "ok"
            }
            val toolReason = (if (single) alarms.values.firstOrNull() else alarms[nameKey]).orEmpty()
            val shown = line.ifBlank { reply.text.trim().ifBlank { "(модель ответила только инструментом)" } }
            val reason = toolReason.ifBlank { shown }
            val names = fr.map { Thumbs.save(ctx, it.view) }    // все кадры, чтобы их можно было рассмотреть
            val th = names.joinToString("|")
            refs += "${c.name}§${names.first()}"
            Cams.update(ctx, c.id) {
                it.lastAnswer = shown.take(300)
                it.lastAt = tNow
                it.lastDecision = decision
                it.lastThumb = th
                it.lastStats = statsText
                it.nextAt = tNow + interval * 60_000L
            }
            EventLog.add(ctx, Entry(tNow, c.name, shown.take(300), decision, th, statsText))
            when (decision) {
                "alarm" -> Signals.alarm(ctx, c, reason, fr.first().model)
                "ok" -> Signals.ok(ctx, c)
            }
            summary.append("${c.name}: ${label(decision)}; ")
        }
        val histText = reply.text.trim().ifBlank {
            reply.calls.joinToString("; ") { "${it.first} ${it.second}" }
        }
        if (mem != "off") Hist.push(ctx, key, HistItem(SimpleDateFormat("HH:mm", Locale.US).format(Date()), histText.take(400), refs.joinToString("|")))
        return summary.toString().trim()
    }
}
