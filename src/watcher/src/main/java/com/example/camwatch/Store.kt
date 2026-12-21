package com.example.camwatch

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Камера и её задание. Один промпт на камеру, меняется на лету. */
class Camera(val id: String) {
    var name = ""
    var url = ""
    var kind = "auto"          // auto | jpeg | mjpeg | hls
    var prompt = ""
    var alarmOn = "yes"        // yes — тревога при ответе ДА, no — при НЕТ, never — не сигналить
    var intervalMin = 10
    var frames = 1
    var gapSec = 3
    var group = ""             // камеры одной группы уходят на сервер одним запросом
    var signals = true
    var enabled = true
    var memMode = "off"        // память: off — каждый запрос с чистого листа, answers — прошлые ответы, frames — ответы и кадры
    var ctxN = 3               // сколько прошлых проверок помнить (если память включена)
    var nextAt = 0L
    var lastAnswer = ""
    var lastAt = 0L
    var lastDecision = ""      // alarm | ok | unclear | error
    var lastThumb = ""
    var lastStats = ""         // замер времени последней проверки

    fun groupKey() = if (group.isBlank()) id else "g:" + group.trim().lowercase()

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("name", name).put("url", url).put("kind", kind).put("prompt", prompt)
        .put("alarmOn", alarmOn).put("intervalMin", intervalMin).put("frames", frames).put("gapSec", gapSec)
        .put("group", group).put("signals", signals).put("enabled", enabled).put("ctxN", ctxN)
        .put("memMode", memMode).put("nextAt", nextAt).put("lastAnswer", lastAnswer)
        .put("lastAt", lastAt).put("lastDecision", lastDecision).put("lastThumb", lastThumb).put("lastStats", lastStats)

    companion object {
        fun fromJson(o: JSONObject) = Camera(o.getString("id")).apply {
            name = o.optString("name"); url = o.optString("url"); kind = o.optString("kind", "auto")
            prompt = o.optString("prompt"); alarmOn = o.optString("alarmOn", "yes")
            intervalMin = o.optInt("intervalMin", 10); frames = o.optInt("frames", 1); gapSec = o.optInt("gapSec", 3)
            group = o.optString("group"); signals = o.optBoolean("signals", true); enabled = o.optBoolean("enabled", true)
            ctxN = o.optInt("ctxN", 3); memMode = o.optString("memMode", "off"); nextAt = o.optLong("nextAt")
            lastAnswer = o.optString("lastAnswer"); lastAt = o.optLong("lastAt")
            lastDecision = o.optString("lastDecision"); lastThumb = o.optString("lastThumb"); lastStats = o.optString("lastStats")
        }
    }
}

object Cams {
    private const val KEY = "cams"

    @Synchronized fun all(ctx: Context): List<Camera> = try {
        val a = JSONArray(Prefs.str(ctx, KEY, "[]"))
        (0 until a.length()).map { Camera.fromJson(a.getJSONObject(it)) }
    } catch (_: Throwable) {
        emptyList()
    }

    @Synchronized fun save(ctx: Context, list: List<Camera>) {
        val a = JSONArray()
        list.forEach { a.put(it.toJson()) }
        Prefs.put(ctx, KEY, a.toString())
    }

    @Synchronized fun upsert(ctx: Context, c: Camera) {
        val l = all(ctx).toMutableList()
        val i = l.indexOfFirst { it.id == c.id }
        if (i >= 0) l[i] = c else l += c
        save(ctx, l)
    }

    @Synchronized fun remove(ctx: Context, id: String) = save(ctx, all(ctx).filter { it.id != id })

    /** Меняет поля камеры по её id, не затирая то, что тем временем обновил сервис. */
    @Synchronized fun update(ctx: Context, id: String, block: (Camera) -> Unit) {
        val l = all(ctx)
        l.firstOrNull { it.id == id }?.let { block(it); save(ctx, l) }
    }

    fun newId() = "c" + java.lang.Long.toString(System.currentTimeMillis(), 36)
}

class Entry(val ts: Long, val cam: String, val answer: String, val decision: String, val thumb: String, val stats: String = "")

/** Журнал проверок. */
object EventLog {
    private fun file(ctx: Context) = File(ctx.filesDir, "events.jsonl")

    @Synchronized fun add(ctx: Context, e: Entry) {
        val f = file(ctx)
        f.appendText(JSONObject().put("ts", e.ts).put("cam", e.cam).put("a", e.answer)
            .put("d", e.decision).put("th", e.thumb).put("st", e.stats).toString() + "\n")
        val lines = f.readLines()
        if (lines.size > 200) f.writeText(lines.takeLast(150).joinToString("\n") + "\n")
    }

    @Synchronized fun clear(ctx: Context) {
        file(ctx).delete()
    }

    @Synchronized fun last(ctx: Context, n: Int): List<Entry> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return f.readLines().takeLast(n).reversed().mapNotNull {
            try {
                val o = JSONObject(it)
                Entry(o.getLong("ts"), o.optString("cam"), o.optString("a"), o.optString("d"), o.optString("th"), o.optString("st"))
            } catch (_: Throwable) {
                null
            }
        }
    }
}

/** Сохранённые кадры для журнала и уведомлений (держим последние ~120). */
object Thumbs {
    private fun dir(ctx: Context) = File(ctx.filesDir, "thumbs").apply { mkdirs() }

    fun save(ctx: Context, jpeg: ByteArray): String {
        val name = "t${System.nanoTime()}.jpg"
        File(dir(ctx), name).writeBytes(jpeg)
        val fs = dir(ctx).listFiles()
        if (fs != null && fs.size > 150) fs.sortedBy { it.lastModified() }.take(fs.size - 120).forEach { it.delete() }
        return name
    }

    fun file(ctx: Context, name: String) = File(dir(ctx), name)
}

class HistItem(val t: String, val a: String, val th: String)

/** Память «авто-чата» по камере или группе: последние отправки. */
object Hist {
    private fun key(k: String) = "hist_$k"

    private fun load(ctx: Context, k: String): List<HistItem> = try {
        val a = JSONArray(Prefs.str(ctx, key(k), "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            HistItem(o.optString("t"), o.optString("a"), o.optString("th"))
        }
    } catch (_: Throwable) {
        emptyList()
    }

    @Synchronized fun last(ctx: Context, k: String, n: Int): List<HistItem> =
        if (n <= 0) emptyList() else load(ctx, k).takeLast(n)

    @Synchronized fun clear(ctx: Context, k: String) {
        Prefs.put(ctx, key(k), "[]")
    }

    @Synchronized fun push(ctx: Context, k: String, item: HistItem) {
        val a = JSONArray()
        (load(ctx, k) + item).takeLast(30).forEach {
            a.put(JSONObject().put("t", it.t).put("a", it.a).put("th", it.th))
        }
        Prefs.put(ctx, key(k), a.toString())
    }
}
