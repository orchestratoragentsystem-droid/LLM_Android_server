package com.example.camwatch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat

/** Сигналы: тревога (звук и уведомление с кадром) и короткий сигнал «всё нормально». Каждый можно отключить. */
object Signals {
    private const val CH_ALARM = "alarm"

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH_ALARM, "Тревоги", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null)    // звук играем сами, чтобы его можно было отключить в настройках
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    fun alarm(ctx: Context, c: Camera, reason: String, jpeg: ByteArray?) {
        if (!c.signals) return
        if (Prefs.bool(ctx, "sig_alarm_notif", true)) notify(ctx, c, reason, jpeg)
        if (Prefs.bool(ctx, "sig_alarm_sound", true)) playAlarm(ctx)
    }

    fun ok(ctx: Context, c: Camera) {
        if (!c.signals || !Prefs.bool(ctx, "sig_ok_beep", false)) return
        beep()
    }

    fun test(ctx: Context) {
        playAlarm(ctx)
        Handler(Looper.getMainLooper()).postDelayed({ beep() }, 1500)
    }

    private fun beep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 60)
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 200)
            Handler(Looper.getMainLooper()).postDelayed({ tg.release() }, 800)
        } catch (_: Throwable) {
        }
    }

    private fun playAlarm(ctx: Context) {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val r = RingtoneManager.getRingtone(ctx, uri)
            r.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
            r.play()
            val secs = Prefs.int(ctx, "alarm_secs", 6).coerceIn(1, 60)
            Handler(Looper.getMainLooper()).postDelayed({ runCatching { r.stop() } }, secs * 1000L)
        } catch (_: Throwable) {
        }
    }

    private fun notify(ctx: Context, c: Camera, reason: String, jpeg: ByteArray?) {
        ensureChannels(ctx)
        val b = NotificationCompat.Builder(ctx, CH_ALARM)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Тревога: ${c.name}")
            .setContentText(reason.take(120))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE))
        val bmp = jpeg?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        if (bmp != null) b.setLargeIcon(bmp).setStyle(NotificationCompat.BigPictureStyle().bigPicture(bmp).setSummaryText(reason.take(200)))
        else b.setStyle(NotificationCompat.BigTextStyle().bigText(reason))
        ctx.getSystemService(NotificationManager::class.java).notify(c.id.hashCode(), b.build())
    }
}
