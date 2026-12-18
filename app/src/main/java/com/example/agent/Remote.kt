package com.example.agent

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class RemoteError(val code: Int, msg: String) : Exception(msg)

class RCall(val id: String, val name: String, val args: String)

class RResult(val text: String, val calls: List<RCall>, val finish: String, val timings: JSONObject? = null)

/** ÐÐ°Ð³Ð¾Ð»Ð¾Ð²ÐºÐ¸ ÑÐµÐ¶Ð¸Ð¼Ð° ÑÐµÑÑÐ¸Ð¸: Ð¿ÑÐ¾Ð´Ð¾Ð»Ð¶ÐµÐ½Ð¸Ðµ Ð´Ð¸Ð°Ð»Ð¾Ð³Ð° Ð½Ð° ÑÐµÑÐ²ÐµÑÐµ Ð±ÐµÐ· Ð¿Ð¾Ð²ÑÐ¾ÑÐ½Ð¾Ð¹ Ð¾ÑÐ¿ÑÐ°Ð²ÐºÐ¸ Ð¸ÑÑÐ¾ÑÐ¸Ð¸. */
class Sess(val id: String, val mode: String, val seq: Int, val conf: String)

/** ÐÐ»Ð¸ÐµÐ½Ñ Ðº ÑÐµÑÐ²ÐµÑÑ Ð¼Ð¾Ð´ÐµÐ»Ð¸ (OpenAI-ÑÐ¾Ð²Ð¼ÐµÑÑÐ¸Ð¼ÑÐ¹ API): ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ñ, Ð¿Ð¾ÑÐ¾ÐºÐ¾Ð²ÑÐ¹ Ð¸ Ð¾Ð±ÑÑÐ½ÑÐ¹ Ð¾ÑÐ²ÐµÑ, Ð¿ÑÐ¾Ð²ÐµÑÐºÐ° ÑÐ²ÑÐ·Ð¸. */
object Remote {

    /** Ð¡ÐµÑÐ²ÐµÑ ÑÐ¼ÐµÐµÑ ÑÐµÐ¶Ð¸Ð¼ ÑÐµÑÑÐ¸Ð¸ (Ð¿ÑÐ¾Ð²ÐµÑÑÐµÑÑÑ Ð¿Ð¾ /health). */
    @Volatile var sessionOk = false
    @Volatile var audioOk = true      // Ð¿ÑÐ¸Ð½Ð¸Ð¼Ð°ÐµÑ Ð»Ð¸ ÑÐµÑÐ²ÐµÑ Ð·Ð²ÑÐº (llama.cpp ÑÐ¾Ð¾Ð±ÑÐ°ÐµÑ ÑÑÐ¾ Ð² /props)
    @Volatile var liveIds: List<Long>? = null     // ÐºÐ°ÐºÐ¸Ðµ ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ñ ÑÐ°ÑÐ° ÑÐ¶Ðµ Ð² Ð´Ð¸Ð°Ð»Ð¾Ð³Ðµ Ð½Ð° ÑÐµÑÐ²ÐµÑÐµ
    @Volatile var seq = 0
    @Volatile var sig = ""
    private const val KEEP_IMAGES = 2             // ÐºÐ°ÑÑÐ¸Ð½Ð¾Ðº Ð¸Ð· Ð¸ÑÑÐ¾ÑÐ¸Ð¸ Ð¿ÑÐ¸ Ð¿Ð¾Ð»Ð½Ð¾Ð¹ Ð¿ÐµÑÐµÑÐ±Ð¾ÑÐºÐµ Ð´Ð¸Ð°Ð»Ð¾Ð³Ð°

    fun sessionId(ctx: Context): String {
        val cur = Settings.str(ctx, "srv_session", "")
        if (cur.isNotEmpty()) return cur
        val b = ByteArray(8)
        java.security.SecureRandom().nextBytes(b)
        val id = b.joinToString("") { "%02x".format(it) }
        Settings.put(ctx, "srv_session", id)
        return id
    }

    fun sigOf(vararg s: String): String {
        val md = java.security.MessageDigest.getInstance("SHA-1")
        for (x in s) md.update(x.toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }.take(16)
    }

    /** Ð¢Ð¾Ð»ÑÐºÐ¾ Ð½Ð¾Ð²Ð°Ñ ÑÐµÐ¿Ð»Ð¸ÐºÐ°: Ð¾ÑÑÐ°Ð»ÑÐ½Ð¾Ðµ ÑÐ¶Ðµ Ð² Ð´Ð¸Ð°Ð»Ð¾Ð³Ðµ Ð½Ð° ÑÐµÑÐ²ÐµÑÐµ. */
    fun deltaMessages(live: List<RawPart>): JSONArray =
        JSONArray().put(JSONObject().put("role", "user").put("content", rawToJson(live)))

    fun base(ctx: Context): String = Settings.str(ctx, Settings.SRV_URL, "http://127.0.0.1:8760/v1").trim().trimEnd('/')
    private fun key(ctx: Context) = Settings.str(ctx, Settings.SRV_KEY, "").trim()

    // ---------- ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ñ ----------

    private fun textPart(t: String) = JSONObject().put("type", "text").put("text", t)

    private fun imagePart(b: ByteArray) = JSONObject().put("type", "image_url").put("image_url",
        JSONObject().put("url", "data:image/jpeg;base64," + Base64.encodeToString(b, Base64.NO_WRAP)))

    private fun audioPart(wav: ByteArray) = JSONObject().put("type", "input_audio").put("input_audio",
        JSONObject().put("data", Base64.encodeToString(wav, Base64.NO_WRAP)).put("format", "wav"))

    private fun rawToJson(raw: List<RawPart>): JSONArray {
        val a = JSONArray()
        for (p in raw) when (p.kind) {
            "image" -> a.put(imagePart(p.bytes ?: ByteArray(0)))
            "audio" -> a.put(audioPart(p.bytes ?: ByteArray(0)))
            else -> a.put(textPart(p.text ?: ""))
        }
        if (a.length() == 0) a.put(textPart(" "))
        return a
    }

    /** system + Ð¸ÑÑÐ¾ÑÐ¸Ñ ÑÐ°ÑÐ° + ÑÐµÐºÑÑÐ°Ñ ÑÐµÐ¿Ð»Ð¸ÐºÐ°. */
    fun messages(ctx: Context, hist: List<ChatMsg>, live: List<RawPart>): JSONArray {
        val arr = JSONArray()
        arr.put(JSONObject().put("role", "system").put("content", Settings.effectivePrompt(ctx)))
        // ÐºÐ°ÑÑÐ¸Ð½ÐºÐ¸ ÑÑÐ°ÑÑÐµ Ð¿Ð¾ÑÐ»ÐµÐ´Ð½Ð¸Ñ KEEP_IMAGES Ð·Ð°Ð¼ÐµÐ½ÑÐµÐ¼ Ð¿Ð¾Ð¼ÐµÑÐºÐ¾Ð¹: Ð¸Ñ Ð¿Ð¾Ð²ÑÐ¾ÑÐ½Ð°Ñ Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ° ÑÐ¸Ð»ÑÐ½Ð¾ Ð·Ð°Ð¼ÐµÐ´Ð»ÑÐµÑ Ð¾ÑÐ²ÐµÑ
        val withImg = hist.indices.filter { hist[it].images.isNotEmpty() }.takeLast(KEEP_IMAGES).toSet()
        for ((idx, m) in hist.withIndex()) {
            if (m.role == "assistant") {
                if (m.text.isNotBlank()) arr.put(JSONObject().put("role", "assistant").put("content", m.text))
            } else {
                val parts = JSONArray()
                if (m.images.isNotEmpty() && idx !in withImg) {
                    parts.put(textPart("[${if (m.kind == "video") "Ð²Ð¸Ð´ÐµÐ¾" else "ÑÐ¾ÑÐ¾"} Ð¸Ð· Ð¿ÑÐ¾ÑÐ»Ð¾Ð³Ð¾ ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ñ Ð·Ð´ÐµÑÑ Ð½Ðµ Ð¿Ð¾ÐºÐ°Ð·Ð°Ð½Ð¾]"))
                } else {
                    if (m.kind == "video") parts.put(textPart("ÐÐ°Ð´ÑÑ Ð²Ð¸Ð´ÐµÐ¾ Ð¿Ð¾ Ð¿Ð¾ÑÑÐ´ÐºÑ:"))
                    for (img in m.images) {
                        val f = ChatStore.imageFile(img)
                        if (f.exists()) parts.put(imagePart(f.readBytes()))
                    }
                }
                val prefix = when {
                    m.role == "event" -> "[Ð¡Ð¾Ð±ÑÑÐ¸Ðµ] "
                    m.kind == "voice" -> "[ÐÐ¾Ð»Ð¾Ñ] "
                    else -> ""
                }
                val t = prefix + m.text
                if (t.isNotBlank()) parts.put(textPart(t))
                if (parts.length() > 0) arr.put(JSONObject().put("role", "user").put("content", parts))
            }
        }
        arr.put(JSONObject().put("role", "user").put("content", rawToJson(live)))
        return arr
    }

    fun toolsJson(tools: List<AgentTool>): JSONArray {
        val a = JSONArray()
        for (t in tools) {
            a.put(JSONObject().put("type", "function").put("function", JSONObject(t.getToolDescriptionJsonString())))
        }
        return a
    }

    fun assistantCalls(r: RResult): JSONObject {
        val calls = JSONArray()
        for (c in r.calls) {
            calls.put(JSONObject().put("id", c.id).put("type", "function")
                .put("function", JSONObject().put("name", c.name).put("arguments", c.args)))
        }
        return JSONObject().put("role", "assistant")
            .put("content", if (r.text.isBlank()) JSONObject.NULL else r.text)
            .put("tool_calls", calls)
    }

    fun body(ctx: Context, msgs: JSONArray, tools: JSONArray, stream: Boolean): JSONObject {
        val o = JSONObject().put("model", Settings.str(ctx, Settings.SRV_MODEL, "gemma-4-e2b"))
            .put("messages", msgs).put("stream", stream)
        if (tools.length() > 0) o.put("tools", tools)
        return o
    }

    // ---------- Ð·Ð°Ð¿ÑÐ¾Ñ ----------

    /** ÐÐ»Ð¾ÐºÐ¸ÑÑÑÑÐ¸Ð¹ Ð²ÑÐ·Ð¾Ð²: Ð²ÑÐ¿Ð¾Ð»Ð½ÑÑÑ ÑÐ¾Ð»ÑÐºÐ¾ Ð½Ð° Ð¿Ð¾ÑÐ¾ÐºÐµ Ð²Ð²Ð¾Ð´Ð°-Ð²ÑÐ²Ð¾Ð´Ð°. onDelta Ð¿Ð¾Ð»ÑÑÐ°ÐµÑ ÐºÑÑÐºÐ¸ Ð¿Ð¾ÑÐ¾ÐºÐ¾Ð²Ð¾Ð³Ð¾ Ð¾ÑÐ²ÐµÑÐ°. */
    suspend fun post(ctx: Context, body: JSONObject, stream: Boolean, sess: Sess?, onDelta: suspend (String) -> Unit): RResult {
        Net.check(ctx, base(ctx))
        val c = URL(base(ctx) + "/chat/completions").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 10_000
            c.readTimeout = 900_000     // Ð¾ÑÐµÑÐµÐ´Ñ Ð½Ð° ÑÐµÑÐ²ÐµÑÐµ + Ð³ÐµÐ½ÐµÑÐ°ÑÐ¸Ñ
            c.setRequestProperty("Content-Type", "application/json")
            key(ctx).takeIf { it.isNotEmpty() }?.let { c.setRequestProperty("Authorization", "Bearer $it") }
            c.setRequestProperty("X-Priority", Settings.str(ctx, Settings.SRV_PRIORITY, "normal"))
            c.setRequestProperty("X-Queue-Timeout", "300")
            if (sess != null) {
                c.setRequestProperty("X-Session", sess.id)
                c.setRequestProperty("X-Mode", sess.mode)
                c.setRequestProperty("X-Seq", sess.seq.toString())
                c.setRequestProperty("X-Conf", sess.conf)
            }
            val data = body.toString().toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(data.size)
            c.outputStream.use { it.write(data) }

            val code = c.responseCode
            if (code !in 200..299) {
                val err = c.errorStream?.bufferedReader()?.readText().orEmpty()
                val msg = try { JSONObject(err).optJSONObject("error")?.optString("message") ?: err } catch (_: Throwable) { err }
                throw RemoteError(code, msg.ifBlank { "HTTP $code" })
            }
            return if (stream) readStream(c, onDelta) else readSync(c)
        } finally {
            c.disconnect()
        }
    }

    private fun readSync(c: HttpURLConnection): RResult {
        val o = JSONObject(c.inputStream.bufferedReader().readText())
        val ch = o.getJSONArray("choices").getJSONObject(0)
        val m = ch.getJSONObject("message")
        val text = if (m.isNull("content")) "" else m.optString("content")
        val calls = ArrayList<RCall>()
        m.optJSONArray("tool_calls")?.let { a ->
            for (i in 0 until a.length()) {
                val t = a.getJSONObject(i)
                val f = t.getJSONObject("function")
                calls += RCall(t.optString("id", "call_$i"), f.getString("name"), f.optString("arguments", "{}"))
            }
        }
        return RResult(text, calls, ch.optString("finish_reason", "stop"), o.optJSONObject("timings"))
    }

    private suspend fun readStream(c: HttpURLConnection, onDelta: suspend (String) -> Unit): RResult {
        val text = StringBuilder()
        val calls = HashMap<Int, Array<StringBuilder>>()   // Ð¸Ð½Ð´ÐµÐºÑ â [id, Ð¸Ð¼Ñ, Ð°ÑÐ³ÑÐ¼ÐµÐ½ÑÑ]
        var finish = "stop"
        var timings: JSONObject? = null
        c.inputStream.bufferedReader().use { r ->
            while (true) {
                val line = r.readLine() ?: break
                if (!line.startsWith("data:")) continue          // ÐºÐ¾Ð¼Ð¼ÐµÐ½ÑÐ°ÑÐ¸Ð¸ Â«: queued position=NÂ» Ð¿ÑÐ¾Ð¿ÑÑÐºÐ°ÐµÐ¼
                val payload = line.removePrefix("data:").trim()
                if (payload == "[DONE]") break
                val o = try { JSONObject(payload) } catch (_: Throwable) { continue }
                o.optJSONObject("error")?.let { throw RemoteError(500, it.optString("message", "Ð¾ÑÐ¸Ð±ÐºÐ° ÑÐµÑÐ²ÐµÑÐ°")) }
                o.optJSONObject("timings")?.let { timings = it }
                val ch = o.optJSONArray("choices")?.optJSONObject(0) ?: continue
                if (!ch.isNull("finish_reason")) finish = ch.optString("finish_reason", finish)
                val d = ch.optJSONObject("delta") ?: continue
                val piece = d.optString("content", "")
                if (piece.isNotEmpty()) { text.append(piece); onDelta(piece) }
                d.optJSONArray("tool_calls")?.let { a ->
                    for (i in 0 until a.length()) {
                        val t = a.getJSONObject(i)
                        val acc = calls.getOrPut(t.optInt("index", i)) { arrayOf(StringBuilder(), StringBuilder(), StringBuilder()) }
                        if (t.has("id")) acc[0].append(t.optString("id"))
                        t.optJSONObject("function")?.let { f ->
                            if (f.has("name")) acc[1].append(f.optString("name"))
                            if (f.has("arguments")) acc[2].append(f.optString("arguments"))
                        }
                    }
                }
            }
        }
        val list = calls.toSortedMap().values.map { RCall(it[0].toString().ifBlank { "call_x" }, it[1].toString(), it[2].toString().ifBlank { "{}" }) }
        return RResult(text.toString(), list, finish, timings)
    }

    // ---------- ÑÐ¾ÑÑÐ¾ÑÐ½Ð¸Ðµ ÑÐµÑÐ²ÐµÑÐ° ----------

    private fun healthUrl(ctx: Context) = base(ctx).removeSuffix("/v1") + "/health"

    private fun get(url: String, key: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4000
            c.readTimeout = 6000
            if (!key.isNullOrEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            return code to txt
        } finally {
            c.disconnect()
        }
    }

    /** ÐÐ¾ÑÐ¾ÑÐºÐ¸Ð¹ ÑÑÐ°ÑÑÑ Ð´Ð»Ñ Ð³Ð»Ð°Ð²Ð½Ð¾Ð³Ð¾ ÑÐºÑÐ°Ð½Ð°; Ð·Ð°Ð¾Ð´Ð½Ð¾ Ð·Ð°Ð¿Ð¾Ð¼Ð¸Ð½Ð°ÐµÑ ÑÐµÐ°Ð»ÑÐ½Ð¾Ðµ Ð¾ÐºÐ½Ð¾ Ð¼Ð¾Ð´ÐµÐ»Ð¸ ÑÐµÑÐ²ÐµÑÐ°. */
    fun refreshHealth(ctx: Context): String = try {
        Net.check(ctx, healthUrl(ctx))
        val (code, txt) = get(healthUrl(ctx), null)
        if (code != 200) "Ð¡ÐµÑÐ²ÐµÑ Ð¾ÑÐ²ÐµÑÐ¸Ð» HTTP $code"
        else {
            val o = JSONObject(txt)
            val llama = o.optString("status") == "ok"     // llama.cpp Ð¾ÑÐ²ÐµÑÐ°ÐµÑ Ð½Ð° /health ÑÐ°Ðº: {"status":"ok"}
            if (o.optBoolean("ready") || llama) {
                AgentRuntime.window = o.optInt("window", 0)
                sessionOk = o.optBoolean("session", false)
                audioOk = true
                if (llama) readLlamaProps(ctx)
                "Ð¡ÐµÑÐ²ÐµÑ: Ð³Ð¾ÑÐ¾Ð² (Ð¾ÐºÐ½Ð¾ ${AgentRuntime.window} ÑÐ¾Ðº.)" + (if (llama) " Â· llama.cpp" else "")
            } else {
                AgentRuntime.window = 0
                "Ð¡ÐµÑÐ²ÐµÑ: Ð¼Ð¾Ð´ÐµÐ»Ñ Ð½Ðµ Ð³Ð¾ÑÐ¾Ð²Ð° (${o.optString("model")})"
            }
        }
    } catch (e: Throwable) {
        "Ð¡ÐµÑÐ²ÐµÑ Ð½ÐµÐ´Ð¾ÑÑÑÐ¿ÐµÐ½: ${e.message}"
    }

    /** llama.cpp: ÑÐ°Ð·Ð¼ÐµÑ Ð¾ÐºÐ½Ð° Ð¸ Ð¿Ð¾Ð´Ð´ÐµÑÐ¶ÐºÐ° Ð·Ð²ÑÐºÐ° Ð¸Ð· /props (ÐµÑÐ»Ð¸ ÑÐµÑÐ²ÐµÑ Ð¸Ñ ÑÐ¾Ð¾Ð±ÑÐ°ÐµÑ). */
    private fun readLlamaProps(ctx: Context) {
        try {
            val (code, txt) = get(base(ctx).removeSuffix("/v1") + "/props", key(ctx))
            if (code != 200) return
            val o = JSONObject(txt)
            val n = o.optJSONObject("default_generation_settings")?.optInt("n_ctx", 0) ?: 0
            AgentRuntime.window = if (n > 0) n else o.optInt("n_ctx", 0)
            val m = o.optJSONObject("modalities")
            audioOk = when {
                m != null && m.has("audio") -> m.optBoolean("audio")
                o.has("audio") -> o.optBoolean("audio")
                else -> true
            }
        } catch (_: Throwable) {
        }
    }

    /** ÐÐ¾Ð´ÑÐ¾Ð±Ð½Ð°Ñ Ð¿ÑÐ¾Ð²ÐµÑÐºÐ° Ð´Ð»Ñ ÑÐºÑÐ°Ð½Ð° Ð½Ð°ÑÑÑÐ¾ÐµÐº: ÑÐ¾ÑÑÐ¾ÑÐ½Ð¸Ðµ, ÐºÐ»ÑÑ, Ð¾ÑÐµÑÐµÐ´Ñ. */
    fun checkText(ctx: Context): String {
        val sb = StringBuilder(refreshHealth(ctx))
        try {
            val base = base(ctx).removeSuffix("/v1")
            Net.check(ctx, base)
            val (code, txt) = get("$base/queue", key(ctx))
            when (code) {
                200 -> {
                    val o = JSONObject(txt)
                    sb.append("\nÐÐ»ÑÑ Ð¿ÑÐ¸Ð½ÑÑ. ÐÐ¶Ð¸Ð´Ð°ÑÑ Ð² Ð¾ÑÐµÑÐµÐ´Ð¸: ${o.optJSONArray("waiting")?.length() ?: 0}")
                    sb.append(if (o.isNull("running")) ", ÑÐµÐ¹ÑÐ°Ñ ÑÐ²Ð¾Ð±Ð¾Ð´ÐµÐ½" else ", ÑÐµÐ¹ÑÐ°Ñ Ð·Ð°Ð½ÑÑ")
                       sb.append(if (o.isNull("running")) ", ÑÐµÐ¹ÑÐ°Ñ ÑÐ²Ð¾Ð±Ð¾Ð´ÐµÐ½" else ", ÑÐµÐ¹ÑÐ°Ñ Ð·Ð°Ð½ÑÑ")
            }
        } catch (e: Throwable) {
            sb.append("\nÐ¡ÐµÑÐ²ÐµÑ Ð½ÐµÐ´Ð¾ÑÑÑÐ¿ÐµÐ½: ${e.message}")
        }
        return sb.toString()
    }
}
