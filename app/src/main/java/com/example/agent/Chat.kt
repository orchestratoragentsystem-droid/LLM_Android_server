package com.example.agent

import android.content.Context
import android.os.SystemClock
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Message
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale

/** Â«Ð¡ÑÐ±Ð±Ð¾ÑÐ°, 24 Ð¾ÐºÑÑÐ±ÑÑ 2026 Ð³Ð¾Ð´Ð°, 19:23Â» */
fun nowRu(): String {
    val n = ZonedDateTime.now()
    val months = listOf("ÑÐ½Ð²Ð°ÑÑ", "ÑÐµÐ²ÑÐ°Ð»Ñ", "Ð¼Ð°ÑÑÐ°", "Ð°Ð¿ÑÐµÐ»Ñ", "Ð¼Ð°Ñ", "Ð¸ÑÐ½Ñ", "Ð¸ÑÐ»Ñ",
        "Ð°Ð²Ð³ÑÑÑÐ°", "ÑÐµÐ½ÑÑÐ±ÑÑ", "Ð¾ÐºÑÑÐ±ÑÑ", "Ð½Ð¾ÑÐ±ÑÑ", "Ð´ÐµÐºÐ°Ð±ÑÑ")
    val wd = n.dayOfWeek.getDisplayName(TextStyle.FULL, Locale("ru"))
    return "$wd, ${n.dayOfMonth} ${months[n.monthValue - 1]} ${n.year} Ð³Ð¾Ð´Ð°, " +
        "%02d:%02d".format(n.hour, n.minute)
}

/** Ð§Ð°ÑÑÑ Ð¶Ð¸Ð²Ð¾Ð¹ ÑÐµÐ¿Ð»Ð¸ÐºÐ¸ Ð² Â«ÑÑÑÐ¾Ð¼Â» Ð²Ð¸Ð´Ðµ: Ð½ÑÐ¶Ð½Ð°, ÑÑÐ¾Ð±Ñ Ð¾ÑÐ¿ÑÐ°Ð²Ð¸ÑÑ ÐµÑ Ð¸ Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð¾Ð¹ Ð¼Ð¾Ð´ÐµÐ»Ð¸, Ð¸ ÑÐµÑÐ²ÐµÑÑ. */
class RawPart(val kind: String, val text: String?, val bytes: ByteArray?)   // text | image | audio (WAV)

class Live(val contents: List<Content>, val raw: List<RawPart>) {
    operator fun plus(o: Live) = Live(contents + o.contents, raw + o.raw)

    companion object {
        val EMPTY = Live(emptyList(), emptyList())
        fun text(t: String) = Live(listOf<Content>(Content.Text(t)), listOf(RawPart("text", t, null)))
        fun image(b: ByteArray) = Live(listOf<Content>(Content.ImageBytes(b)), listOf(RawPart("image", null, b)))
        fun audio(wav: ByteArray) = Live(listOf<Content>(Content.AudioBytes(wav)), listOf(RawPart("audio", null, wav)))
    }
}

/** Ð¡Ð¾Ð¾Ð±ÑÐµÐ½Ð¸Ðµ ÑÐ°ÑÐ°. role: user | assistant | event | tool | note. kind: text | voice | photo | video. */
class ChatMsg(
    val id: Long,
    val role: String,
    var text: String,
    val kind: String = "text",
    val images: List<String> = emptyList(),
    val ts: Long = System.currentTimeMillis(),
    var inCtx: Boolean = true,
    var stats: String = "",      // Ð·Ð°Ð¼ÐµÑ Ð²ÑÐµÐ¼ÐµÐ½Ð¸ Ð¿Ð¾Ð´ Ð¾ÑÐ²ÐµÑÐ¾Ð¼
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("role", role).put("text", text).put("kind", kind)
        .put("images", JSONArray(images)).put("ts", ts).put("inCtx", inCtx).put("stats", stats)

    companion object {
        fun fromJson(o: JSONObject): ChatMsg {
            val arr = o.optJSONArray("images")
            val imgs = if (arr == null) emptyList() else List(arr.length()) { arr.getString(it) }
            return ChatMsg(o.getLong("id"), o.getString("role"), o.optString("text"),
                o.optString("kind", "text"), imgs, o.optLong("ts"), o.optBoolean("inCtx", true), o.optString("stats"))
        }
    }
}

/** Ð¥ÑÐ°Ð½Ð¸Ð»Ð¸ÑÐµ ÑÐ°ÑÐ°: ÑÐ¿Ð¸ÑÐ¾Ðº Ð² Ð¿Ð°Ð¼ÑÑÐ¸ + ÑÐ°Ð¹Ð» chat.jsonl + ÐºÐ°ÑÑÐ¸Ð½ÐºÐ¸ Ð² filesDir/chat. */
object ChatStore {
    class Event(val kind: Int, val index: Int)   // 0 Ð´Ð¾Ð±Ð°Ð²Ð»ÐµÐ½Ð¾, 1 Ð¸Ð·Ð¼ÐµÐ½ÐµÐ½Ð¾, 2 Ð¿ÐµÑÐµÑÐ¸ÑÐ¾Ð²Ð°ÑÑ Ð²ÑÑ

    val events = MutableSharedFlow<Event>(extraBufferCapacity = 256)

    private val items = ArrayList<ChatMsg>()
    private var nextId = 1L
    private var dir: File? = null
    private var file: File? = null
    private var loaded = false

    fun init(ctx: Context) {
        synchronized(this) {
            if (loaded) return
            dir = File(ctx.filesDir, "chat").apply { mkdirs() }
            file = File(ctx.filesDir, "chat.jsonl")
            file?.takeIf { it.exists() }?.readLines()?.forEach { l ->
                runCatching { items += ChatMsg.fromJson(JSONObject(l)) }
            }
            nextId = (items.maxOfOrNull { it.id } ?: 0L) + 1
            loaded = true
        }
    }

    fun snapshot(): List<ChatMsg> = synchronized(this) { ArrayList(items) }
    fun newId(): Long = synchronized(this) { nextId++ }
    fun last(): ChatMsg? = synchronized(this) { items.lastOrNull() }

    fun add(m: ChatMsg) {
        val i = synchronized(this) { items += m; items.size - 1 }
        save()
        events.tryEmit(Event(0, i))
    }

    fun changed(m: ChatMsg) {
        val i = synchronized(this) { items.indexOf(m) }
        if (i >= 0) events.tryEmit(Event(1, i))
    }

    fun clear() {
        synchronized(this) { items.clear() }
        dir?.listFiles()?.forEach { it.delete() }
        save()
        events.tryEmit(Event(2, 0))
    }

    fun resetUi() { events.tryEmit(Event(2, 0)) }

    fun saveImage(bytes: ByteArray): String {
        val name = "img_${System.nanoTime()}.jpg"
        File(dir, name).writeBytes(bytes)
        return name
    }

    fun imageFile(name: String) = File(dir, name)

    fun save() {
        synchronized(this) {
            runCatching { file?.writeText(items.joinToString("\n") { it.toJson().toString() }) }
        }
    }
}

/** ÐÐ°Ð¼ÐµÑÑ: ÑÐºÐ¾Ð»ÑÐºÐ¾ Ð·Ð°Ð½ÑÐ»Ð° Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ° Ð·Ð°Ð¿ÑÐ¾ÑÐ° Ð¸ Ð³ÐµÐ½ÐµÑÐ°ÑÐ¸Ñ Ð¾ÑÐ²ÐµÑÐ°. ÐÐ¾ÐºÐ°Ð·ÑÐ²Ð°ÑÑÑÑ Ð¿Ð¾Ð´ Ð¾ÑÐ²ÐµÑÐ¾Ð¼ (Ð¼Ð¾Ð¶Ð½Ð¾ Ð¾ÑÐºÐ»ÑÑÐ¸ÑÑ). */
object Timing {
    private fun s(ms: Long) = String.format(java.util.Locale.US, "%.1f", ms / 1000.0).replace('.', ',')

    /**
     * totalMs â Ð²ÑÑ Ð¾Ñ Ð¾ÑÐ¿ÑÐ°Ð²ÐºÐ¸ Ð´Ð¾ ÐºÐ¾Ð½ÑÐ° Ð¾ÑÐ²ÐµÑÐ°; firstMs â Ð´Ð¾ Ð¿ÐµÑÐ²Ð¾Ð³Ð¾ ÑÐ»Ð¾Ð²Ð° (-1, ÐµÑÐ»Ð¸ Ð½ÐµÐ¸Ð·Ð²ÐµÑÑÐ½Ð¾);
     * queueMs Ð¸ runMs â Ð´Ð°Ð½Ð½ÑÐµ ÑÐµÑÐ²ÐµÑÐ° (-1, ÐµÑÐ»Ð¸ Ð½ÐµÑ); mode â ÐºÐ°Ðº ÑÐµÑÐ²ÐµÑ ÑÐ¾Ð±ÑÐ°Ð» Ð´Ð¸Ð°Ð»Ð¾Ð³.
     */
    fun format(totalMs: Long, firstMs: Long, tokens: Int, queueMs: Long, runMs: Long,
               toolMs: Long, toolCalls: Int, mode: String,
               promptMs: Long = -1L, genMs: Long = 0L, promptN: Int = 0, genN: Int = 0, cacheN: Int = 0): String {
        val p = ArrayList<String>()
        p += "â± ${s(totalMs)} Ñ Ð²ÑÐµÐ³Ð¾"
        if (promptMs >= 0) {
            // llama.cpp ÑÐ¾Ð¾Ð±ÑÐ°ÐµÑ Ð²ÑÐµÐ¼Ñ Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ¸ Ð·Ð°Ð¿ÑÐ¾ÑÐ° Ð¸ Ð³ÐµÐ½ÐµÑÐ°ÑÐ¸Ð¸ ÑÐ¾ÑÐ½Ð¾
            p += "Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ° Ð·Ð°Ð¿ÑÐ¾ÑÐ° ${s(promptMs)} Ñ ($promptN ÑÐ¾Ðº." + (if (cacheN > 0) ", Ð¸Ð· ÐºÑÑÐ° $cacheN" else "") + ")"
            if (genMs > 0 && genN > 0) {
                val rate = String.format(java.util.Locale.US, "%.1f", genN / (genMs / 1000.0)).replace('.', ',')
                p += "Ð³ÐµÐ½ÐµÑÐ°ÑÐ¸Ñ ${s(genMs)} Ñ (â$rate ÑÐ¾Ðº/Ñ, $genN ÑÐ¾Ðº.)"
            }
        } else if (firstMs >= 0) {
            p += "Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ° Ð´Ð¾ Ð¿ÐµÑÐ²Ð¾Ð³Ð¾ ÑÐ»Ð¾Ð²Ð° ${s(firstMs)} Ñ"
            val gen = totalMs - firstMs - toolMs
            if (gen > 100 && tokens > 0) {
                val rate = String.format(java.util.Locale.US, "%.1f", tokens / (gen / 1000.0)).replace('.', ',')
                p += "Ð³ÐµÐ½ÐµÑÐ°ÑÐ¸Ñ ${s(gen)} Ñ (â$rate ÑÐ¾Ðº/Ñ)"
            }
        }
        if (queueMs >= 0) p += "Ð¾ÑÐµÑÐµÐ´Ñ ${s(queueMs)} Ñ"
        if (runMs >= 0) p += "Ð¼Ð¾Ð´ÐµÐ»Ñ ${s(runMs)} Ñ"
        if (toolCalls > 0) p += "Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ: $toolCalls (${s(toolMs)} Ñ)"
        when (mode) {
            "delta" -> p += "Ð´Ð¸Ð°Ð»Ð¾Ð³ Ð¿ÑÐ¾Ð´Ð¾Ð»Ð¶ÐµÐ½"
            "cache" -> p += "ÐºÑÑ Ð´Ð¸Ð°Ð»Ð¾Ð³Ð°"
            "rebuild" -> p += "Ð´Ð¸Ð°Ð»Ð¾Ð³ Ð¿ÐµÑÐµÑÐ¾Ð±ÑÐ°Ð½"
        }
        if (tokens > 0 && promptMs < 0) p += "â$tokens ÑÐ¾Ðº."
        return p.joinToString(" Â· ")
    }
}

/** ÐÑÑÐ±Ð°Ñ Ð¾ÑÐµÐ½ÐºÐ° ÑÐ¾ÐºÐµÐ½Ð¾Ð²: ÑÐ¾ÑÐ½Ð¾Ðµ ÑÐ¸ÑÐ»Ð¾ Ð·Ð°Ð²Ð¸ÑÐ¸Ñ Ð¾Ñ ÑÐ¾ÐºÐµÐ½Ð¸Ð·Ð°ÑÐ¾ÑÐ° Ð¸ ÑÐ±Ð¾ÑÐºÐ¸ Ð¼Ð¾Ð´ÐµÐ»Ð¸. */
object Tokens {
    private val CTX_ROLES = setOf("user", "assistant", "event")

    /** ÐÑÐ¾Ð¼Ð¿Ñ + Ð¾Ð¿Ð¸ÑÐ°Ð½Ð¸Ñ Ð²ÑÐµÑ Ð²ÐºÐ»ÑÑÑÐ½Ð½ÑÑ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÐ¾Ð². */
    fun overhead(ctx: Context): Int =
        Settings.effectivePrompt(ctx).length / 3 +
            ToolRegistry.enabled(ctx).sumOf { (it.description.length + it.params.toString().length) / 3 + 10 }

    fun of(ctx: Context, m: ChatMsg): Int {
        if (m.role !in CTX_ROLES) return 0
        return m.text.length / 3 + 6 + m.images.size * Settings.tokImage(ctx)
    }

    fun usage(ctx: Context): Int =
        overhead(ctx) + ChatStore.snapshot().filter { it.inCtx }.sumOf { of(ctx, it) }
}

/** Ð¡ÑÑÐ°ÑÐµÐ³Ð¸Ð¸ ÑÐ¶Ð°ÑÐ¸Ñ ÐºÐ¾Ð½ÑÐµÐºÑÑÐ°: Â«startÂ» ÑÐ±Ð¸ÑÐ°ÐµÑ ÑÐ°Ð¼Ð¾Ðµ ÑÑÐ°ÑÐ¾Ðµ, Â«middleÂ» Ð´ÐµÑÐ¶Ð¸Ñ Ð¿ÐµÑÐ²ÑÐµ K Ð¸ Ð¿Ð¾ÑÐ»ÐµÐ´Ð½Ð¸Ðµ. */
object Trimmer {
    private val CTX_ROLES = setOf("user", "assistant", "event")

    fun trim(ctx: Context, user: ChatMsg, extra: Int, factor: Double): Int {
        val budget = (Settings.ctxBudget(ctx) * factor).toInt()
        val live = ChatStore.snapshot().filter { it !== user && it.inCtx && it.role in CTX_ROLES }
        var total = Tokens.overhead(ctx) + extra + Tokens.of(ctx, user) + live.sumOf { Tokens.of(ctx, it) }
        if (total <= budget) return 0

        val keep = if (Settings.ctxStrategy(ctx) == "middle") Settings.keepFirst(ctx) else 0
        val protectLast = if (factor < 1.0) 0 else 2
        val removable = live.drop(keep).dropLast(protectLast)
        var removed = 0
        for (m in removable) {
            if (total <= budget) break
            m.inCtx = false
            total -= Tokens.of(ctx, m)
            removed++
        }
        if (removed > 0) {
            val where = if (keep > 0) "ÑÐµÑÐµÐ´Ð¸Ð½Ð°" else "Ð½Ð°ÑÐ°Ð»Ð¾"
            Chat.note("ð§¹ ÐÐ¾Ð½ÑÐµÐºÑÑ ÑÐ¶Ð°Ñ: ÑÐ±ÑÐ°Ð½Ð¾ ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ð¹ â $removed ($where)")
        }
        return removed
    }
}

object Chat {
    private val genMutex = Mutex()
    val busy = MutableStateFlow(false)
    val usage = MutableStateFlow(0)

    fun note(text: String) {
        ChatStore.add(ChatMsg(ChatStore.newId(), "note", text, inCtx = false))
    }

    fun voiceLive(
        pcm: ByteArray,
        hint: String = "Ð¡ÐµÐ¹ÑÐ°Ñ ${nowRu()}. ÐÑÐ²ÐµÑÑ Ð½Ð° ÑÐ¾, ÑÑÐ¾ ÑÐºÐ°Ð·Ð°Ð» Ð¿Ð¾Ð»ÑÐ·Ð¾Ð²Ð°ÑÐµÐ»Ñ.",
        media: Live? = null,
    ): Live {
        var l = Live.audio(Wav.wrap(pcm))
        if (media != null) l = l + media
        return l + Live.text(hint)
    }

    /**
     * ÐÐ´Ð¸Ð½ÑÐ¹ ÑÐ°Ñ: ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ðµ Ð¿Ð¾Ð»ÑÐ·Ð¾Ð²Ð°ÑÐµÐ»Ñ Ð¿Ð¾Ð¿Ð°Ð´Ð°ÐµÑ Ð² Ð¸ÑÑÐ¾ÑÐ¸Ñ, ÐºÐ¾Ð½ÑÐµÐºÑÑ Ð¿ÑÐ¸ Ð½ÐµÐ¾Ð±ÑÐ¾Ð´Ð¸Ð¼Ð¾ÑÑÐ¸ ÑÐ¶Ð¸Ð¼Ð°ÐµÑÑÑ,
     * Ð¾ÑÐ²ÐµÑ ÑÑÑÐ¸Ð¼Ð¸ÑÑÑ Ð¸ ÑÐ¾Ð¶Ðµ Ð¿Ð¸ÑÐµÑÑÑ Ð² Ð¸ÑÑÐ¾ÑÐ¸Ñ. Ð Ð°Ð±Ð¾ÑÐ°ÐµÑ Ð¸ ÑÐ¾ Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð¾Ð¹ Ð¼Ð¾Ð´ÐµÐ»ÑÑ, Ð¸ Ñ ÑÐµÑÐ²ÐµÑÐ¾Ð¼
     * (ÐÐ°ÑÑÑÐ¾Ð¹ÐºÐ¸ â ÐÐ¾Ð´ÐµÐ»Ñ Ð¸ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ). live â ÑÐ¾, ÑÑÐ¾ ÑÐµÐ°Ð»ÑÐ½Ð¾ ÑÐ¹Ð´ÑÑ Ð² Ð¼Ð¾Ð´ÐµÐ»Ñ (Ð½Ð°Ð¿ÑÐ¸Ð¼ÐµÑ, Ð·Ð²ÑÐº),
     * Ð° user â ÑÐ¾, ÑÑÐ¾ Ð²Ð¸Ð´Ð¸Ñ ÑÐ°Ñ (ÑÐ°ÑÑÐ¸ÑÑÐ¾Ð²ÐºÐ°).
     */
    fun ask(ctx: Context, user: ChatMsg, live: Live, extraTokens: Int = 0): Flow<String> = flow {
        val app = ctx.applicationContext
        val pin = pinnedLive(app, user)
        ChatStore.add(user)
        genMutex.withLock {
            busy.value = true
            try {
                if (Settings.remote(app)) askRemote(app, user, live, pin, extraTokens, this@flow)
                else askLocal(app, user, live, pin, extraTokens, this@flow)
            } finally {
                ChatStore.save()
                busy.value = false
                usage.value = Tokens.usage(app)
            }
        }
    }.flowOn(Dispatchers.IO)

    // ---------- Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð°Ñ Ð¼Ð¾Ð´ÐµÐ»Ñ ----------

    private suspend fun askLocal(
        app: Context, user: ChatMsg, live: Live, pin: Live, extraTokens: Int, out: FlowCollector<String>,
    ) {
        val host = AgentRuntime.host(app)
        val produced = ArrayList<ChatMsg>()
        val t0 = SystemClock.elapsedRealtime()
        var firstAt = -1L
        var attempt = 0
        var factor = 1.0
        while (true) {
            // Ð¿ÑÐ¸ Ð¿Ð¾Ð²ÑÐ¾ÑÐµ Ð¿Ð¾ÑÐ»Ðµ Ð¾ÑÐ¸Ð±ÐºÐ¸ Ð½Ð°Ð¿Ð¾Ð¼Ð¸Ð½Ð°Ð½Ð¸Ðµ Ð¾ ÐºÐ°ÑÑÐ¸Ð½ÐºÐµ Ð½Ðµ Ð¿ÑÐ¸ÐºÐ»Ð°Ð´ÑÐ²Ð°ÐµÐ¼
            val usePin = attempt == 0 && pin.contents.isNotEmpty()
            val parts = if (usePin) pin.contents + live.contents else live.contents
            val liveC = Contents.of(*parts.toTypedArray())
            val extra = extraTokens +
                if (usePin) pin.raw.count { it.kind == "image" } * Settings.tokImage(app) else 0

            val removed = Trimmer.trim(app, user, extra, factor)
            if (removed > 0) ChatStore.resetUi()

            val hist = ChatStore.snapshot().filter {
                it !== user && it.inCtx && (it.role == "user" || it.role == "assistant" || it.role == "event")
            }
            val ids = hist.map { it.id }
            val conv = host.conversationFor(ids) { buildInitial(hist) }

            var cur: ChatMsg? = null
            var emitted = false
            try {
                conv.sendMessageAsync(liveC).collect { m ->
                    val chunk0 = m.toString()
                    if (chunk0.isEmpty()) return@collect
                    // Ð¿ÑÐ¾Ð±ÐµÐ»Ñ Ð¸ Ð¿ÐµÑÐµÐ²Ð¾Ð´Ñ ÑÑÑÐ¾Ðº Ð² Ð½Ð°ÑÐ°Ð»Ðµ Ð¾ÑÐ²ÐµÑÐ° Ð¿ÑÐ¾Ð¿ÑÑÐºÐ°ÐµÐ¼: Ð¸Ð½Ð°ÑÐµ ÑÐ¾Ð¶Ð´Ð°ÑÑÑÑ Ð¿ÑÑÑÑÐµ Ð¿ÑÐ·ÑÑÐ¸
                    val chunk = if (cur == null || ChatStore.last() !== cur) chunk0.trimStart() else chunk0
                    if (chunk.isEmpty()) return@collect
                    emitted = true
                    if (firstAt < 0) firstAt = SystemClock.elapsedRealtime()
                    val c = cur?.takeIf { ChatStore.last() === it }
                        ?: ChatMsg(ChatStore.newId(), "assistant", "").also {
                            produced += it
                            ChatStore.add(it)
                        }
                    cur = c
                    c.text += chunk
                    ChatStore.changed(c)
                    out.emit(chunk)
                }
                host.setLive(ids + user.id + produced.map { it.id })
                val total = SystemClock.elapsedRealtime() - t0
                val st = Timing.format(total, if (firstAt >= 0) firstAt - t0 else -1L,
                    produced.sumOf { it.text.length } / 3, -1L, -1L, 0L, 0, "")
                produced.lastOrNull()?.let { it.stats = st; ChatStore.changed(it) }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                host.dropConversation()
                if (emitted || attempt++ >= 1) {
                    val msg = e.message ?: e.toString()
                    val tip = if (msg.contains("embedding buffer") || msg.contains("state entries"))
                        "\nÐ¡Ð¾Ð¾Ð±ÑÐµÐ½Ð¸Ðµ (ÐºÐ°ÑÑÐ¸Ð½ÐºÐ¸, Ð·Ð²ÑÐº) Ð½Ðµ Ð¿Ð¾Ð¼ÐµÑÐ°ÐµÑÑÑ Ð² Ð¾ÐºÐ½Ð¾ Ð¼Ð¾Ð´ÐµÐ»Ð¸: ÑÐ¼ÐµÐ½ÑÑÐ¸ÑÐµ ÐºÐ°ÑÑÐ¸Ð½ÐºÐ¸, " +
                            "ÑÐ²ÐµÐ»Ð¸ÑÑÑÐµ Ð¾ÐºÐ½Ð¾ Ð² Ð½Ð°ÑÑÑÐ¾Ð¹ÐºÐ°Ñ (ÐÐ¾Ð½ÑÐµÐºÑÑ ÑÐ°ÑÐ°) Ð¸Ð»Ð¸ Ð¾ÑÐ¸ÑÑÐ¸ÑÐµ ÑÐ°Ñ."
                    else ""
                    note("â  ÐÑÐ¸Ð±ÐºÐ° Ð¼Ð¾Ð´ÐµÐ»Ð¸: $msg$tip")
                    throw e
                }
                factor *= 0.5    // Ð²ÐµÑÐ¾ÑÑÐ½Ð¾ Ð¿ÐµÑÐµÐ¿Ð¾Ð»Ð½ÐµÐ½ ÐºÐ¾Ð½ÑÐµÐºÑÑ: ÑÐ¶Ð¸Ð¼Ð°ÐµÐ¼ ÑÐ¸Ð»ÑÐ½ÐµÐµ Ð¸ Ð¿ÑÐ¾Ð±ÑÐµÐ¼ ÐµÑÑ ÑÐ°Ð·
            }
        }
    }

    // ---------- ÑÐµÑÐ²ÐµÑ ----------

    /**
     * ÐÐ°Ð¿ÑÐ¾Ñ Ðº ÑÐµÑÐ²ÐµÑÑ Ð¼Ð¾Ð´ÐµÐ»Ð¸. ÐÑÐ»Ð¸ Ñ Ð¼Ð¾Ð´ÐµÐ»Ð¸ ÐµÑÑÑ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ, ÑÐµÑÐ²ÐµÑ Ð¾ÑÐ²ÐµÑÐ°ÐµÑ ÑÐµÐ»Ð¸ÐºÐ¾Ð¼ Ð¸ Ð¼Ð¾Ð¶ÐµÑ Ð²ÐµÑÐ½ÑÑÑ
     * tool_calls: Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ Ð²ÑÐ¿Ð¾Ð»Ð½ÑÐµÑ Ð¸Ñ (Ñ Ð¿Ð¾Ð´ÑÐ²ÐµÑÐ¶Ð´ÐµÐ½Ð¸ÑÐ¼Ð¸) Ð¸ Ð¿ÑÐ¸ÑÑÐ»Ð°ÐµÑ ÑÐµÐ·ÑÐ»ÑÑÐ°ÑÑ ÑÐ»ÐµÐ´ÑÑÑÐ¸Ð¼ Ð·Ð°Ð¿ÑÐ¾ÑÐ¾Ð¼.
     */
    private suspend fun askRemote(
        app: Context, user: ChatMsg, live: Live, pin: Live, extraTokens: Int, out: FlowCollector<String>,
    ) {
        val produced = ArrayList<ChatMsg>()
        var cur: ChatMsg? = null
        val t0 = SystemClock.elapsedRealtime()
        var firstAt = -1L
        var toolMs = 0L
        var toolCalls = 0
        var srvQueue = 0L
        var srvRun = 0L
        var haveSrv = false
        var srvMode = ""
        var haveLl = false          // Ð¾ÑÐ²ÐµÑ llama.cpp: Ñ Ð½ÐµÐ³Ð¾ ÑÐµÑÑÐ½ÑÐµ Ð·Ð°Ð¼ÐµÑÑ Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ¸ Ð¸ Ð³ÐµÐ½ÐµÑÐ°ÑÐ¸Ð¸
        var llPromptMs = 0L
        var llGenMs = 0L
        var llPromptN = 0
        var llGenN = 0
        var llCache = 0

        fun timedTool(call: RCall, tools: List<AgentTool>): JSONObject {
            val ts = SystemClock.elapsedRealtime()
            val r = runTool(call, tools)
            toolMs += SystemClock.elapsedRealtime() - ts
            toolCalls++
            return r
        }

        fun stamp() {
            val total = SystemClock.elapsedRealtime() - t0
            val st = Timing.format(total, if (firstAt >= 0) firstAt - t0 else -1L,
                produced.sumOf { it.text.length } / 3,
                if (haveSrv) srvQueue else -1L, if (haveSrv) srvRun else -1L, toolMs, toolCalls, srvMode,
                if (haveLl) llPromptMs else -1L, llGenMs, llPromptN, llGenN, llCache)
            produced.lastOrNull()?.let { it.stats = st; ChatStore.changed(it) }
        }

        suspend fun deliver(chunk0: String) {
            val chunk = if (cur == null || ChatStore.last() !== cur) chunk0.trimStart() else chunk0
            if (chunk.isEmpty()) return
            val c = cur?.takeIf { ChatStore.last() === it }
                ?: ChatMsg(ChatStore.newId(), "assistant", "").also { produced += it; ChatStore.add(it) }
            cur = c
            c.text += chunk
            ChatStore.changed(c)
            out.emit(chunk)
        }

        var attempt = 0
        var factor = 1.0
        while (true) {
            val usePin = attempt == 0 && pin.raw.isNotEmpty()
            val liveAll = if (usePin) pin + live else live
            val extra = extraTokens +
                if (usePin) pin.raw.count { it.kind == "image" } * Settings.tokImage(app) else 0
            if (Trimmer.trim(app, user, extra, factor) > 0) ChatStore.resetUi()

            val hist = ChatStore.snapshot().filter {
                it !== user && it.inCtx && (it.role == "user" || it.role == "assistant" || it.role == "event")
            }
            val ids = hist.map { it.id }
            val tools = ToolRegistry.enabled(app)
            val toolsJson = Remote.toolsJson(tools)
            val sig = Remote.sigOf(Settings.effectivePrompt(app), toolsJson.toString())

            // Ð ÐµÐ¶Ð¸Ð¼ ÑÐµÑÑÐ¸Ð¸: ÐµÑÐ»Ð¸ ÑÐµÑÐ²ÐµÑ ÑÐ¶Ðµ Ð´ÐµÑÐ¶Ð¸Ñ ÑÑÐ¾Ñ ÑÑÐ¾Ñ Ð´Ð¸Ð°Ð»Ð¾Ð³, ÑÐ»ÑÐ¼ ÑÐ¾Ð»ÑÐºÐ¾ Ð½Ð¾Ð²Ð¾Ðµ ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ðµ, Ð° Ð½Ðµ Ð²ÑÑ Ð¸ÑÑÐ¾ÑÐ¸Ñ.
            val useSession = Remote.sessionOk
            val sessionId = Remote.sessionId(app)
            val delta = useSession && Remote.seq > 0 && Remote.sig == sig && Remote.liveIds == ids
            var mode = if (delta) "delta" else "full"
            var seq = if (delta) Remote.seq else 0
            // Ð¡ÐµÑÐ²ÐµÑ Ð±ÐµÐ· Ð¿Ð¾Ð´Ð´ÐµÑÐ¶ÐºÐ¸ Ð·Ð²ÑÐºÐ° (llama.cpp Ð±ÐµÐ· Ð°ÑÐ´Ð¸Ð¾-Ð¿ÑÐ¾ÐµÐºÑÐ¾ÑÐ°): Ð²Ð¼ÐµÑÑÐ¾ Ð·Ð²ÑÐºÐ° Ð¾ÑÐ¿ÑÐ°Ð²Ð»ÑÐµÐ¼ ÑÐ°ÑÑÐ¸ÑÑÐ¾Ð²ÐºÑ
            val raw = if (!Remote.audioOk && liveAll.raw.any { it.kind == "audio" })
                liveAll.raw.filter { it.kind != "audio" } + RawPart("text", "ÐÐ¾Ð»ÑÐ·Ð¾Ð²Ð°ÑÐµÐ»Ñ ÑÐºÐ°Ð·Ð°Ð» Ð³Ð¾Ð»Ð¾ÑÐ¾Ð¼: Â«${user.text}Â»", null)
            else liveAll.raw
            var msgs: JSONArray =
                if (delta) Remote.deltaMessages(raw) else Remote.messages(app, hist, raw)
            var rounds = 0
            try {
                while (true) {
                    val stream = tools.isEmpty()
                    val sess = if (useSession) Sess(sessionId, mode, seq, sig) else null
                    val res = Remote.post(app, Remote.body(app, msgs, toolsJson, stream), stream, sess) {
                        if (firstAt < 0) firstAt = SystemClock.elapsedRealtime()
                        deliver(it)
                    }
                    res.timings?.let {
                        if (it.has("prompt_ms")) {
                            haveLl = true
                            llPromptMs += it.optDouble("prompt_ms", 0.0).toLong()
                            llGenMs += it.optDouble("predicted_ms", 0.0).toLong()
                            llPromptN += it.optInt("prompt_n")
                            llGenN += it.optInt("predicted_n")
                            llCache += it.optInt("cache_n")
                        } else {
                            haveSrv = true
                            srvQueue += it.optLong("queue_ms")
                            srvRun += it.optLong("run_ms")
                            srvMode = it.optString("mode")
                        }
                    }
                    if (useSession) seq = (if (mode == "delta") seq else 0) + 1
                    if (!stream && res.text.isNotBlank()) deliver(res.text)
                    if (res.calls.isEmpty()) {
                        stamp()
                        if (useSession) {
                            Remote.seq = seq
                            Remote.sig = sig
                            Remote.liveIds = ids + user.id + produced.map { it.id }
                        }
                        return
                    }
                    if (++rounds > 8) {
                        Remote.liveIds = null
                        note("â  Ð¡Ð»Ð¸ÑÐºÐ¾Ð¼ Ð¼Ð½Ð¾Ð³Ð¾ Ð²ÑÐ·Ð¾Ð²Ð¾Ð² Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÐ¾Ð² Ð¿Ð¾Ð´ÑÑÐ´, Ð¾ÑÑÐ°Ð½Ð¾Ð²Ð¸Ð»ÑÑ")
                        return
                    }
                    if (useSession) {
                        // ÑÐµÑÐ²ÐµÑ Ð¿Ð¾Ð¼Ð½Ð¸Ñ Ð²ÑÐ·Ð¾Ð², ÐµÐ¼Ñ Ð½ÑÐ¶Ð½Ñ ÑÐ¾Ð»ÑÐºÐ¾ ÑÐµÐ·ÑÐ»ÑÑÐ°ÑÑ
                        val results = JSONArray()
                        for (call in res.calls) results.put(timedTool(call, tools))
                        msgs = results
                        mode = "delta"
                    } else {
                        msgs.put(Remote.assistantCalls(res))
                        for (call in res.calls) msgs.put(timedTool(call, tools))
                    }
                }
            } catch (e: RemoteError) {
                Remote.liveIds = null
                // ÑÐµÑÐ²ÐµÑ Ð¿Ð¾ÑÐµÑÑÐ» Ð´Ð¸Ð°Ð»Ð¾Ð³ Ð´Ð¾ Ð½Ð°ÑÐ°Ð»Ð° Ð¾ÑÐ²ÐµÑÐ°: Ð¿Ð¾Ð²ÑÐ¾ÑÑÐµÐ¼ Ñ Ð¿Ð¾Ð»Ð½Ð¾Ð¹ Ð¸ÑÑÐ¾ÑÐ¸ÐµÐ¹
                if (e.code == 409 && useSession && rounds == 0) continue
                if ((e.message ?: "").contains("context_length_exceeded") && attempt++ < 2) {
                    factor *= 0.5
                    continue
                }
                if (e.code == 401) note("ð Ð¡ÐµÑÐ²ÐµÑ Ð½Ðµ Ð¿ÑÐ¸Ð½ÑÐ» ÐºÐ»ÑÑ. ÐÐ¿Ð¸ÑÐ¸ÑÐµ ÐºÐ»ÑÑ ÐºÐ»Ð¸ÐµÐ½ÑÐ° Ñ ÑÐºÑÐ°Ð½Ð° ÑÐµÑÐ²ÐµÑÐ°: " +
                    "ÐÐ°ÑÑÑÐ¾Ð¹ÐºÐ¸ â ÐÐ¾Ð´ÐµÐ»Ñ Ð¸ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ â ÐÐ»ÑÑ ÐºÐ»Ð¸ÐµÐ½ÑÐ°.")
                else note("â  Ð¡ÐµÑÐ²ÐµÑ: ${e.message}")
                throw e
            } catch (e: java.io.IOException) {
                Remote.liveIds = null
                note("â  ÐÐµÑ ÑÐ²ÑÐ·Ð¸ Ñ ÑÐµÑÐ²ÐµÑÐ¾Ð¼: ${e.message}")
                throw e
            }
        }
    }

    /** ÐÑÐ¿Ð¾Ð»Ð½ÑÐµÑ Ð²ÑÐ·Ð¾Ð² Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÐ° (Ñ Ð¿Ð¾Ð´ÑÐ²ÐµÑÐ¶Ð´ÐµÐ½Ð¸ÐµÐ¼ Ð´Ð»Ñ Ð¾Ð¿Ð°ÑÐ½ÑÑ) Ð¸ Ð²Ð¾Ð·Ð²ÑÐ°ÑÐ°ÐµÑ ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ðµ role=tool. */
    private fun runTool(call: RCall, tools: List<AgentTool>): JSONObject {
        val t = tools.firstOrNull { it.name == call.name }
        val result = if (t == null) Tools.err("Ð½ÐµÐ¸Ð·Ð²ÐµÑÑÐ½ÑÐ¹ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½Ñ: ${call.name}") else t.execute(call.args)
        return JSONObject().put("role", "tool").put("tool_call_id", call.id).put("content", result)
    }

    // ---------- Ð¾Ð±ÑÐµÐµ ----------

    /** ÐÐ¾ÑÐ»ÐµÐ´Ð½ÑÑ ÐºÐ°ÑÑÐ¸Ð½ÐºÐ°/Ð²Ð¸Ð´ÐµÐ¾ Ð¸Ð· ÐºÐ¾Ð½ÑÐµÐºÑÑÐ°: Ð¿ÑÐ¸ÐºÐ»Ð°Ð´ÑÐ²Ð°ÐµÐ¼ Ð·Ð°Ð½Ð¾Ð²Ð¾ (ÑÐ¼ÐµÐ½ÑÑÐµÐ½Ð½Ð¾Ð¹) Ðº ÑÐ»ÐµÐ´ÑÑÑÐ¸Ð¼ ÑÐµÐ¿Ð»Ð¸ÐºÐ°Ð¼. */
    private fun pinnedLive(ctx: Context, user: ChatMsg): Live {
        val turns = Settings.pinTurns(ctx)
        if (turns <= 0 || user.images.isNotEmpty()) return Live.EMPTY
        val msgs = ChatStore.snapshot().filter {
            it !== user && it.inCtx && (it.role == "user" || it.role == "assistant" || it.role == "event")
        }
        val idx = msgs.indexOfLast { it.role == "user" && it.images.isNotEmpty() }
        if (idx < 0) return Live.EMPTY
        if (msgs.drop(idx + 1).count { it.role == "user" } >= turns) return Live.EMPTY
        val m = msgs[idx]
        var l = Live.text("(ÐÐ°Ð¿Ð¾Ð¼Ð¸Ð½Ð°Ð½Ð¸Ðµ: ÑÑÐ¾ ${if (m.kind == "video") "ÐºÐ°Ð´ÑÑ Ð²Ð¸Ð´ÐµÐ¾" else "Ð¸Ð·Ð¾Ð±ÑÐ°Ð¶ÐµÐ½Ð¸Ðµ"} " +
            "Ð¸Ð· Ð¿ÑÐµÐ´ÑÐ´ÑÑÐµÐ³Ð¾ ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ñ, Ð²Ð¾Ð¿ÑÐ¾Ñ Ð¼Ð¾Ð¶ÐµÑ Ð¾ÑÐ½Ð¾ÑÐ¸ÑÑÑÑ Ð¾ Ð½ÐµÐ¼Ñ.)")
        for (img in m.images.take(3)) {
            val f = ChatStore.imageFile(img)
            if (f.exists()) l = l + Live.image(MediaUtil.downscale(f.readBytes(), 384))
        }
        return l
    }

    /** ÐÑÑÐ¾ÑÐ¸Ñ -> ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ñ Ð´Ð»Ñ Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð¾Ð¹ Ð¼Ð¾Ð´ÐµÐ»Ð¸. Ð Ð¾Ð»Ð¸ ÑÐµÑÐµÐ´ÑÑÑÑÑ user/model, ÑÐ²Ð¾ÑÑ Ð²ÑÐµÐ³Ð´Ð° model. */
    private fun buildInitial(hist: List<ChatMsg>): List<Message> {
        val out = ArrayList<Message>()
        val up = ArrayList<Content>()
        val mt = StringBuilder()
        var mode = 0   // 0 Ð¿Ð¾ÐºÐ° Ð½ÐµÑ, 1 Ð½Ð°Ð±Ð¸ÑÐ°ÐµÐ¼ user, 2 Ð½Ð°Ð±Ð¸ÑÐ°ÐµÐ¼ model

        fun closeUser() {
            if (up.isNotEmpty()) out += Message.user(Contents.of(*up.toTypedArray()))
            up.clear()
        }
        fun closeModel() {
            if (mt.isNotBlank()) out += Message.model(mt.toString().trim())
            mt.setLength(0)
        }

        for (m in hist) {
            if (m.role == "assistant") {
                if (mode == 1) { closeUser(); mode = 2 }
                if (mode == 2) {
                    if (mt.isNotEmpty()) mt.append("\n")
                    mt.append(m.text)
                }
            } else {
                if (mode == 2) { closeModel(); mode = 1 }
                if (mode == 0) mode = 1
                if (m.kind == "video") up += Content.Text("ÐÐ°Ð´ÑÑ Ð²Ð¸Ð´ÐµÐ¾ Ð¿Ð¾ Ð¿Ð¾ÑÑÐ´ÐºÑ:")
                for (img in m.images) {
                    val f = ChatStore.imageFile(img)
                    if (f.exists()) up += Content.ImageBytes(f.readBytes())
                }
                val prefix = when {
                    m.role == "event" -> "[Ð¡Ð¾Ð±ÑÑÐ¸Ðµ] "
                    m.kind == "voice" -> "[ÐÐ¾Ð»Ð¾Ñ] "
                    else -> ""
                }
                val t = prefix + m.text
                if (t.isNotBlank()) up += Content.Text(t)
            }
        }
        if (mode == 2) closeModel()   // Ð½ÐµÐ·Ð°Ð²ÐµÑÑÑÐ½Ð½ÑÑ ÑÐµÐ¿Ð»Ð¸ÐºÑ Ð¿Ð¾Ð»ÑÐ·Ð¾Ð²Ð°ÑÐµÐ»Ñ Ð² ÐºÐ¾Ð½ÑÐµ Ð¿ÑÐ¾Ð¿ÑÑÐºÐ°ÐµÐ¼
        return out
    }
}
