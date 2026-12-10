package com.example.camwatch

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/** Кадр в двух размерах: model — для запроса к модели (быстро), view — для просмотра и архива (чётче). */
class Frame(val model: ByteArray, val view: ByteArray)

/** Получение кадров с камеры: JPEG-снимок по ссылке, MJPEG-поток или HLS (MPEG-TS). */
object Capture {
    // Размер кадра для модели задаётся в настройках (по умолчанию 1280: как у камеры 1280×720)
    fun modelSide(ctx: Context): Int = Prefs.str(ctx, "model_side", "1280").toIntOrNull()?.coerceIn(512, 1600) ?: 1280
    const val VIEW_SIDE = 1600    // кадр для просмотра

    fun kindOf(c: Camera): String {
        if (c.kind != "auto") return c.kind
        val u = c.url.lowercase()
        return when {
            u.contains(".m3u8") -> "hls"
            u.contains("mjpeg") || u.contains("mjpg") || u.contains("video.cgi") -> "mjpeg"
            else -> "jpeg"
        }
    }

    /** Кадры камеры. */
    fun frames(ctx: Context, c: Camera): List<Frame> {
        Net.check(ctx, c.url)
        val (url, headers) = splitAuth(c.url)
        val n = c.frames.coerceIn(1, 4)
        val side = modelSide(ctx)
        return when (kindOf(c)) {
            "hls" -> hlsFrames(url, headers, n, side)
            "mjpeg" -> sample(n, c.gapSec) { makeFrame(mjpegFrame(url, headers), side) }
            else -> sample(n, c.gapSec) { makeFrame(httpBytes(url, headers, 8_000_000), side) }
        }
    }

    private fun sample(n: Int, gapSec: Int, one: () -> Frame): List<Frame> {
        val out = ArrayList<Frame>()
        for (i in 0 until n) {
            if (i > 0) Thread.sleep(gapSec.coerceIn(1, 60) * 1000L)
            out += one()
        }
        return out
    }

    /** Логин и пароль из ссылки (http://user:pass@host/...) переносим в заголовок Basic. */
    private fun splitAuth(raw: String): Pair<String, Map<String, String>> {
        val u = URL(raw)
        val ui = u.userInfo ?: return raw to emptyMap()
        val clean = URI(u.protocol, null, u.host, u.port, u.path.ifEmpty { "/" }, u.query, null).toString()
        return clean to mapOf("Authorization" to "Basic " + Base64.encodeToString(ui.toByteArray(), Base64.NO_WRAP))
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 15000
        c.setRequestProperty("User-Agent", "CamWatch/1.0")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        val code = c.responseCode
        if (code !in 200..299) {
            c.disconnect()
            throw IOException("камера ответила HTTP $code")
        }
        return c
    }

    private fun readLimited(i: InputStream, limit: Int): ByteArray {
        val bo = ByteArrayOutputStream()
        val buf = ByteArray(32768)
        var total = 0
        while (true) {
            val n = i.read(buf)
            if (n < 0) break
            total += n
            if (total > limit) throw IOException("слишком большой ответ камеры")
            bo.write(buf, 0, n)
        }
        return bo.toByteArray()
    }

    private fun httpBytes(url: String, headers: Map<String, String>, limit: Int): ByteArray {
        val c = open(url, headers)
        try {
            return readLimited(c.inputStream, limit)
        } finally {
            c.disconnect()
        }
    }

    /** Первый целый JPEG из MJPEG-потока (от маркера FFD8 до FFD9). */
    private fun mjpegFrame(url: String, headers: Map<String, String>): ByteArray {
        val c = open(url, headers)
        try {
            val i = c.inputStream.buffered(65536)
            val buf = ByteArrayOutputStream()
            var prev = -1
            var inFrame = false
            var total = 0
            while (total < 4_000_000) {
                val b = i.read()
                if (b < 0) break
                total++
                if (!inFrame) {
                    if (prev == 0xFF && b == 0xD8) { inFrame = true; buf.write(0xFF); buf.write(0xD8) }
                } else {
                    buf.write(b)
                    if (prev == 0xFF && b == 0xD9) return buf.toByteArray()
                }
                prev = b
            }
            throw IOException("в потоке MJPEG не найден кадр")
        } finally {
            c.disconnect()
        }
    }

    // ---------- HLS ----------

    private fun resolve(base: String, ref: String): String = URL(URL(base), ref).toString()

    /** Ссылка на последний сегмент. Из главного плейлиста берётся поток с наибольшим битрейтом. */
    private fun hlsSegment(playlist: String, headers: Map<String, String>, depth: Int = 0): String {
        val lines = String(httpBytes(playlist, headers, 2_000_000)).lines().map { it.trim() }
        if (lines.any { it.startsWith("#EXT-X-STREAM-INF") }) {
            if (depth > 2) throw IOException("слишком вложенный HLS-плейлист")
            var best: String? = null
            var bw = -1L
            for (i in lines.indices) {
                if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue
                val v = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                val uri = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                if (uri != null && v > bw) { bw = v; best = uri }
            }
            return hlsSegment(resolve(playlist, best ?: throw IOException("в HLS нет потоков")), headers, depth + 1)
        }
        if (lines.any { it.startsWith("#EXT-X-MAP") }) {
            throw IOException("HLS в формате fMP4 пока не поддерживается: нужен MPEG-TS или ссылка на JPEG-снимок")
        }
        val seg = lines.lastOrNull { it.isNotEmpty() && !it.startsWith("#") }
            ?: throw IOException("в HLS-плейлисте нет сегментов")
        return resolve(playlist, seg)
    }

    private fun hlsFrames(url: String, headers: Map<String, String>, n: Int, side: Int): List<Frame> {
        val bytes = httpBytes(hlsSegment(url, headers), headers, 25_000_000)
        val tmp = File.createTempFile("seg", ".ts", App.instance.cacheDir)
        val r = MediaMetadataRetriever()
        try {
            tmp.writeBytes(bytes)
            r.setDataSource(tmp.path)
            val dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val out = ArrayList<Frame>()
            for (i in 1..n) {
                val t = if (dur > 0) dur * i / (n + 1) else 0L
                val bmp = r.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: r.getFrameAtTime(t * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: continue
                out += makeFrame(bmp, side)
            }
            if (out.isEmpty()) throw IOException("из HLS-сегмента не удалось получить кадр")
            return out
        } finally {
            runCatching { r.release() }
            tmp.delete()
        }
    }

    // ---------- изображение ----------

    private fun decode(src: ByteArray, maxSide: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(src, 0, src.size, bounds)
        if (bounds.outWidth <= 0) throw IOException("камера вернула не изображение")
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
        return BitmapFactory.decodeByteArray(src, 0, src.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("не удалось разобрать кадр")
    }

    private fun makeFrame(src: ByteArray, side: Int): Frame = makeFrame(decode(src, VIEW_SIDE), side)

    private fun makeFrame(bmp: Bitmap, side: Int): Frame = Frame(encode(bmp, side, 82), encode(bmp, VIEW_SIDE, 86))

    /** Из сохранённого «большого» кадра делает кадр для модели (для памяти прошлых проверок). */
    fun toModelSize(ctx: Context, view: ByteArray): ByteArray {
        val side = modelSide(ctx)
        return encode(decode(view, side), side, 82)
    }

    private fun encode(src: Bitmap, side: Int, quality: Int): ByteArray {
        val scale = minOf(1f, side.toFloat() / maxOf(src.width, src.height))
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src,
            (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true) else src
        val bo = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, bo)
        return bo.toByteArray()
    }
}
