package com.jfedele.camaras

import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import javax.net.SocketFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Por dónde se llega a la cámara. */
sealed interface Ruta {
    /** En casa: directo a la cámara. */
    data object Directa : Ruta
    /** Afuera: por la Central, en [host] (normalmente su IP de Tailscale). */
    data class PorCentral(val host: String) : Ruta
    /** No hay forma: ni la cámara ni la Central responden (o la cámara no está compartida con la Central). */
    data class SinCamino(val motivo: String) : Ruta
}

/**
 * Decide la ruta a una cámara y arma lo necesario para el video y el PTZ. Primero prueba directo (en casa responde en
 * milisegundos); si no, la Central. Recuerda la decisión unos segundos para no probar en cada pedido.
 */
class Conexion(val camara: Camara, private val central: AccesoCentral?) {
    private var ultima: Ruta? = null
    private var cuando = 0L

    suspend fun ruta(forzar: Boolean = false): Ruta {
        val vigente = ultima
        if (!forzar && vigente != null && vigente !is Ruta.SinCamino && System.currentTimeMillis() - cuando < 20_000) return vigente
        val r = elegir()
        ultima = r
        cuando = System.currentTimeMillis()
        return r
    }

    private suspend fun elegir(): Ruta = withContext(Dispatchers.IO) {
        if (responde(camara.host, camara.puertoRtsp, 800)) return@withContext Ruta.Directa
        val c = central ?: return@withContext Ruta.SinCamino("No se llega a la cámara. Desde afuera hace falta estar vinculado con la Central.")
        val host = c.hosts.firstOrNull { responde(it, c.pasarela, 2500) }
            ?: return@withContext Ruta.SinCamino("No se llega ni a la cámara ni a la Central. ¿Tailscale está conectado?")
        Ruta.PorCentral(host)
    }

    /** Fábrica de sockets para el RTSP según la ruta (null = conexión normal, directa). */
    fun fabrica(r: Ruta): SocketFactory? = when (r) {
        is Ruta.PorCentral -> FabricaPasarela(r.host, central!!.pasarela, camara.id, central.clave)
        else -> null
    }

    /** Manda un sobre SOAP al servicio ONVIF por la ruta que corresponda. Devuelve (código HTTP, texto). */
    suspend fun onvif(servicio: String, sobre: String): Pair<Int, String> = when (val r = ruta()) {
        Ruta.Directa -> directo(servicio, sobre)
        is Ruta.PorCentral -> {
            val c = central!!
            val resp = Http.pedir(
                r.host, c.puerto, "/api/v1/camaras/${camara.id}/onvif/$servicio", c.clave,
                "POST", sobre, "application/soap+xml; charset=utf-8",
            )
            // Un 401 en JSON es de la Central (su clave); uno en SOAP es de la cámara (usuario/contraseña de Thingino).
            if (resp.codigo == 401 && resp.tipo.contains("json")) throw CentralError("Central: ya no reconoce este celular", clave = true)
            if (resp.codigo == 502) throw CentralError("Central: la cámara no le responde en casa")
            if (resp.codigo == 404 && resp.tipo.contains("json")) throw CentralError("Central: esta cámara ya no está dada de alta")
            resp.codigo to resp.texto
        }
        is Ruta.SinCamino -> throw OnvifError(r.motivo)
    }

    private suspend fun directo(servicio: String, sobre: String): Pair<Int, String> = withContext(Dispatchers.IO) {
        val con = URL(camara.urlOnvif(servicio)).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 4000
            con.readTimeout = 6000
            con.requestMethod = "POST"
            con.doOutput = true
            con.setRequestProperty("Content-Type", "application/soap+xml; charset=utf-8")
            con.outputStream.use { it.write(sobre.toByteArray(Charsets.UTF_8)) }
            val codigo = con.responseCode
            val texto = (if (codigo in 200..299) con.inputStream else con.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            codigo to texto
        } finally {
            con.disconnect()
        }
    }

    private fun responde(host: String, puerto: Int, timeoutMs: Int): Boolean =
        runCatching { Socket().use { it.connect(InetSocketAddress(host, puerto), timeoutMs) }; true }.getOrDefault(false)
}
