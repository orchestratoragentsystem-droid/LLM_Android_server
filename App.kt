package com.example.camwatch

import android.app.Application
import android.content.Intent
import android.util.Log

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        // экран ошибки живёт в отдельном процессе :crash, там обработчик не нужен
        if (Application.getProcessName() != packageName) return
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            val text = "Поток: ${t.name}\n" + Log.getStackTraceString(e)
            runCatching {
                startActivity(Intent(this, CrashActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra("trace", text.take(20000)))
            }
            runCatching { Thread.sleep(500) }
            android.os.Process.killProcess(android.os.Process.myPid())
            kotlin.system.exitProcess(10)
        }
    }

    companion object {
        lateinit var instance: App
    }
}
