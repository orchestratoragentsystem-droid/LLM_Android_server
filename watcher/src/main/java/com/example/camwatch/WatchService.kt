package com.example.camwatch

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Расписание: будильник просыпается в нужный момент и запускает проход наблюдения. */
object Scheduler {
    const val ACTION_TICK = "com.example.camwatch.TICK"

    private fun pi(ctx: Context) = PendingIntent.getBroadcast(ctx, 7,
        Intent(ctx, WatchReceiver::class.java).setAction(ACTION_TICK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun nextAt(ctx: Context): Long? = Cams.all(ctx).filter { it.enabled }.minOfOrNull { it.nextAt }

    fun scheduleNext(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val next = nextAt(ctx)
        if (next == null) { am.cancel(pi(ctx)); return }
        val at = maxOf(next, System.currentTimeMillis() + 3000)
        if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx))
        } else {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi(ctx))
        }
    }

    fun cancel(ctx: Context) = ctx.getSystemService(AlarmManager::class.java).cancel(pi(ctx))
}

class WatchService : Service() {

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e ->
            EventLog.add(applicationContext, Entry(System.currentTimeMillis(), "сервис", "сбой: $e", "error", ""))
        }
    )
    @Volatile private var busy = false

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Наблюдение", NotificationManager.IMPORTANCE_LOW))
        }
        Signals.ensureChannels(this)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notification("запуск…"), type)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Prefs.put(this, "watching", false)
            Scheduler.cancel(this)
            stopSelf()
            return START_NOT_STICKY
        }
        Prefs.put(this, "watching", true)
        tick()
        return START_STICKY
    }

    private fun tick() {
        if (busy) return
        busy = true
        scope.launch {
            val wake = (getSystemService(POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "camwatch:cycle")
            wake.acquire(20 * 60_000L)
            try {
                update("проверяю камеры…")
                Cycle.runDue(applicationContext)
            } finally {
                runCatching { if (wake.isHeld) wake.release() }
                busy = false
                Scheduler.scheduleNext(applicationContext)
                updateNext()
            }
        }
    }

    private fun updateNext() {
        val n = Scheduler.nextAt(this)
        val cams = Cams.all(this).count { it.enabled }
        update(if (n == null) "нет включённых камер"
        else "камер: $cams · следующая проверка в ${SimpleDateFormat("HH:mm", Locale.US).format(Date(n))}")
    }

    private fun update(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification(text))
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.ic_menu_view)
        .setContentTitle("Страж камер")
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setShowWhen(false)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE))
        .addAction(android.R.drawable.ic_media_pause, "Остановить", PendingIntent.getService(
            this, 1, Intent(this, WatchService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE))
        .build()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL = "watch"
        const val NOTIF_ID = 1
        const val ACTION_STOP = "com.example.camwatch.STOP"

        fun start(ctx: Context) {
            val i = Intent(ctx, WatchService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, WatchService::class.java).setAction(ACTION_STOP))
        }
    }
}

class WatchReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        WatchService.start(c)
    }
}

class WatchBoot : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED && Prefs.bool(c, "watching", false)) WatchService.start(c)
    }
}
