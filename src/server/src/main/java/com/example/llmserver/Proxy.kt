package com.example.llmserver

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Режим «прокси»: очередь, ключи клиентов и приоритеты остаются здесь, а сами запросы уходят на другой
 * OpenAI-совместимый сервер (например, llama.cpp). Тело запроса передаётся как есть, ответ (в том числе
 * потоковый) передаётся клиенту без изменений.
 */
object Proxy {
    @Volatile private var running = false
    private val workers = ArrayList<Thread>()
    private var probeThread: Thread? = null

    @Volatile var upstreamOk = false
    @Volatile var window = 0
    @Volatile var audio: Boolean? = null
    @Volatile private var lastError = ""
    @Volatile private var lastProps = 0L

    fun start(ctx: Context) {
        stop()
        running = true
        val app = ctx.applicationContext
        repeat(Cfg.proxyParallel(app)) { i ->
            workers += Thread { loop(app) }.apply { isDaemon = true; name = "proxy-$i"; start() }
        }
        probeThread = Thread {
            while (running) {
                probe(app)
                refreshStatus(app)
                try { Thread.sleep(5000) } catch (_: InterruptedException) { break }
            }
        }.apply { isDaemon = true; name = "proxy-probe"; start() }
        Llm.status.value = "прокси: проверяю сервер…"
    }

    fun stop() {
        running = false
        workers.forEach { it.interrupt() }
        workers.clear()
        probeThread?.interrupt()
        probeThread = null
    }

    // ---------- обращения к серверу ----------

    /** Простой GET к серверу (без очереди): /props, /v1/models, /health. */
    fun get(ctx: Context, path: String): Triple<Int, String, ByteArray> {
        val c = URL(Cfg.upstreamUrl(ctx) + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 5000
            c.readTimeout = 15000
            Cfg.upstreamKey(ctx).takeIf { it.isNotBlank() }?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            val code = c.responseCode
            val ct = c.contentType ?: "application/json"
            val data = (if (code in 200..299) c.inputStream else c.errorStream)?.readBytes() ?: ByteArray(0)
            return Triple(code, ct, data)
        } finally {
            c.disconnect()
        }
    }

    fun probe(ctx: Context) {
        if (Cfg.upstreamUrl(ctx).isEmpty()) {
            upstreamOk = false
            lastError = "адрес сервера не задан"
            return
        }
        try {
            val h = get(ctx, "/health")
            var ok = h.first == 200
            if (h.first == 404) ok = get(ctx, "/v1/models").first == 200   // не llama.cpp: другой способ проверки
            upstreamOk = ok
            lastError = if (ok) "" else "HTTP ${h.first}"
            val now = System.currentTimeMillis()
            if (ok && (window == 0 || now - lastProps > 30_000)) {
                lastProps = now
                val p = get(ctx, "/props")
                if (p.first == 200) {
                    val o = JSONObject(String(p.third))
                    val n = o.optJSONObject("default_generation_settings")?.optInt("n_ctx", 0) ?: 0
                    window = if (n > 0) n else o.optInt("n_ctx", 0)
                    val m = o.optJSONObject("modalities")
                    audio = when {
                        m != null && m.has("audio") -> m.optBoolean("audio")
                        o.has("audio") -> o.optBoolean("audio")
                        else -> null
                    }
                }
            }
        } catch (e: Throwable) {
            upstreamOk = false
            lastError = e.message ?: e.toString()
        }
    }

    fun checkText(ctx: Context): String {
        if (Cfg.upstreamUrl(ctx).isEmpty()) return "Адрес сервера не задан"
        probe(ctx)
        if (!upstreamOk) return "Сервер недоступен: $lastError"
        return "Сервер доступен" + (if (window > 0) ", окно $window ток." else "") +
            when (audio) { true -> ", звук: да"; false -> ", звук: нет"; null -> "" }
    }

    fun refreshStatus(ctx: Context) {
        val base = Cfg.upstreamUrl(ctx)
        val state = when {
            base.isEmpty() -> "адрес сервера не задан"
            !upstreamOk -> "сервер недоступен"
            Queue.activeJobs.isNotEmpty() -> "занят"
            else -> "свободен"
        }
        Llm.status.value = "прокси → ${base.ifEmpty { "?" }} · $state · в очереди ${Queue.snapshot().size}"
    }

    /** Ответ на /health для клиентов: тот же формат, что у локального режима, плюс занятость. */
    fun healthJson(ctx: Context): JSONObject {
        val o = JSONObject().put("ok", true).put("mode", "proxy").put("ready", upstreamOk)
            .put("model", Llm.status.value).put("window", window).put("session", false)
            .put("busy", Queue.activeJobs.isNotEmpty()).put("queue", Queue.snapshot().size)
        val a = audio
        if (a != null) o.put("audio", a)
        return o
    }

    // ---------- рабочие потоки ----------

    private fun loop(ctx: Context) {
        while (running) {
            val job = try { Queue.take() } catch (_: InterruptedException) { return }
            if (job.cancelled) continue
            val now = System.currentTimeMillis()
            if (now > job.deadline) {
                job.rawEvents.add(RawEv(3, 503, "превышено время ожидания в очереди"))
                Queue.record(job.client.name, false, now - job.created)
                continue
            }
            job.startedAt = now
            Queue.begin(job)
            refreshStatus(ctx)
            var ok = false
            var code = 0
            try {
                code = forward(ctx, job)
                ok = code in 200..299
            } catch (t: Throwable) {
                if (!job.cancelled) job.rawEvents.add(RawEv(3, 502, "сервер недоступен: ${t.message}"))
            } finally {
                Queue.end(job)
                Queue.record(job.client.name, ok, now - job.created)
                refreshStatus(ctx)
                ServerLog.add("${job.client.name}: прокси: ожидание ${"%.1f".format((now - job.created) / 1000.0)} с, " +
                    "сервер ${"%.1f".format((System.currentTimeMillis() - now) / 1000.0)} с, HTTP $code" +
                    if (job.cancelled) " (клиент ушёл)" else "")
            }
        }
    }

    /** Пересылает запрос и передаёт ответ по частям. Возвращает HTTP-код сервера. */
    private fun forward(ctx: Context, job: Job): Int {
        val body = job.raw ?: return 0
        val c = URL(Cfg.upstreamUrl(ctx) + job.rawPath).openConnection() as HttpURLConnection
        // Если клиент ушёл, соединение закрывается: llama.cpp при этом прерывает генерацию
        job.abort = { runCatching { c.disconnect() } }
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 10_000
            c.readTimeout = 30 * 60_000
            c.setRequestProperty("Content-Type", "application/json")
            Cfg.upstreamKey(ctx).takeIf { it.isNotBlank() }?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }

            val code = c.responseCode
            job.rawEvents.add(RawEv(0, code, c.contentType ?: "application/json"))
            val input = if (code in 200..299) c.inputStream else c.errorStream
            if (input != null) {
                val buf = ByteArray(8192)
                while (true) {
                    if (job.cancelled) return code
                    val n = input.read(buf)
                    if (n < 0) break
                    job.rawEvents.add(RawEv(1, bytes = buf.copyOf(n)))
                }
            }
            job.rawEvents.add(RawEv(2))
            return code
        } finally {
            job.abort = null
            c.disconnect()
        }
    }
}
