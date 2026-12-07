package com.example.camwatch

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Build
import androidx.core.app.NotificationCompat

/** Сигналы: тревога (звук, вибрация, уведомление с кадром) и короткий сигнал «всё нормально». Каждый настраивается. */
object Signals {
    private const val CH_ALARM = "alarm"

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CH_ALARM, "Тревоги", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null)    // звук играем сами: так его можно выбрать и отключить в настройках
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    fun alarm(ctx: Context, c: Camera, reason: String, jpeg: ByteArray?) {
        if (!c.signals) return
        if (Prefs.bool(ctx, "sig_alarm_notif", true)) notify(ctx, c, reason, jpeg)
        Tones.playAlarm(ctx)
        Tones.vibrate(ctx)
    }

    fun ok(ctx: Context, c: Camera) {
        if (!c.signals || !Prefs.bool(ctx, "sig_ok_beep", false)) return
        Tones.playOk(ctx)
    }

    fun testAlarm(ctx: Context) {
        Tones.playAlarm(ctx)
        Tones.vibrate(ctx)
    }

    fun testOk(ctx: Context) = Tones.playOk(ctx)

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
