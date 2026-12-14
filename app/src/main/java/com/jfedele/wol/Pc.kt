package com.jfedele.wol

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Una PC configurada.
 * @param host       Dirección destino del magic packet. Vacío = broadcast de la red Wi-Fi actual.
 *                   Para encender desde afuera: tu IP pública / DDNS con port forwarding UDP.
 * @param port       Puerto UDP (9 es el estándar, a veces 7).
 * @param checkHost  IP de la PC para verificar si está prendida (opcional).
 * @param checkPort  Puerto TCP que la PC tiene abierto cuando está prendida (3389 RDP, 445 SMB, 22 SSH...).
 * @param monitor    Vínculo con «Monitor del sistema» en esa PC, para ver su estado (opcional).
 * @param centralId  Id de esta PC en la Central vinculada, para encenderla y verla desde afuera (opcional).
 */
data class Pc(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mac: String,
    val host: String = "",
    val port: Int = 9,
    val checkHost: String = "",
    val checkPort: Int = 3389,
    val monitor: MonitorLink? = null,
    val centralId: String? = null,
)

class PcRepository(context: Context) {
    private val prefs = context.getSharedPreferences("wol", Context.MODE_PRIVATE)

    fun load(): List<Pc> {
        val raw = prefs.getString("pcs", null) ?: return emptyList()
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Pc(
                id = o.getString("id"),
                name = o.getString("name"),
                mac = o.getString("mac"),
                host = o.optString("host", ""),
                port = o.optInt("port", 9),
                checkHost = o.optString("checkHost", ""),
                checkPort = o.optInt("checkPort", 3389),
                monitor = MonitorLink.fromJson(o.optJSONObject("monitor")),
                centralId = o.optString("centralId", "").ifBlank { null },
            )
        }
    }

    fun save(pcs: List<Pc>) {
        val arr = JSONArray()
        pcs.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id).put("name", it.name).put("mac", it.mac)
                    .put("host", it.host).put("port", it.port)
                    .put("checkHost", it.checkHost).put("checkPort", it.checkPort)
                    .apply { it.monitor?.let { m -> put("monitor", m.toJson()) } }
                    .apply { it.centralId?.let { c -> put("centralId", c) } }
            )
        }
        prefs.edit().putString("pcs", arr.toString()).apply()
    }

    fun loadCentral(): CentralLink? =
        prefs.getString("central", null)?.let { runCatching { CentralLink.fromJson(JSONObject(it)) }.getOrNull() }

    fun saveCentral(link: CentralLink?) {
        prefs.edit().apply { if (link == null) remove("central") else putString("central", link.toJson().toString()) }.apply()
    }

    /** Sesión de administración de la Central guardada con «Recordar en este celular» (null si venció o no hay). */
    fun loadCentralSession(): String? {
        val vence = prefs.getLong("centralSesionVence", 0L)
        if (vence <= System.currentTimeMillis()) return null
        return prefs.getString("centralSesion", null)
    }

    fun saveCentralSession(token: String?, vence: Long = 0L) {
        prefs.edit().apply {
            if (token == null) { remove("centralSesion"); remove("centralSesionVence") }
            else { putString("centralSesion", token); putLong("centralSesionVence", vence) }
        }.apply()
    }
}
