package com.jfedele.wol

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/** Lo que anuncia la Central en el Wi-Fi (NSD `_wolcentral._tcp`): su nombre, puerto e IP de Tailscale. */
data class AnuncioCentral(val nombre: String, val puerto: Int, val tailscale: String?)

sealed interface ResultadoVinculo {
    data class Ok(val link: CentralLink) : ResultadoVinculo
    /** La Central es anterior a la 1.3.0 (no tiene vínculo automático): hace falta el QR. */
    data object CentralVieja : ResultadoVinculo
    /** El vínculo automático es sólo por Tailscale y este celular no llega por ahí (¿Tailscale apagado?). */
    data object SinTailscale : ResultadoVinculo
    /** La casa ya tiene miembros (Central 1.7+): se entra con una invitación de un administrador. */
    data object NecesitaInvitacion : ResultadoVinculo
    data class Error(val detalle: String) : ResultadoVinculo
}

/**
 * Vínculo automático con la Central, sin QR (Central 1.3.0 o posterior):
 *  1. En el Wi-Fi de casa se busca su anuncio NSD, que trae la IP de Tailscale (`ts`).
 *  2. Por Tailscale se pide `POST /api/v1/vincular` con `X-Central-App: wol`; la Central devuelve una clave propia
 *     para este celular (revocable desde su panel) y sus direcciones.
 */
object BuscarCentral {
    const val TIPO = "_wolcentral._tcp."

    /** Busca el anuncio en el Wi-Fi durante [esperaMs]. Null si no aparece (fuera de casa o Central vieja). */
    suspend fun buscar(context: Context, esperaMs: Long = 6000): AnuncioCentral? {
        val nsd = context.applicationContext.getSystemService(NsdManager::class.java) ?: return null
        val encontrado = withTimeoutOrNull(esperaMs) {
            suspendCancellableCoroutine { cont ->
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(serviceType: String) {}
                    override fun onDiscoveryStopped(serviceType: String) {}
                    override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { if (cont.isActive) cont.resume(null) }
                    override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                    override fun onServiceLost(info: NsdServiceInfo) {}
                    override fun onServiceFound(info: NsdServiceInfo) {
                        if (!cont.isActive) return
                        if (!info.serviceType.startsWith("_wolcentral._tcp")) return
                        resolver(nsd, info) { r -> if (cont.isActive && r != null) cont.resume(r) }
                    }
                }
                runCatching { nsd.discoverServices(TIPO, NsdManager.PROTOCOL_DNS_SD, listener) }
                    .onFailure { if (cont.isActive) cont.resume(null) }
                cont.invokeOnCancellation { runCatching { nsd.stopServiceDiscovery(listener) } }
            }
        }
        return encontrado
    }

    @Suppress("DEPRECATION")
    private fun resolver(nsd: NsdManager, info: NsdServiceInfo, listo: (AnuncioCentral?) -> Unit) {
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(i: NsdServiceInfo, errorCode: Int) = listo(null)
            override fun onServiceResolved(i: NsdServiceInfo) {
                val txt = i.attributes.mapValues { (_, v) -> v?.toString(Charsets.UTF_8).orEmpty() }
                if (txt["v"] != "1") return listo(null)
                val ts = txt["ts"]?.takeIf { esTailscale(it) }
                listo(AnuncioCentral(txt["n"].orEmpty().ifBlank { i.serviceName }, i.port, ts))
            }
        })
    }

    fun esTailscale(ip: String): Boolean {
        val p = ip.split('.').mapNotNull { it.toIntOrNull() }
        return p.size == 4 && p[0] == 100 && p[1] in 64..127
    }

    /** Pide la clave propia por Tailscale. */
    suspend fun vincular(host: String, puerto: Int): ResultadoVinculo = withContext(Dispatchers.IO) {
        val c = runCatching { URL("http", host, puerto, "/api/v1/vincular").openConnection() as HttpURLConnection }
            .getOrElse { return@withContext ResultadoVinculo.Error("dirección inválida") }
        try {
            c.connectTimeout = 5000
            c.readTimeout = 10_000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("X-Central-App", "wol")
            c.setRequestProperty("Content-Type", "application/json")
            val cuerpo = JSONObject().put("dispositivo", "${Build.MANUFACTURER} ${Build.MODEL}".trim()).toString().toByteArray()
            c.setFixedLengthStreamingMode(cuerpo.size)
            c.outputStream.use { it.write(cuerpo) }
            val codigo = c.responseCode
            val texto = (if (codigo < 400) c.inputStream else c.errorStream)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            when (codigo) {
                201 -> parseVinculo(texto)?.let { ResultadoVinculo.Ok(it) } ?: ResultadoVinculo.Error("respuesta inesperada")
                // En las Centrales anteriores a la 1.3.0 la ruta no existe y pide clave.
                401, 404 -> ResultadoVinculo.CentralVieja
                403 -> if (texto.contains("necesita_invitacion")) ResultadoVinculo.NecesitaInvitacion else ResultadoVinculo.SinTailscale
                429 -> ResultadoVinculo.Error("demasiados intentos: esperá un minuto")
                else -> ResultadoVinculo.Error("la Central respondió $codigo")
            }
        } catch (e: Exception) {
            ResultadoVinculo.SinTailscale
        } finally {
            c.disconnect()
        }
    }

    /** `{clave, central:{nombre, hosts, puerto}}` → vínculo con las direcciones de Tailscale primero. */
    fun parseVinculo(json: String): CentralLink? = runCatching {
        val o = JSONObject(json)
        val c = o.getJSONObject("central")
        val hosts = (c.optJSONArray("hosts") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } }
            .sortedBy { if (esTailscale(it)) 0 else 1 }
        val clave = o.getString("clave")
        if (hosts.isEmpty() || clave.length < 16) return null
        CentralLink(
            c.optString("nombre", "Central"), hosts, c.optInt("puerto", Central.DEFAULT_PORT), clave,
            c.optInt("pasarela", Central.DEFAULT_PASARELA),
            o.optString("claveAvisos", "").ifBlank { null },
        )
    }.getOrNull()

    /** Busca y se vincula. Null si no hay anuncio en este Wi-Fi. */
    suspend fun buscarYVincular(context: Context): ResultadoVinculo? {
        val a = buscar(context) ?: return null
        val ts = a.tailscale ?: return ResultadoVinculo.SinTailscale
        return vincular(ts, a.puerto)
    }
}
