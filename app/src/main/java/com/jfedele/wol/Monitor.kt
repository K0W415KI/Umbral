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
 * Conexión con «Monitor del sistema» (app de Windows), que comparte el estado del equipo en la red local.
 * @param hosts  Direcciones del equipo, en el orden en que se prueban (la que respondió última va primero).
 * @param key    Clave que se manda como `Authorization: Bearer`.
 */
data class MonitorLink(val hosts: List<String>, val port: Int, val key: String) {
    fun toJson(): JSONObject = JSONObject()
        .put("hosts", JSONArray(hosts)).put("port", port).put("key", key)

    companion object {
        fun fromJson(o: JSONObject?): MonitorLink? {
            if (o == null) return null
            val arr = o.optJSONArray("hosts") ?: return null
            val hosts = (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
            val key = o.optString("key", "")
            if (hosts.isEmpty() || key.isBlank()) return null
            return MonitorLink(hosts, o.optInt("port", Monitor.DEFAULT_PORT), key)
        }
    }
}

/** Lo que trae el código QR del Monitor: `wolmon://vincular?v=1&n=<equipo>&h=<ip,ip>&p=<puerto>&k=<clave>&m=<MAC>`. */
data class Vinculo(val name: String, val mac: String?, val link: MonitorLink)

// ---- Respuesta de GET /api/v1/estado (versión 1) ----

data class Gpu(val name: String, val integrated: Boolean, val load: Double?, val temp: Double?)
data class Battery(val percent: Int, val pluggedIn: Boolean)
data class Disk(val name: String, val drives: List<String>, val free: Long, val total: Long, val temp: Double?, val failing: Boolean) {
    val usedFraction: Float get() = if (total <= 0) 0f else ((total - free).toFloat() / total).coerceIn(0f, 1f)
}
data class AppUse(val name: String, val cpu: Double?, val memory: Long)
enum class Level { INFO, WARNING, CRITICAL }
data class Incident(val id: String, val type: String, val level: Level, val since: String, val title: String, val detail: String, val cause: String?)
data class Series(val stepSec: Int, val cpu: List<Double?>, val ram: List<Double?>, val temp: List<Double?>, val gpu: List<Double?>)

data class Estado(
    val equipo: String,
    val version: String,
    val time: String,
    val learning: Pair<Int, Int>?,
    val hasReading: Boolean,
    val cpu: Double?,
    val cpuTemp: Double?,
    val power: Double?,
    val ghz: Double?,
    val pressure: String?,
    val ramUsed: Long?,
    val ramTotal: Long?,
    val gpus: List<Gpu>,
    val battery: Battery?,
    val disks: List<Disk>,
    val apps: List<AppUse>,
    val incidents: List<Incident>,
    val series: Series,
) {
    val ramPercent: Double?
        get() = if (ramUsed == null || ramTotal == null || ramTotal <= 0) null else ramUsed * 100.0 / ramTotal

    /** La placa de video que más trabaja (la dedicada si empatan). */
    val mainGpu: Gpu? get() = gpus.sortedWith(compareBy({ -(it.load ?: -1.0) }, { it.integrated })).firstOrNull()

    val worstLevel: Level? get() = incidents.maxOfOrNull { it.level }
}

sealed interface MonitorResult {
    data class Ok(val estado: Estado, val host: String) : MonitorResult
    /** La clave no sirve más: en el equipo tocaron «Cambiar clave». */
    data object Unauthorized : MonitorResult
    /** Ninguna dirección respondió (equipo apagado, otra red o el Monitor cerrado). */
    data object Unreachable : MonitorResult
}

object Monitor {
    const val DEFAULT_PORT = 47811
    private const val TIMEOUT_MS = 2500

    fun parseVinculo(raw: String): Vinculo? {
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("wolmon", true) || !uri.host.equals("vincular", true)) return null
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
        val mac = q["m"]?.takeIf { WakeOnLan.isValidMac(it) }?.let { WakeOnLan.normalizeMac(it) }
        val name = q["n"].orEmpty().ifBlank { hosts.first() }
        return Vinculo(name, mac, MonitorLink(hosts, port, key))
    }

    fun parseEstado(json: String): Estado {
        val o = JSONObject(json)
        val cpu = o.optJSONObject("cpu")
        val mem = o.optJSONObject("memoria")
        val learn = o.optJSONObject("aprendiendo")
        val serie = o.optJSONObject("serie")
        return Estado(
            equipo = o.optString("equipo", ""),
            version = o.optString("version", ""),
            time = o.optString("hora", ""),
            learning = learn?.let { it.optInt("dia") to it.optInt("de") },
            hasReading = !o.isNull("lectura") && o.has("lectura"),
            cpu = cpu?.dbl("uso"),
            cpuTemp = cpu?.dbl("temp"),
            power = cpu?.dbl("potencia"),
            ghz = cpu?.dbl("ghz"),
            pressure = cpu?.optString("presion")?.ifBlank { null },
            ramUsed = mem?.lng("usada"),
            ramTotal = mem?.lng("total"),
            gpus = o.optJSONArray("gpus").objects().map {
                Gpu(it.optString("nombre"), it.optBoolean("integrada"), it.dbl("carga"), it.dbl("temp"))
            },
            battery = o.optJSONObject("bateria")?.let { Battery(it.optInt("porcentaje"), it.optBoolean("enchufada")) },
            disks = o.optJSONArray("discos").objects().map {
                Disk(
                    it.optString("nombre"),
                    it.optJSONArray("unidades").strings(),
                    it.optLong("libre"), it.optLong("total"), it.dbl("temp"), it.optBoolean("fallo"),
                )
            },
            apps = o.optJSONArray("apps").objects().map {
                AppUse(it.optString("nombre"), it.dbl("cpu"), it.optLong("memoria"))
            },
            incidents = o.optJSONArray("incidentes").objects().map {
                Incident(
                    id = it.optString("id"),
                    type = it.optString("tipo"),
                    level = when (it.optString("nivel")) {
                        "critico" -> Level.CRITICAL
                        "advertencia" -> Level.WARNING
                        else -> Level.INFO
                    },
                    since = it.optString("desde"),
                    title = it.optString("titulo"),
                    detail = it.optString("dato"),
                    cause = if (it.isNull("causa")) null else it.optString("causa").ifBlank { null },
                )
            },
            series = Series(
                stepSec = serie?.optInt("pasoSeg", 30) ?: 30,
                cpu = serie?.optJSONArray("cpu").doubles(),
                ram = serie?.optJSONArray("ram").doubles(),
                temp = serie?.optJSONArray("temp").doubles(),
                gpu = serie?.optJSONArray("gpu").doubles(),
            ),
        )
    }

    /** Pide el estado probando cada dirección. Nunca tira excepción. */
    suspend fun fetch(link: MonitorLink): MonitorResult = withContext(Dispatchers.IO) {
        for (host in link.hosts) {
            val url = runCatching { URL("http", host, link.port, "/api/v1/estado") }.getOrNull() ?: continue
            val conn = runCatching { url.openConnection() as HttpURLConnection }.getOrNull() ?: continue
            try {
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.useCaches = false
                conn.setRequestProperty("Authorization", "Bearer ${link.key}")
                conn.setRequestProperty("Accept", "application/json")
                when (conn.responseCode) {
                    200 -> {
                        val body = conn.inputStream.bufferedReader().use { it.readText() }
                        return@withContext MonitorResult.Ok(parseEstado(body), host)
                    }
                    401 -> return@withContext MonitorResult.Unauthorized
                    else -> continue
                }
            } catch (_: Exception) {
                continue
            } finally {
                conn.disconnect()
            }
        }
        MonitorResult.Unreachable
    }
}

private fun JSONObject.dbl(k: String): Double? =
    if (!has(k) || isNull(k)) null else optDouble(k).takeIf { !it.isNaN() && !it.isInfinite() }

private fun JSONObject.lng(k: String): Long? = if (!has(k) || isNull(k)) null else optLong(k)

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until length()).map { optString(it) }

private fun JSONArray?.doubles(): List<Double?> =
    if (this == null) emptyList()
    else (0 until length()).map { if (isNull(it)) null else optDouble(it).takeIf { d -> !d.isNaN() } }

/** «12,4 GB» / «512 MB», con coma decimal. */
fun formatBytes(bytes: Long): String {
    val gb = bytes / 1_073_741_824.0
    return if (gb >= 1) {
        if (gb >= 100) "%.0f GB".format(gb) else "%.1f GB".format(gb).replace('.', ',')
    } else "%.0f MB".format(bytes / 1_048_576.0)
}

fun formatPct(v: Double?): String = if (v == null) "—" else "%.0f %%".format(v)
fun formatTemp(v: Double?): String = if (v == null) "—" else "%.0f °C".format(v)
