package com.jfedele.wol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder

/**
 * Vínculo con la app «Central», un celular que queda en casa: desde afuera (por Tailscale) enciende las PC
 * y consulta su Monitor del sistema.
 * @param hosts Direcciones de la Central en el orden en que se prueban (la que respondió última va primero).
 */
data class CentralLink(val name: String, val hosts: List<String>, val port: Int, val key: String) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("hosts", JSONArray(hosts)).put("port", port).put("key", key)

    companion object {
        fun fromJson(o: JSONObject?): CentralLink? {
            if (o == null) return null
            val arr = o.optJSONArray("hosts") ?: return null
            val hosts = (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
            val key = o.optString("key", "")
            if (hosts.isEmpty() || key.isBlank()) return null
            return CentralLink(o.optString("name", "Central"), hosts, o.optInt("port", Central.DEFAULT_PORT), key)
        }
    }
}

/** Una PC según la Central. [on] es null si la Central no tiene cómo saber si está prendida. */
data class CentralPc(val id: String, val name: String, val mac: String, val on: Boolean?, val hasMonitor: Boolean)

/** Detalle de una PC: el estado del Monitor si respondió, o el motivo por el que no. */
data class CentralDetail(val on: Boolean?, val estado: Estado?, val keyIssue: Boolean)

sealed interface CentralResult<out T> {
    data class Ok<T>(val value: T, val host: String) : CentralResult<T>
    /** La clave no sirve más: en la Central tocaron «Cambiar clave». */
    data object Unauthorized : CentralResult<Nothing>
    /** Ninguna dirección respondió (Central apagada, sin Tailscale o sin internet). */
    data object Unreachable : CentralResult<Nothing>
}

object Central {
    const val DEFAULT_PORT = 47812
    private const val TIMEOUT_MS = 3500

    /** QR de la Central: `wolcentral://vincular?v=1&n=<nombre>&h=<ip,ip>&p=<puerto>&k=<clave>`. */
    fun parseLink(raw: String): CentralLink? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("wolcentral", true) || !uri.host.equals("vincular", true)) return null
        val q = (uri.rawQuery ?: return null).split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null
            else URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()
        if ((q["v"]?.toIntOrNull() ?: return null) != 1) return null
        val hosts = q["h"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val port = q["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_PORT
        val key = q["k"].orEmpty()
        if (hosts.isEmpty() || key.length < 16) return null
        return CentralLink(q["n"].orEmpty().ifBlank { "Central" }, hosts, port, key)
    }

    fun parsePcs(json: String): List<CentralPc> {
        val arr = JSONObject(json).optJSONArray("equipos") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map {
            CentralPc(
                id = it.getString("id"), name = it.optString("nombre"), mac = it.optString("mac"),
                on = if (it.isNull("encendida")) null else it.optBoolean("encendida"),
                hasMonitor = it.optBoolean("monitor"),
            )
        }
    }

    fun parseDetail(json: String): CentralDetail {
        val o = JSONObject(json)
        return CentralDetail(
            on = if (o.isNull("encendida")) null else o.optBoolean("encendida"),
            estado = o.optJSONObject("estado")?.let { runCatching { Monitor.parseEstado(it.toString()) }.getOrNull() },
            keyIssue = o.optString("problema") == "clave_monitor",
        )
    }

    suspend fun pcs(link: CentralLink): CentralResult<List<CentralPc>> =
        request(link, "GET", "/api/v1/equipos") { parsePcs(it) }

    suspend fun detail(link: CentralLink, id: String): CentralResult<CentralDetail> =
        request(link, "GET", "/api/v1/equipos/$id") { parseDetail(it) }

    suspend fun wake(link: CentralLink, id: String): CentralResult<Unit> =
        request(link, "POST", "/api/v1/equipos/$id/encender") { }

    /** Prueba cada dirección de la Central. Nunca tira excepción. */
    private suspend fun <T> request(link: CentralLink, method: String, path: String, parse: (String) -> T): CentralResult<T> =
        withContext(Dispatchers.IO) {
            for (host in link.hosts) {
                val url = runCatching { URL("http", host, link.port, path) }.getOrNull() ?: continue
                val conn = runCatching { url.openConnection() as HttpURLConnection }.getOrNull() ?: continue
                try {
                    conn.connectTimeout = TIMEOUT_MS
                    conn.readTimeout = 10_000          // la Central consulta a la PC antes de responder
                    conn.useCaches = false
                    conn.requestMethod = method
                    conn.setRequestProperty("Authorization", "Bearer ${link.key}")
                    conn.setRequestProperty("Accept", "application/json")
                    if (method == "POST") { conn.doOutput = true; conn.setFixedLengthStreamingMode(0); conn.outputStream.close() }
                    when (conn.responseCode) {
                        200, 202 -> {
                            val body = conn.inputStream.bufferedReader().use { it.readText() }
                            return@withContext CentralResult.Ok(parse(body), host)
                        }
                        401 -> return@withContext CentralResult.Unauthorized
                        else -> continue
                    }
                } catch (_: Exception) {
                    continue
                } finally {
                    conn.disconnect()
                }
            }
            CentralResult.Unreachable
        }
}
