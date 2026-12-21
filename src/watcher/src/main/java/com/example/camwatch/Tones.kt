package com.example.camwatch

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.PI
import kotlin.math.sin

/** Звуки сигналов: встроенные (сирена, писк, двойной сигнал) или мелодия из системы. */
object Tones {
    val ALARM_KINDS = listOf(
        "siren" to "Сирена (встроенная)",
        "beeps" to "Частый писк (встроенный)",
        "double" to "Двойной сигнал (встроенный)",
        "system" to "Системный будильник",
        "picked" to "Выбранная мелодия",
        "off" to "Без звука",
    )
    val OK_KINDS = listOf(
        "beep" to "Короткий писк",
        "soft" to "Мягкий сигнал",
        "system" to "Звук уведомления",
        "picked" to "Выбранная мелодия",
        "off" to "Без звука",
    )

    private const val RATE = 22050
    private val main = Handler(Looper.getMainLooper())

    fun playAlarm(ctx: Context) =
        play(ctx, Prefs.str(ctx, "alarm_kind", "siren"), Prefs.int(ctx, "alarm_secs", 6).coerceIn(1, 60), "alarm_uri", true)

    fun playOk(ctx: Context) = play(ctx, Prefs.str(ctx, "ok_kind", "beep"), 2, "ok_uri", false)

    private fun play(ctx: Context, kind: String, secs: Int, uriKey: String, alarm: Boolean) {
        val vol = Prefs.int(ctx, "sig_vol", 100).coerceIn(5, 100) / 100f
        try {
            when (kind) {
                "off" -> Unit
                "system", "picked" -> ringtone(ctx, kind, uriKey, alarm, secs, vol)
                else -> synth(kind, secs, vol)
            }
        } catch (_: Throwable) {
        }
    }

    private fun ringtone(ctx: Context, kind: String, uriKey: String, alarm: Boolean, secs: Int, vol: Float) {
        val picked = if (kind == "picked") Prefs.str(ctx, uriKey, "").takeIf { it.isNotEmpty() }?.let { Uri.parse(it) } else null
        val uri = picked ?: RingtoneManager.getDefaultUri(
            if (alarm) RingtoneManager.TYPE_ALARM else RingtoneManager.TYPE_NOTIFICATION)
        val r = RingtoneManager.getRingtone(ctx, uri) ?: return
        r.setAudioAttributes(AudioAttributes.Builder()
            .setUsage(if (alarm) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build())
        r.setVolume(vol)
        r.setLooping(alarm)
        r.play()
        main.postDelayed({ runCatching { r.stop() } }, secs * 1000L)
    }

    /** Плавное начало и конец тона, чтобы не было щелчков. */
    private fun env(p: Double, len: Double): Double = minOf(1.0, p / 0.01, (len - p) / 0.01).coerceAtLeast(0.0)

    private fun synth(kind: String, secs: Int, vol: Float) {
        val n = RATE * secs
        val buf = ShortArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val f: Double
            val amp: Double
            when (kind) {
                "siren" -> {
                    f = 750.0 + 450.0 * (0.5 + 0.5 * sin(2 * PI * t / 1.4 - PI / 2))
                    amp = 1.0
                }
                "beeps" -> {
                    val p = t % 0.30
                    f = 1100.0
                    amp = if (p < 0.16) env(p, 0.16) else 0.0
                }
                "double" -> {
                    val p = t % 1.2
                    f = if (p < 0.2) 900.0 else 1250.0
                    amp = when {
                        p < 0.18 -> env(p, 0.18)
                        p in 0.25..0.43 -> env(p - 0.25, 0.18)
                        else -> 0.0
                    }
                }
                "soft" -> {
                    f = 880.0
                    amp = if (t < 0.3) env(t, 0.3) else 0.0
                }
                else -> {
                    f = 1000.0
                    amp = if (t < 0.2) env(t, 0.2) else 0.0
                }
            }
            phase += 2 * PI * f / RATE
            buf[i] = (sin(phase) * amp * 0.85 * Short.MAX_VALUE).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
            .setAudioFormat(AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build())
            .setBufferSizeInBytes(buf.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(buf, 0, buf.size)
        track.setVolume(vol)
        track.play()
        main.postDelayed({ runCatching { track.stop(); track.release() } }, secs * 1000L + 400)
    }

    fun vibrate(ctx: Context) {
        if (!Prefs.bool(ctx, "sig_vibrate", true)) return
        try {
            ctx.getSystemService(Vibrator::class.java)
                .vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 250, 500, 250, 500), -1))
        } catch (_: Throwable) {
        }
    }
}
