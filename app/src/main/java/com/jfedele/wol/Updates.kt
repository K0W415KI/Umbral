package com.jfedele.wol

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Versión publicada en GitHub Releases con su APK. */
data class Release(val version: String, val apkUrl: String, val size: Long, val notes: String)

/**
 * Actualizaciones desde GitHub Releases: al abrir la app consulta el último release y, si es más nuevo,
 * baja el APK y abre el instalador de Android (que pide confirmación). Android sólo lo acepta si está
 * firmado con la misma clave que la versión instalada.
 */
object Updates {
    private const val REPO = "K0W415KI/Umbral"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    /** Página web del último release: redirige a `…/releases/tag/vX.Y.Z` y no cuenta para el límite de la API. */
    private const val WEB_LATEST = "https://github.com/$REPO/releases/latest"
    private const val TIMEOUT_MS = 8000

    /** Nombre del APK en cada release (así se publican desde la 2.2.1). */
    fun apkName(version: String) = "Umbral-$version.apk"

    /**
     * Versión a partir de la redirección de la página web (`Location: …/releases/tag/v2.2.2`). Null si no es una
     * etiqueta de versión.
     */
    fun versionFromLocation(location: String?): String? {
        val tag = location?.substringAfter("/releases/tag/", "")?.substringBefore('?')?.substringBefore('#').orEmpty()
        val v = java.net.URLDecoder.decode(tag, "UTF-8").trim().removePrefix("v").removePrefix("V")
        return v.takeIf { it.isNotEmpty() && it.first().isDigit() && it.all { c -> c.isDigit() || c == '.' } }
    }

    /** El release armado desde la página web: sin notas ni tamaño (se toma el de la descarga). */
    fun releaseFromWeb(location: String?): Release? = versionFromLocation(location)?.let { v ->
        Release(v, "https://github.com/$REPO/releases/download/v$v/${apkName(v)}", 0L, "")
    }

    /** Lee la respuesta de `releases/latest`. Null si no es un release con APK. */
    fun parseRelease(json: String): Release? {
        val o = JSONObject(json)
        if (o.optBoolean("draft") || o.optBoolean("prerelease")) return null
        val version = o.optString("tag_name").trim().removePrefix("v").removePrefix("V")
        if (version.isBlank()) return null
        val assets = o.optJSONArray("assets") ?: return null
        val apk = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
        val url = apk.optString("browser_download_url")
        if (!url.startsWith("https://")) return null
        return Release(version, url, apk.optLong("size"), o.optString("body").trim())
    }

    /** «1.10» > «1.9»; los números que faltan cuentan como 0 («1.1» == «1.1.0»). */
    fun isNewer(remote: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-', '+')
            .map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val r = parts(remote)
        val c = parts(current)
        for (i in 0 until maxOf(r.size, c.size)) {
            val d = r.getOrElse(i) { 0 } - c.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    fun currentVersion(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /**
     * El último release si es más nuevo que el instalado. Primero la API (trae notas y tamaño); si no contesta 200
     * (por ejemplo, 403/429 porque la casa agotó las 60 consultas por hora que GitHub permite sin autenticar), la
     * página web, que no tiene ese límite. Nunca tira excepción (sin red devuelve null).
     */
    suspend fun check(ctx: Context): Release? = withContext(Dispatchers.IO) {
        val r = runCatching { fromApi() }.getOrNull() ?: runCatching { fromWeb() }.getOrNull()
        r?.takeIf { isNewer(it.version, currentVersion(ctx)) }
    }

    private fun fromApi(): Release? {
        val conn = URL(LATEST).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            if (conn.responseCode != 200) return null
            return parseRelease(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    private fun fromWeb(): Release? {
        val conn = URL(WEB_LATEST).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.requestMethod = "HEAD"
            if (conn.responseCode !in 300..399) return null
            return releaseFromWeb(conn.getHeaderField("Location"))
        } finally {
            conn.disconnect()
        }
    }

    /** Baja el APK a la caché de la app informando el avance (0..1). */
    suspend fun download(ctx: Context, release: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "actualizaciones").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, "Umbral-${release.version}.apk")
        val conn = URL(release.apkUrl).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = 30_000
            if (conn.responseCode != 200) error("el servidor respondió ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: release.size
            conn.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
            if (release.size > 0 && out.length() != release.size) error("la descarga quedó incompleta")
            out
        } finally {
            conn.disconnect()
        }
    }

    /** Abre el instalador del sistema. Si falta el permiso de «apps de origen desconocido», Android lo pide. */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.archivos", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    }
}
