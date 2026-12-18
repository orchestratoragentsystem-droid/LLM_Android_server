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

/** «Суббота, 24 октября 2026 года, 19:23» */
fun nowRu(): String {
    val n = ZonedDateTime.now()
    val months = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля",
        "августа", "сентября", "октября", "ноября", "декабря")
    val wd = n.dayOfWeek.getDisplayName(TextStyle.FULL, Locale("ru"))
    return "$wd, ${n.dayOfMonth} ${months[n.monthValue - 1]} ${n.year} года, " +
        "%02d:%02d".format(n.hour, n.minute)
}

/** Часть живой реплики в «сыром» виде: нужна, чтобы отправить её и встроенной модели, и серверу. */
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

/** Сообщение чата. role: user | assistant | event | tool | note. kind: text | voice | photo | video. */
class ChatMsg(
    val id: Long,
    val role: String,
    var text: String,
    val kind: String = "text",
    val images: List<String> = emptyList(),
    val ts: Long = System.currentTimeMillis(),
    var inCtx: Boolean = true,
    var stats: String = "",      // замер времени под ответом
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

/** Хранилище чата: список в памяти + файл chat.jsonl + картинки в filesDir/chat. */
object ChatStore {
    class Event(val kind: Int, val index: Int)   // 0 добавлено, 1 изменено, 2 перерисовать всё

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

/** Замеры: сколько заняла обработка запроса и генерация ответа. Показываются под ответом (можно отключить). */
object Timing {
    private fun s(ms: Long) = String.format(java.util.Locale.US, "%.1f", ms / 1000.0).replace('.', ',')

    /**
     * totalMs — всё от отправки до конца ответа; firstMs — до первого слова (-1, если неизвестно);
     * queueMs и runMs — данные сервера (-1, если нет); mode — как сервер собрал диалог.
     */
    fun format(totalMs: Long, firstMs: Long, tokens: Int, queueMs: Long, runMs: Long,
               toolMs: Long, toolCalls: Int, mode: String,
               promptMs: Long = -1L, genMs: Long = 0L, promptN: Int = 0, genN: Int = 0, cacheN: Int = 0): String {
        val p = ArrayList<String>()
        p += "⏱ ${s(totalMs)} с всего"
        if (promptMs >= 0) {
            // llama.cpp сообщает время обработки запроса и генерации точно
            p += "обработка запроса ${s(promptMs)} с ($promptN ток." + (if (cacheN > 0) ", из кэша $cacheN" else "") + ")"
            if (genMs > 0 && genN > 0) {
                val rate = String.format(java.util.Locale.US, "%.1f", genN / (genMs / 1000.0)).replace('.', ',')
                p += "генерация ${s(genMs)} с (≈$rate ток/с, $genN ток.)"
            }
        } else if (firstMs >= 0) {
            p += "обработка до первого слова ${s(firstMs)} с"
            val gen = totalMs - firstMs - toolMs
            if (gen > 100 && tokens > 0) {
                val rate = String.format(java.util.Locale.US, "%.1f", tokens / (gen / 1000.0)).replace('.', ',')
                p += "генерация ${s(gen)} с (≈$rate ток/с)"
            }
        }
        if (queueMs >= 0) p += "очередь ${s(queueMs)} с"
        if (runMs >= 0) p += "модель ${s(runMs)} с"
        if (toolCalls > 0) p += "инструменты: $toolCalls (${s(toolMs)} с)"
        when (mode) {
            "delta" -> p += "диалог продолжен"
            "cache" -> p += "кэш диалога"
            "rebuild" -> p += "диалог пересобран"
        }
        if (tokens > 0 && promptMs < 0) p += "≈$tokens ток."
        return p.joinToString(" · ")
    }
}

/** Грубая оценка токенов: точное число зависит от токенизатора и сборки модели. */
object Tokens {
    private val CTX_ROLES = setOf("user", "assistant", "event")

    /** Промпт + описания всех включённых инструментов. */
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

/** Стратегии сжатия контекста: «start» убирает самое старое, «middle» держит первые K и последние. */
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
            val where = if (keep > 0) "середина" else "начало"
            Chat.note("🧹 Контекст сжат: убрано сообщений — $removed ($where)")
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
        hint: String = "Сейчас ${nowRu()}. Ответь на то, что сказал пользователь.",
        media: Live? = null,
    ): Live {
        var l = Live.audio(Wav.wrap(pcm))
        if (media != null) l = l + media
        return l + Live.text(hint)
    }

    /**
     * Единый чат: сообщение пользователя попадает в историю, контекст при необходимости сжимается,
     * ответ стримится и тоже пишется в историю. Работает и со встроенной моделью, и с сервером
     * (Настройки → Модель и инструменты). live — то, что реально уйдёт в модель (например, звук),
     * а user — то, что видит чат (расшифровка).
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

    // ---------- встроенная модель ----------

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
            // при повторе после ошибки напоминание о картинке не прикладываем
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
                    // пробелы и переводы строк в начале ответа пропускаем: иначе рождаются пустые пузыри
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
                        "\nСообщение (картинки, звук) не помещается в окно модели: уменьшите картинки, " +
                            "увеличьте окно в настройках (Контекст чата) или очистите чат."
                    else ""
                    note("⚠ Ошибка модели: $msg$tip")
                    throw e
                }
                factor *= 0.5    // вероятно переполнен контекст: сжимаем сильнее и пробуем ещё раз
            }
        }
    }

    // ---------- сервер ----------

    /**
     * Запрос к серверу модели. Если у модели есть инструменты, сервер отвечает целиком и может вернуть
     * tool_calls: приложение выполняет их (с подтверждениями) и присылает результаты следующим запросом.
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
        var haveLl = false          // ответ llama.cpp: у него честные замеры обработки и генерации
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

            // Режим сессии: если сервер уже держит этот диалог, шлём только новое сообщение, а не всю историю.
            val useSession = Remote.sessionOk
            val sessionId = Remote.sessionId(app)
            val delta = useSession && Remote.seq > 0 && Remote.sig == sig && Remote.liveIds == ids
            var mode = if (delta) "delta" else "full"
            var seq = if (delta) Remote.seq else 0
            // Сервер без поддержки звука (llama.cpp без аудио-проектора): вместо звука отправляем расшифровку
            val raw = if (!Remote.audioOk && liveAll.raw.any { it.kind == "audio" })
                liveAll.raw.filter { it.kind != "audio" } + RawPart("text", "Пользователь сказал голосом: «${user.text}»", null)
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
                        note("⚠ Слишком много вызовов инструментов подряд, остановился")
                        return
                    }
                    if (useSession) {
                        // сервер помнит вызов, ему нужны только результаты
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
                // сервер потерял диалог до начала ответа: повторяем с полной историей
                if (e.code == 409 && useSession && rounds == 0) continue
                if ((e.message ?: "").contains("context_length_exceeded") && attempt++ < 2) {
                    factor *= 0.5
                    continue
                }
                if (e.code == 401) note("🔑 Сервер не принял ключ. Впишите ключ клиента с экрана сервера: " +
                    "Настройки → Модель и инструменты → Ключ клиента.")
                else note("⚠ Сервер: ${e.message}")
                throw e
            } catch (e: java.io.IOException) {
                Remote.liveIds = null
                note("⚠ Нет связи с сервером: ${e.message}")
                throw e
            }
        }
    }

    /** Выполняет вызов инструмента (с подтверждением для опасных) и возвращает сообщение role=tool. */
    private fun runTool(call: RCall, tools: List<AgentTool>): JSONObject {
        val t = tools.firstOrNull { it.name == call.name }
        val result = if (t == null) Tools.err("неизвестный инструмент: ${call.name}") else t.execute(call.args)
        return JSONObject().put("role", "tool").put("tool_call_id", call.id).put("content", result)
    }

    // ---------- общее ----------

    /** Последняя картинка/видео из контекста: прикладываем заново (уменьшенной) к следующим репликам. */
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
        var l = Live.text("(Напоминание: это ${if (m.kind == "video") "кадры видео" else "изображение"} " +
            "из предыдущего сообщения, вопрос может относиться к нему.)")
        for (img in m.images.take(3)) {
            val f = ChatStore.imageFile(img)
            if (f.exists()) l = l + Live.image(MediaUtil.downscale(f.readBytes(), 384))
        }
        return l
    }

    /** История -> сообщения для встроенной модели. Роли чередуются user/model, хвост всегда model. */
    private fun buildInitial(hist: List<ChatMsg>): List<Message> {
        val out = ArrayList<Message>()
        val up = ArrayList<Content>()
        val mt = StringBuilder()
        var mode = 0   // 0 пока нет, 1 набираем user, 2 набираем model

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
                if (m.kind == "video") up += Content.Text("Кадры видео по порядку:")
                for (img in m.images) {
                    val f = ChatStore.imageFile(img)
                    if (f.exists()) up += Content.ImageBytes(f.readBytes())
                }
                val prefix = when {
                    m.role == "event" -> "[Событие] "
                    m.kind == "voice" -> "[Голос] "
                    else -> ""
                }
                val t = prefix + m.text
                if (t.isNotBlank()) up += Content.Text(t)
            }
        }
        if (mode == 2) closeModel()   // незавершённую реплику пользователя в конце пропускаем
        return out
    }
}
