package com.example.camwatch

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Клиент к LLM-серверу (OpenAI-совместимый). Запросы идут с низким приоритетом и заменяют свои же ждущие. */
object Server {
    class Reply(val text: String, val calls: List<Pair<String, String>>, val timings: JSONObject? = null)

    fun base(ctx: Context): String = Prefs.str(ctx, "srv_url", "http://127.0.0.1:8760/v1").trim().trimEnd('/')

    fun ask(ctx: Context, supersede: String, msgs: JSONArray, tools: JSONArray?): Reply {
        Net.check(ctx, base(ctx))
        val body = JSONObject().put("model", "gemma-4-e2b").put("messages", msgs).put("stream", false)
        if (tools != null && tools.length() > 0) body.put("tools", tools)
        val c = URL(base(ctx) + "/chat/completions").openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.connectTimeout = 10_000
            c.readTimeout = 1_200_000     // очередь на сервере + обработка
            c.setRequestProperty("Content-Type", "application/json")
            val key = Prefs.str(ctx, "srv_key", "").trim()
            if (key.isNotEmpty()) c.setRequestProperty("Authorization", "Bearer $key")
            c.setRequestProperty("X-Priority", "low")
            c.setRequestProperty("X-Queue-Timeout", "900")
            c.setRequestProperty("X-Supersede-Key", supersede)
            val data = body.toString().toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(data.size)
            c.outputStream.use { it.write(data) }

            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) {
                val m = try { JSONObject(txt).optJSONObject("error")?.optString("message") ?: txt } catch (_: Throwable) { txt }
                throw IOException(when (code) {
                    401 -> "сервер не принял ключ (HTTP 401)"
                    else -> "сервер: HTTP $code ${m.take(200)}"
                })
            }
            val msg = JSONObject(txt).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            val text = if (msg.isNull("content")) "" else msg.optString("content")
            val calls = ArrayList<Pair<String, String>>()
            msg.optJSONArray("tool_calls")?.let { a ->
                for (i in 0 until a.length()) {
                    val f = a.getJSONObject(i).getJSONObject("function")
                    calls += f.getString("name") to f.optString("arguments", "{}")
                }
            }
            return Reply(text, calls, JSONObject(txt).optJSONObject("timings"))
        } finally {
            c.disconnect()
        }
    }

    fun health(ctx: Context): String = try {
        Net.check(ctx, base(ctx))
        val c = URL(base(ctx).removeSuffix("/v1") + "/health").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 4000
            c.readTimeout = 6000
            val code = c.responseCode
            if (code != 200) "Сервер ответил HTTP $code"
            else {
                val o = JSONObject(c.inputStream.bufferedReader().readText())
                if (o.optBoolean("ready")) "Сервер готов (окно ${o.optInt("window")} ток.)"
                else if (o.optString("status") == "ok") "Сервер готов (llama.cpp)"
                else "Сервер доступен, модель не готова: ${o.optString("model")}"
            }
        } finally {
            c.disconnect()
        }
    } catch (e: Throwable) {
        "Сервер недоступен: ${e.message}"
    }
}
