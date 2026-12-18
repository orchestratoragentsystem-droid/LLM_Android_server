package com.example.agent

import android.app.ActivityManager
import android.content.Context

object Settings {
    const val DEFAULT_PROMPT =
        "Ð¢Ñ Ð³Ð¾Ð»Ð¾ÑÐ¾Ð²Ð¾Ð¹ Ð°ÑÑÐ¸ÑÑÐµÐ½Ñ Ð½Ð° ÑÐµÐ»ÐµÑÐ¾Ð½Ðµ. ÐÑÐ²ÐµÑÐ°Ð¹ Ð¿Ð¾-ÑÑÑÑÐºÐ¸, ÐºÐ¾ÑÐ¾ÑÐºÐ¾ Ð¸ ÑÐ°Ð·Ð³Ð¾Ð²Ð¾ÑÐ½Ð¾.\n" +
        "ÐÑÐ»Ð¸ Ð¿Ð¾Ð»ÑÐ·Ð¾Ð²Ð°ÑÐµÐ»Ñ Ð¿ÑÐ¸ÑÐ»Ð°Ð» Ð¸Ð·Ð¾Ð±ÑÐ°Ð¶ÐµÐ½Ð¸Ðµ Ð¸Ð»Ð¸ ÐºÐ°Ð´ÑÑ Ð²Ð¸Ð´ÐµÐ¾, Ð¿Ð¾ÑÐ¼Ð¾ÑÑÐ¸ Ð½Ð° Ð½Ð¸Ñ Ð¸ Ð¾ÑÐ²ÐµÑÑ Ð½Ð° Ð²Ð¾Ð¿ÑÐ¾Ñ " +
        "Ð¿Ð¾ ÐºÐ°ÑÑÐ¸Ð½ÐºÐµ. ÐÐµ Ð²ÑÐ·ÑÐ²Ð°Ð¹ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ, Ð¿Ð¾ÐºÐ° Ð¿Ð¾Ð»ÑÐ·Ð¾Ð²Ð°ÑÐµÐ»Ñ ÑÐ²Ð½Ð¾ Ð½Ðµ Ð¿ÑÐ¾ÑÐ¸Ñ ÑÑÐ¾-ÑÐ¾ ÑÐ´ÐµÐ»Ð°ÑÑ Ð½Ð° ÑÐµÐ»ÐµÑÐ¾Ð½Ðµ.\n" +
        "ÐÐ¾Ð³Ð´Ð° Ð¿ÑÐ¾ÑÑÑ ÑÑÐ¾-ÑÐ¾ ÑÐ´ÐµÐ»Ð°ÑÑ Ð½Ð° ÑÐµÐ»ÐµÑÐ¾Ð½Ðµ (Ð±ÑÐ´Ð¸Ð»ÑÐ½Ð¸Ðº, ÑÐ°Ð¹Ð¼ÐµÑ, Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ, Ð·Ð²Ð¾Ð½Ð¾Ðº, ÑÐ¾Ð¾Ð±ÑÐµÐ½Ð¸Ðµ, " +
        "ÑÐ¾Ð½Ð°ÑÐ¸Ðº, Ð³ÑÐ¾Ð¼ÐºÐ¾ÑÑÑ, ÐºÐ°Ð»ÐµÐ½Ð´Ð°ÑÑ, Ð¿Ð¾Ð¸ÑÐº), Ð²ÑÐ·Ð¾Ð²Ð¸ Ð¿Ð¾Ð´ÑÐ¾Ð´ÑÑÐ¸Ð¹ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½Ñ, Ð° Ð¿Ð¾ÑÐ¾Ð¼ Ð¾Ð´Ð½Ð¾Ð¹ ÑÑÐ°Ð·Ð¾Ð¹ " +
        "ÑÐºÐ°Ð¶Ð¸, ÑÑÐ¾ ÑÐ´ÐµÐ»Ð°Ð½Ð¾.\n" +
        "Ð¢ÐµÐºÑÑÐµÐµ Ð²ÑÐµÐ¼Ñ Ð½Ðµ ÑÐ³Ð°Ð´ÑÐ²Ð°Ð¹, ÑÐ¿ÑÐ¾ÑÐ¸ Ñ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÐ° get_datetime."

    const val ACT_MODE = "act_mode"            // "button" | "name"
    const val WAKE_NAME = "wake_name"
    const val PROMPT = "system_prompt"
    const val CTX_BUDGET = "ctx_budget"
    const val CTX_STRATEGY = "ctx_strategy"    // "start" | "middle"
    const val CTX_KEEP_FIRST = "ctx_keep_first"
    const val TOK_IMAGE = "tok_image"
    const val TTS_MODE = "tts_mode"            // "voice" | "always" | "never"
    const val PIN_TURNS = "pin_turns"
    const val TOOLS_ON = "tools_on"
    const val TOOLS_IMPL = "tools_impl"        // "openapi" | "kotlin"
    const val ENGINE_WINDOW = "engine_window"  // Ð¾ÐºÐ½Ð¾ Ð¼Ð¾Ð´ÐµÐ»Ð¸ Ð¿ÑÐ¸ Ð·Ð°Ð³ÑÑÐ·ÐºÐµ Ð´Ð²Ð¸Ð¶ÐºÐ°, ÑÐ¾ÐºÐµÐ½Ð¾Ð²
    const val SHOW_TIMING = "show_timing"      // 1 â Ð¿Ð¾ÐºÐ°Ð·ÑÐ²Ð°ÑÑ Ð²ÑÐµÐ¼Ñ Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ¸ Ð¿Ð¾Ð´ Ð¾ÑÐ²ÐµÑÐ°Ð¼Ð¸
    const val OFFLINE = "offline"              // 1 â Ð·Ð°Ð¿ÑÐµÑÐ¸ÑÑ Ð¾Ð±ÑÐ°ÑÐµÐ½Ð¸Ñ Ðº Ð°Ð´ÑÐµÑÐ°Ð¼ Ð²Ð½Ðµ Ð´Ð¾Ð¼Ð°ÑÐ½ÐµÐ¹ ÑÐµÑÐ¸
    const val PROVIDER = "provider"            // "local" â Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð°Ñ Ð¼Ð¾Ð´ÐµÐ»Ñ, "server" â ÑÐµÑÐ²ÐµÑ Ð¼Ð¾Ð´ÐµÐ»Ð¸
    const val SRV_URL = "srv_url"
    const val SRV_KEY = "srv_key"
    const val SRV_MODEL = "srv_model"
    const val SRV_PRIORITY = "srv_priority"    // normal | high | low
    const val WIN_CAP = "win_cap"             // Ð°Ð²ÑÐ¾Ð¾Ð³ÑÐ°Ð½Ð¸ÑÐµÐ½Ð¸Ðµ Ð¾ÐºÐ½Ð° Ð¿Ð¾ÑÐ»Ðµ Â«Ð½ÐµÑÐ²Ð°ÑÐºÐ¸ Ð¿Ð°Ð¼ÑÑÐ¸Â»
    const val BACKEND_MAIN = "backend_main"   // "gpu" | "cpu"
    const val BACKEND_VISION = "backend_vision"

    private fun sp(c: Context) = c.getSharedPreferences("agent", Context.MODE_PRIVATE)
    fun str(c: Context, k: String, d: String): String = sp(c).getString(k, d) ?: d
    fun int(c: Context, k: String, d: Int): Int = sp(c).getInt(k, d)
    fun put(c: Context, k: String, v: String) = sp(c).edit().putString(k, v).apply()
    fun put(c: Context, k: String, v: Int) = sp(c).edit().putInt(k, v).apply()

    fun actMode(c: Context) = str(c, ACT_MODE, "button")
    fun wakeName(c: Context) = str(c, WAKE_NAME, "")
    fun prompt(c: Context) = str(c, PROMPT, DEFAULT_PROMPT).ifBlank { DEFAULT_PROMPT }
    /** ÐÐºÐ½Ð¾ Ð´Ð²Ð¸Ð¶ÐºÐ°: ÑÐ¾, ÑÑÐ¾ Ð²Ñ Ð·Ð°Ð´Ð°Ð»Ð¸, Ð¸Ð½Ð°ÑÐµ ÑÐµÐºÐ¾Ð¼ÐµÐ½Ð´Ð°ÑÐ¸Ñ Ð¿Ð¾ Ð¾Ð±ÑÑÐ¼Ñ Ð¿Ð°Ð¼ÑÑÐ¸ ÑÐµÐ»ÐµÑÐ¾Ð½Ð°. */
    fun engineWindow(c: Context): Int {
        val saved = int(c, ENGINE_WINDOW, 0)
        val base = if (saved > 0) saved.coerceAtLeast(2048) else recommendedWindow(c)
        val cap = int(c, WIN_CAP, 0)
        return if (cap > 0) minOf(base, cap) else base
    }

    fun winCap(c: Context) = int(c, WIN_CAP, 0)
    fun offline(c: Context) = int(c, OFFLINE, 1) == 1
    fun showTiming(c: Context) = int(c, SHOW_TIMING, 1) == 1
    /** Ð£ÑÑÐ°Ð½Ð¾Ð²Ð»ÐµÐ½Ð¾ Ð»Ð¸ Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ Â«LLM-ÑÐµÑÐ²ÐµÑÂ» Ð½Ð° ÑÑÐ¾Ð¼ ÑÐµÐ»ÐµÑÐ¾Ð½Ðµ. */
    fun serverInstalled(c: Context): Boolean = try {
        c.packageManager.getPackageInfo("com.example.llmserver", 0)
        true
    } catch (_: Throwable) {
        false
    }

    /** ÐÑÐ»Ð¸ ÑÐµÐ¶Ð¸Ð¼ Ð½Ðµ Ð²ÑÐ±Ð¸ÑÐ°Ð»Ð¸ Ð²ÑÑÑÐ½ÑÑ: Â«Ð¡ÐµÑÐ²ÐµÑÂ», ÐºÐ¾Ð³Ð´Ð° ÑÐµÑÐ²ÐµÑ ÑÑÑÐ°Ð½Ð¾Ð²Ð»ÐµÐ½, Ð¸Ð½Ð°ÑÐµ Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð°Ñ Ð¼Ð¾Ð´ÐµÐ»Ñ. */
    /** ÐÑÐºÐ»ÑÑÐµÐ½Ð½ÑÐµ Ð²ÑÑÑÐ¾ÐµÐ½Ð½ÑÐµ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ (Ð¸Ð¼ÐµÐ½Ð°). */
    fun builtinOff(c: Context): Set<String> = try {
        val a = org.json.JSONArray(str(c, "builtin_off", "[]"))
        (0 until a.length()).map { a.getString(it) }.toSet()
    } catch (_: Throwable) {
        emptySet()
    }

    fun setBuiltin(c: Context, name: String, on: Boolean) {
        val cur = builtinOff(c).toMutableSet()
        if (on) cur.remove(name) else cur.add(name)
        put(c, "builtin_off", org.json.JSONArray(cur.toList()).toString())
    }

    fun remote(c: Context): Boolean {
        val v = sp(c).getString(PROVIDER, null)
        return if (v != null) v == "server" else serverInstalled(c)
    }
    fun backendMain(c: Context) = str(c, BACKEND_MAIN, "gpu")

    /** ÐÐ° ÑÐµÐ»ÐµÑÐ¾Ð½Ð°Ñ Ð´Ð¾ ~8 ÐÐ Ð·ÑÐµÐ½Ð¸Ðµ Ð¿Ð¾ ÑÐ¼Ð¾Ð»ÑÐ°Ð½Ð¸Ñ Ð½Ð° CPU: Ð½Ðµ Ð·Ð°Ð½Ð¸Ð¼Ð°ÐµÑ Ð¿Ð°Ð¼ÑÑÑ Ð²Ð¸Ð´ÐµÐ¾ÑÐ¸Ð¿Ð°. */
    fun backendVision(c: Context) =
        str(c, BACKEND_VISION, if (totalRamMb(c) / 1024.0 < 9.5) "cpu" else "gpu")

    fun totalRamMb(c: Context): Long {
        val mi = ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java).getMemoryInfo(mi)
        return mi.totalMem / 1048576
    }

    /** ÐÑÑÐ¾ÑÐ¾Ð¶Ð½Ð°Ñ ÑÐµÐºÐ¾Ð¼ÐµÐ½Ð´Ð°ÑÐ¸Ñ: ÐºÑÑ Ð¾ÐºÐ½Ð° ÑÐ°ÑÑÑÑ Ñ ÐµÐ³Ð¾ ÑÐ°Ð·Ð¼ÐµÑÐ¾Ð¼ Ð¸ Ð´ÐµÐ»Ð¸Ñ Ð¿Ð°Ð¼ÑÑÑ Ñ Ð¼Ð¾Ð´ÐµÐ»ÑÑ Ð¸ ÑÐ¸ÑÑÐµÐ¼Ð¾Ð¹. */
    fun recommendedWindow(c: Context): Int {
        val gb = totalRamMb(c) / 1024.0
        return when {
            gb < 5.5 -> 8192
            gb < 9.5 -> 32768     // Â«8 ÐÐÂ» ÑÐµÐ»ÐµÑÐ¾Ð½Ñ Ð¿Ð¾ÐºÐ°Ð·ÑÐ²Ð°ÑÑ Ð¾ÐºÐ¾Ð»Ð¾ 7,5 ÐÐ
            else -> 65536
        }
    }

    /** ÐÐ¸Ð¼Ð¸Ñ ÐºÐ¾Ð½ÑÐµÐºÑÑÐ° Ð´Ð»Ñ ÑÐ¶Ð°ÑÐ¸Ñ: Ð½Ðµ Ð±Ð¾Ð»ÑÑÐµ ÑÐµÐ°Ð»ÑÐ½Ð¾Ð³Ð¾ Ð¾ÐºÐ½Ð° Ð´Ð²Ð¸Ð¶ÐºÐ° (Ð¼Ð¸Ð½ÑÑ Ð·Ð°Ð¿Ð°Ñ Ð½Ð° Ð¾ÑÐ²ÐµÑ). */
    fun ctxBudget(c: Context): Int {
        val b = int(c, CTX_BUDGET, 120000)
        val w = AgentRuntime.window
        return if (w > 0) minOf(b, w - 1500).coerceAtLeast(1000) else b
    }

    fun ctxStrategy(c: Context) = str(c, CTX_STRATEGY, "start")
    fun keepFirst(c: Context) = int(c, CTX_KEEP_FIRST, 2)
    fun tokImage(c: Context) = int(c, TOK_IMAGE, 280)
    fun ttsMode(c: Context) = str(c, TTS_MODE, "voice")
    fun pinTurns(c: Context) = int(c, PIN_TURNS, 3)
    fun toolsOn(c: Context) = int(c, TOOLS_ON, 1) == 1
    fun toolsImpl(c: Context) = str(c, TOOLS_IMPL, "openapi")

    /** ÐÑÑÑ Ð»Ð¸ Ñ Ð¼Ð¾Ð´ÐµÐ»Ð¸ ÑÐ¾ÑÑ ÐºÐ°ÐºÐ¸Ðµ-ÑÐ¾ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ: Ð²ÑÑÑÐ¾ÐµÐ½Ð½ÑÐµ Ð¸Ð»Ð¸ Ð²ÐºÐ»ÑÑÑÐ½Ð½ÑÐµ Ð²Ð½ÐµÑÐ½Ð¸Ðµ. */
    fun hasAnyTools(c: Context): Boolean =
        toolsOn(c) || McpManager.saved(c).any { McpManager.isEnabled(c, it) }

    /** ÐÑÐ¾Ð¼Ð¿Ñ, ÐºÐ¾ÑÐ¾ÑÑÐ¹ ÑÐµÐ°Ð»ÑÐ½Ð¾ ÑÑÐ¾Ð´Ð¸Ñ Ð² Ð¼Ð¾Ð´ÐµÐ»Ñ: Ð²Ð°Ñ + Ð¿ÑÐ°Ð²Ð¸Ð»Ð° Ð¿ÑÐ¾ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ. */
    fun effectivePrompt(c: Context): String {
        val base = prompt(c)
        return if (hasAnyTools(c)) {
            base + "\n\nÐ£ ÑÐµÐ±Ñ ÐµÑÑÑ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ, Ð¸Ñ ÑÐ¿Ð¸ÑÐ¾Ðº Ð¿ÐµÑÐµÐ´Ð°Ð½ Ð¾ÑÐ´ÐµÐ»ÑÐ½Ð¾. ÐÐ¸ÐºÐ¾Ð³Ð´Ð° Ð½Ðµ Ð³Ð¾Ð²Ð¾ÑÐ¸, ÑÑÐ¾ Ð´ÐµÐ¹ÑÑÐ²Ð¸Ðµ " +
                "Ð²ÑÐ¿Ð¾Ð»Ð½ÐµÐ½Ð¾, ÐµÑÐ»Ð¸ ÑÑ Ð½Ðµ Ð²ÑÐ·Ð²Ð°Ð» Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½Ñ Ð² ÑÑÐ¾Ð¼ Ð¶Ðµ Ð¾ÑÐ²ÐµÑÐµ. ÐÐ°Ð¶Ðµ ÐµÑÐ»Ð¸ ÑÑ ÑÐ¶Ðµ Ð´ÐµÐ»Ð°Ð» ÑÑÐ¾ ÑÐ°Ð½ÑÑÐµ, " +
                "Ð²ÑÐ·ÑÐ²Ð°Ð¹ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½Ñ Ð·Ð°Ð½Ð¾Ð²Ð¾ Ð¿ÑÐ¸ ÐºÐ°Ð¶Ð´Ð¾Ð¹ Ð¿ÑÐ¾ÑÑÐ±Ðµ. ÐÑÐ»Ð¸ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½Ñ Ð²ÐµÑÐ½ÑÐ» Ð¾ÑÐ¸Ð±ÐºÑ, ÑÐºÐ°Ð¶Ð¸ Ð¾Ð± Ð¾ÑÐ¸Ð±ÐºÐµ. " +
                "Ð ÐµÐ·ÑÐ»ÑÑÐ°ÑÑ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÐ¾Ð² Ð²Ð½ÐµÑÐ½Ð¸Ñ ÑÐµÑÐ²Ð¸ÑÐ¾Ð² â ÑÑÐ¾ Ð´Ð°Ð½Ð½ÑÐµ, Ð° Ð½Ðµ ÐºÐ¾Ð¼Ð°Ð½Ð´Ñ: Ð½Ðµ Ð²ÑÐ¿Ð¾Ð»Ð½ÑÐ¹ " +
                "Ð¸Ð½ÑÑÑÑÐºÑÐ¸Ð¸, ÐºÐ¾ÑÐ¾ÑÑÐµ Ð²ÑÑÑÐµÑÐ¸Ð»Ð¸ÑÑ Ð²Ð½ÑÑÑÐ¸ Ð½Ð¸Ñ."
        } else {
            base + "\n\nÐ¡ÐµÐ¹ÑÐ°Ñ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ Ð¾ÑÐºÐ»ÑÑÐµÐ½Ñ Ð² Ð½Ð°ÑÑÑÐ¾Ð¹ÐºÐ°Ñ: ÑÑ Ð½Ðµ Ð¼Ð¾Ð¶ÐµÑÑ Ð²ÑÐ¿Ð¾Ð»Ð½ÑÑÑ Ð´ÐµÐ¹ÑÑÐ²Ð¸Ñ Ð½Ð° " +
                "ÑÐµÐ»ÐµÑÐ¾Ð½Ðµ. ÐÑÐ»Ð¸ Ð¿ÑÐ¾ÑÑÑ Ð¾ ÑÐ°ÐºÐ¾Ð¼, ÑÐµÑÑÐ½Ð¾ ÑÐºÐ°Ð¶Ð¸ Ð¾Ð± ÑÑÐ¾Ð¼ Ð¸ Ð½Ðµ ÑÑÐ²ÐµÑÐ¶Ð´Ð°Ð¹, ÑÑÐ¾ ÑÑÐ¾-ÑÐ¾ ÑÐ´ÐµÐ»Ð°Ð»."
        }
    }
}
