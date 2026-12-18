package com.example.agent

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import java.io.File

/** ÐÐ°Ð¿Ð¸ÑÑÐ²Ð°ÐµÑ Ð¿ÑÐ¸ÑÐ¸Ð½Ñ Ð¿Ð°Ð´ÐµÐ½Ð¸Ñ Ð¸ Ð¿Ð¾ÐºÐ°Ð·ÑÐ²Ð°ÐµÑ ÐµÑ Ð² ÑÐ°ÑÐµ Ð¿ÑÐ¸ ÑÐ»ÐµÐ´ÑÑÑÐµÐ¼ Ð·Ð°Ð¿ÑÑÐºÐµ. */
object CrashLog {

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            val text = "ÐÐ¾ÑÐ¾Ðº: ${t.name}\n" + Log.getStackTraceString(e)
            runCatching { File(app.filesDir, "crash.txt").writeText(text) }
            // ÐÐ¾ÐºÐ°Ð·ÑÐ²Ð°ÐµÐ¼ Ð¾ÑÐ¸Ð±ÐºÑ Ð¾ÑÐ´ÐµÐ»ÑÐ½ÑÐ¼ ÑÐºÑÐ°Ð½Ð¾Ð¼ (Ð´ÑÑÐ³Ð¾Ð¹ Ð¿ÑÐ¾ÑÐµÑÑ), Ð¸Ð½Ð°ÑÐµ Ð¿ÑÐ¸ ÑÐ¸ÑÐ¾Ð¼ Ð¿Ð°Ð´ÐµÐ½Ð¸Ð¸ ÐµÑ Ð½Ðµ Ð²Ð¸Ð´Ð½Ð¾
            runCatching {
                app.startActivity(Intent(app, CrashActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra("trace", text.take(20000)))
            }
            runCatching { Thread.sleep(500) }
            android.os.Process.killProcess(android.os.Process.myPid())
            kotlin.system.exitProcess(10)
        }
    }

    /**
     * ÐÑÐ»Ð¸ Ð¿ÑÐ¾ÑÐ»ÑÐ¹ Ð·Ð°Ð¿ÑÑÐº Ð·Ð°ÐºÐ¾Ð½ÑÐ¸Ð»ÑÑ ÑÐ±Ð¾ÐµÐ¼ Ð¸Ð»Ð¸ ÑÐ±Ð¸Ð¹ÑÑÐ²Ð¾Ð¼ Ð¿Ð¾ Ð¿Ð°Ð¼ÑÑÐ¸ Ð¼ÐµÐ½ÑÑÐµ 3 Ð¼Ð¸Ð½ÑÑ Ð½Ð°Ð·Ð°Ð´, Ð°Ð²ÑÐ¾Ð·Ð°Ð³ÑÑÐ·ÐºÑ
     * Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð¾Ð¹ Ð¼Ð¾Ð´ÐµÐ»Ð¸ Ð¿ÑÐ¾Ð¿ÑÑÐºÐ°ÐµÐ¼: Ð¸Ð½Ð°ÑÐµ Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ ÑÐ¼Ð¸ÑÐ°ÐµÑ ÑÐ½Ð¾Ð²Ð° Ð¸ ÑÐ½Ð¾Ð²Ð°, Ð¸ Ð´Ð¾ Ð½Ð°ÑÑÑÐ¾ÐµÐº Ð½Ðµ Ð´Ð¾Ð±ÑÐ°ÑÑÑÑ.
     */
    fun recentFatalExit(ctx: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val last = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 1).firstOrNull() ?: return null
            val bad = setOf(
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_SIGNALED,
                ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
            )
            if (last.reason !in bad) return null
            if (System.currentTimeMillis() - last.timestamp > 3 * 60_000L) return null
            "ÐÐ²ÑÐ¾Ð·Ð°Ð³ÑÑÐ·ÐºÐ° Ð²ÑÑÑÐ¾ÐµÐ½Ð½Ð¾Ð¹ Ð¼Ð¾Ð´ÐµÐ»Ð¸ Ð¿ÑÐ¾Ð¿ÑÑÐµÐ½Ð°: Ð¿ÑÐ¾ÑÐ»ÑÐ¹ Ð·Ð°Ð¿ÑÑÐº Ð·Ð°ÐºÐ¾Ð½ÑÐ¸Ð»ÑÑ ÑÐ±Ð¾ÐµÐ¼ (${reasonName(last.reason)}). " +
                "ÐÑÐ±ÐµÑÐ¸ÑÐµ ÑÐµÐ¶Ð¸Ð¼ Â«Ð¡ÐµÑÐ²ÐµÑÂ» Ð¸Ð»Ð¸ Ð½Ð°Ð¶Ð¼Ð¸ÑÐµ Â«ÐÐµÑÐµÐ·Ð°Ð³ÑÑÐ·Ð¸ÑÑ Ð¼Ð¾Ð´ÐµÐ»ÑÂ» Ð² ÐÐ°ÑÑÑÐ¾Ð¹ÐºÐ°Ñ."
        } catch (_: Throwable) {
            null
        }
    }

    private val MEM_REASONS = setOf(ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_SIGNALED)

    /**
     * ÐÑÐ»Ð¸ ÑÐ¸ÑÑÐµÐ¼Ñ ÑÐ±Ð¸Ð»Ð¾ Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ Ð¸Ð·-Ð·Ð° Ð¿Ð°Ð¼ÑÑÐ¸, Ð¾ÐºÐ½Ð¾ Ð¼Ð¾Ð´ÐµÐ»Ð¸ ÑÐ¼ÐµÐ½ÑÑÐ°ÐµÑÑÑ Ð²Ð´Ð²Ð¾Ðµ (Ð¾Ð´Ð¸Ð½ ÑÐ°Ð· Ð½Ð° ÐºÐ°Ð¶Ð´Ð¾Ðµ
     * Ð·Ð°Ð²ÐµÑÑÐµÐ½Ð¸Ðµ). ÐÑÐ·ÑÐ²Ð°ÐµÑÑÑ Ð¿ÐµÑÐµÐ´ Ð·Ð°Ð³ÑÑÐ·ÐºÐ¾Ð¹ Ð¼Ð¾Ð´ÐµÐ»Ð¸, ÑÑÐ¾Ð±Ñ Ð½Ð¾Ð²Ð¾Ðµ Ð¾ÐºÐ½Ð¾ ÑÑÐ°Ð±Ð¾ÑÐ°Ð»Ð¾ ÑÑÐ°Ð·Ñ.
     */
    fun applyMemoryCap(ctx: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val last = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 1).firstOrNull() ?: return null
            val sp = ctx.getSharedPreferences("agent", Context.MODE_PRIVATE)
            if (last.timestamp <= sp.getLong("cap_ts", 0L)) return null
            sp.edit().putLong("cap_ts", last.timestamp).apply()
            if (last.reason !in MEM_REASONS) return null
            val active = sp.getInt("win_active", 0)
            if (active <= 4096) return null
            val cap = maxOf(4096, active / 2)
            sp.edit().putInt(Settings.WIN_CAP, cap).putInt("win_active", 0).apply()
            "ð§  Ð¡Ð¸ÑÑÐµÐ¼Ñ ÑÐ±Ð¸Ð»Ð¾ Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ Ð¸Ð·-Ð·Ð° Ð½ÐµÑÐ²Ð°ÑÐºÐ¸ Ð¿Ð°Ð¼ÑÑÐ¸ Ð¿ÑÐ¸ Ð¾ÐºÐ½Ðµ $active ÑÐ¾Ðº. " +
                "ÐÐºÐ½Ð¾ Ð°Ð²ÑÐ¾Ð¼Ð°ÑÐ¸ÑÐµÑÐºÐ¸ ÑÐ¼ÐµÐ½ÑÑÐµÐ½Ð¾ Ð´Ð¾ $cap (ÑÐ±ÑÐ¾ÑÐ¸ÑÑ: ÐÐ°ÑÑÑÐ¾Ð¹ÐºÐ¸ â ÐÐ¾Ð½ÑÐµÐºÑÑ ÑÐ°ÑÐ°)."
        } catch (_: Throwable) {
            null
        }
    }

    fun report(ctx: Context) {
        val f = File(ctx.filesDir, "crash.txt")
        if (f.exists()) {
            val text = runCatching { f.readText() }.getOrDefault("")
            f.delete()
            if (text.isNotBlank()) Chat.note("ð¥ ÐÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ ÑÐ¿Ð°Ð»Ð¾:\n" + text.take(6000))
            return
        }
        if (Build.VERSION.SDK_INT < 30) return
        try {
            val am = ctx.getSystemService(ActivityManager::class.java)
            val last = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 1).firstOrNull() ?: return
            val sp = ctx.getSharedPreferences("agent", Context.MODE_PRIVATE)
            if (last.timestamp <= sp.getLong("exit_ts", 0L)) return
            sp.edit().putLong("exit_ts", last.timestamp).apply()

            val bad = setOf(
                ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE,
                ApplicationExitInfo.REASON_ANR, ApplicationExitInfo.REASON_LOW_MEMORY,
                ApplicationExitInfo.REASON_SIGNALED, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE,
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
            )
            if (last.reason !in bad) return

            val sb = StringBuilder("ð¥ ÐÑÐ¾ÑÐµÑÑ Ð·Ð°Ð²ÐµÑÑÑÐ½: ${reasonName(last.reason)}")
            if (last.rss > 0) {
                sb.append("\nÐÐ°Ð¼ÑÑÑ Ð¿ÑÐ¾ÑÐµÑÑÐ° Ð² Ð¼Ð¾Ð¼ÐµÐ½Ñ Ð·Ð°Ð²ÐµÑÑÐµÐ½Ð¸Ñ: ${last.rss / 1024} ÐÐ (RSS), ${last.pss / 1024} ÐÐ (PSS)")
            }
            last.description?.let { sb.append("\n").append(it) }

            val memory = last.reason in MEM_REASONS
            if (memory) {
                sb.append("\nÐÐ°Ð¼ÑÑÐ¸ ÑÐµÐ»ÐµÑÐ¾Ð½Ð° Ð½Ðµ ÑÐ²Ð°ÑÐ¸Ð»Ð¾. Ð§ÑÐ¾ Ð¿Ð¾Ð¼Ð¾Ð¶ÐµÑ: Ð¾ÐºÐ½Ð¾ Ð¿Ð¾Ð¼ÐµÐ½ÑÑÐµ, Ð¾Ð±ÑÐ°Ð±Ð¾ÑÐºÐ° ÐºÐ°ÑÑÐ¸Ð½Ð¾Ðº Ð½Ð° CPU, " +
                    "Ð¾ÑÐ½Ð¾Ð²Ð½Ð¾Ð¹ Ð´Ð²Ð¸Ð¶Ð¾Ðº Ð½Ð° CPU (ÐÐ°ÑÑÑÐ¾Ð¹ÐºÐ¸ â ÐÐ¾Ð´ÐµÐ»Ñ Ð¸ Ð¸Ð½ÑÑÑÑÐ¼ÐµÐ½ÑÑ), Ð·Ð°ÐºÑÑÑÑ ÑÑÐ¶ÑÐ»ÑÐµ Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ñ.")
            }

            // ÐÐ°ÑÐ¸Ð²Ð½ÑÐ¹ ÑÐ±Ð¾Ð¹: Ð² ÑÑÐ°ÑÑÐµ ÑÑÑÐ¾ÐºÐ¸ Ñ Ð¸Ð¼ÐµÐ½Ð°Ð¼Ð¸ Ð±Ð¸Ð±Ð»Ð¸Ð¾ÑÐµÐº, ÑÑÐ½ÐºÑÐ¸Ð¹, ÑÐ¸Ð³Ð½Ð°Ð»Ð¾Ð¼
            if (last.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                val bytes = runCatching { last.traceInputStream?.readBytes() }.getOrNull()
                if (bytes != null) {
                    val all = asciiRuns(bytes)
                    val keys = listOf("signal", "SIG", "Abort", "abort", "lib", ".so", "litert", "LiteRT",
                        "tflite", "gemma", "Gemma", "fault", "Check failed", "FATAL")
                    val lines = all.filter { r -> keys.any { r.contains(it) } }
                        .distinct().take(30).map { it.take(150) }
                    val src = when {
                        all.any { it.contains("libvosk") } -> "ÑÐ°ÑÐ¿Ð¾Ð·Ð½Ð°Ð²Ð°Ð½Ð¸Ðµ ÑÐµÑÐ¸ (Vosk)"
                        all.any { it.contains("litert", true) || it.contains("tflite") || it.contains("gemma", true) } ->
                            "Ð¼Ð¾Ð´ÐµÐ»Ñ (LiteRT)"
                        else -> "Ð½Ðµ ÑÐ´Ð°Ð»Ð¾ÑÑ Ð¾Ð¿ÑÐµÐ´ÐµÐ»Ð¸ÑÑ"
                    }
                    sb.append("\nÐÑÑÐ¾ÑÐ½Ð¸Ðº ÑÐ±Ð¾Ñ: $src")
                    // ÑÐ±Ð¾Ð¹ Ð² ÑÐ°ÑÐ¿Ð¾Ð·Ð½Ð°Ð²Ð°Ð½Ð¸Ð¸ ÑÐµÑÐ¸: Ð¾ÑÐºÐ»ÑÑÐ°ÐµÐ¼ ÑÐµÐ¶Ð¸Ð¼ Â«Ð¿Ð¾ Ð¸Ð¼ÐµÐ½Ð¸Â», ÑÑÐ¾Ð±Ñ Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ Ð½Ðµ Ð¿Ð°Ð´Ð°Ð»Ð¾ ÑÐ½Ð¾Ð²Ð°
                    if (src.startsWith("ÑÐ°ÑÐ¿Ð¾Ð·Ð½Ð°Ð²Ð°Ð½Ð¸Ðµ") && Settings.actMode(ctx) == "name") {
                        Settings.put(ctx, Settings.ACT_MODE, "button")
                        sb.append("\nÐ ÐµÐ¶Ð¸Ð¼ Â«Ð¿Ð¾ Ð¸Ð¼ÐµÐ½Ð¸Â» Ð¾ÑÐºÐ»ÑÑÑÐ½ Ð¿Ð¾ÑÐ»Ðµ ÑÑÐ¾Ð³Ð¾ ÑÐ±Ð¾Ñ. ÐÐºÐ»ÑÑÐ¸ÑÑ Ð¾Ð±ÑÐ°ÑÐ½Ð¾: ÐÐ°ÑÑÑÐ¾Ð¹ÐºÐ¸ â ÐÐºÑÐ¸Ð²Ð°ÑÐ¸Ñ.")
                    }
                    if (lines.isNotEmpty()) sb.append("\n\nÐ¢ÑÐ°ÑÑÐ° (ÑÑÑÐ¾ÐºÐ¸ Ð¸Ð· Ð´Ð°Ð¼Ð¿Ð°):\n").append(lines.joinToString("\n"))
                }
            }
            Chat.note(sb.toString().take(3500))

            // ÐÐ¾Ð³Ð¸ Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ñ Ð¿ÐµÑÐµÐ´ Ð¿Ð°Ð´ÐµÐ½Ð¸ÐµÐ¼ Ð½ÑÐ¶Ð½Ñ ÑÐ¾Ð»ÑÐºÐ¾ Ð´Ð»Ñ ÑÐ±Ð¾ÐµÐ², Ð¿ÑÐ¸ Ð½ÐµÑÐ²Ð°ÑÐºÐµ Ð¿Ð°Ð¼ÑÑÐ¸ Ð¾Ð½Ð¸ ÑÑÐ¼ÑÑ
            if (!memory) {
                Thread {
                    val tail = logcatTail()
                    if (tail.isNotBlank()) Chat.note("ð ÐÑÐ¸Ð±ÐºÐ¸ Ð² Ð»Ð¾Ð³Ðµ Ð¿ÐµÑÐµÐ´ Ð¿Ð°Ð´ÐµÐ½Ð¸ÐµÐ¼:\n$tail")
                }.start()
            }
        } catch (_: Throwable) {
        }
    }

    private fun asciiRuns(b: ByteArray, min: Int = 8): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        for (x in b) {
            val c = x.toInt() and 0xFF
            if (c in 32..126) sb.append(c.toChar())
            else {
                if (sb.length >= min) out += sb.toString()
                sb.setLength(0)
            }
        }
        if (sb.length >= min) out += sb.toString()
        return out
    }

    private fun logcatTail(): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "3000"))
        val lines = p.inputStream.bufferedReader().readLines()
        lines.filter { l -> l.contains(" E/") || l.contains(" F/") || l.contains("Fatal") || l.contains("abort", true) }
            .takeLast(25).joinToString("\n") { it.take(180) }.take(3500)
    } catch (_: Throwable) {
        ""
    }

    private fun reasonName(r: Int) = when (r) {
        ApplicationExitInfo.REASON_CRASH -> "Ð¾ÑÐ¸Ð±ÐºÐ° (Ð¸ÑÐºÐ»ÑÑÐµÐ½Ð¸Ðµ)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "ÑÐ±Ð¾Ð¹ Ð² Ð½Ð°ÑÐ¸Ð²Ð½Ð¾Ð¼ ÐºÐ¾Ð´Ðµ"
        ApplicationExitInfo.REASON_ANR -> "Ð¿ÑÐ¸Ð»Ð¾Ð¶ÐµÐ½Ð¸Ðµ Ð½Ðµ Ð¾ÑÐ²ÐµÑÐ°Ð»Ð¾"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Ð½ÐµÑÐ²Ð°ÑÐºÐ° Ð¿Ð°Ð¼ÑÑÐ¸"
        ApplicationExitInfo.REASON_SIGNALED -> "ÑÐ±Ð¸ÑÐ¾ ÑÐ¸Ð³Ð½Ð°Ð»Ð¾Ð¼ (Ð¾Ð±ÑÑÐ½Ð¾ Ð½ÐµÑÐ²Ð°ÑÐºÐ° Ð¿Ð°Ð¼ÑÑÐ¸)"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "ÑÐ±Ð¾Ð¹ Ð·Ð°Ð¿ÑÑÐºÐ°"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "ÑÑÐµÐ·Ð¼ÐµÑÐ½Ð¾Ðµ Ð¿Ð¾ÑÑÐµÐ±Ð»ÐµÐ½Ð¸Ðµ ÑÐµÑÑÑÑÐ¾Ð²"
        else -> "ÐºÐ¾Ð´ $r"
    }
}
