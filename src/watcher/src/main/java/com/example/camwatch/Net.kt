package com.example.camwatch

import android.content.Context
import java.io.IOException
import java.net.URI

/** По умолчанию камеры и сервер должны быть в вашей сети: внешние адреса включаются отдельной галочкой. */
object Net {
    fun isLocal(host: String): Boolean {
        val h = host.lowercase()
        if (h == "localhost") return true
        val p = h.split('.')
        if (p.size != 4) return false
        val n = p.map { it.toIntOrNull() ?: return false }
        return n[0] == 127 || n[0] == 10 || (n[0] == 192 && n[1] == 168) ||
            (n[0] == 172 && n[1] in 16..31) || (n[0] == 169 && n[1] == 254)
    }

    fun check(ctx: Context, url: String) {
        if (Prefs.bool(ctx, "allow_external", false)) return
        val host = try { URI(url).host ?: "" } catch (_: Throwable) { "" }
        if (!isLocal(host)) {
            throw IOException("адрес «$host» вне вашей сети: включите «Разрешить внешние адреса» в настройках")
        }
    }
}
