package com.jfedele.camaras

import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/*
 * Lo que el módulo necesita de la app que lo contiene. El módulo no se vincula ni busca la Central: eso lo hace la app
 * (un solo vínculo para todo el ecosistema). La app le da las cámaras y, para verlas desde afuera, el acceso a la Central.
 */

/** Cómo llegar a la Central: direcciones (Tailscale primero), puerto de la API, puerto de la pasarela y clave de dispositivo. */
data class AccesoCentral(
    val hosts: List<String>,
    val puerto: Int,
    val pasarela: Int,
    val clave: String,
) {
    /** Para registros: sin la clave. */
    override fun toString() = "AccesoCentral($hosts, $puerto, $pasarela)"
}

/** Lo que devuelve [FuenteCamaras.camaras]. */
sealed interface ResultadoCamaras {
    /** [aviso]: algo a contar sin bloquear (por ejemplo, que la Central no respondió y se usa lo último conocido). */
    data class Lista(val camaras: List<Camara>, val aviso: String? = null) : ResultadoCamaras
    /** No hay cámaras para mostrar y hay que decir por qué. */
    data class Problema(val mensaje: String) : ResultadoCamaras
}

/** La implementa la app: de dónde salen las cámaras (normalmente `GET /api/v1/camaras` de la Central). */
interface FuenteCamaras {
    suspend fun camaras(): ResultadoCamaras

    /** Acceso a la Central para ver desde afuera (pasarela y PTZ por su API). Null = sólo directo, en casa. */
    val acceso: AccesoCentral?
}

/** Lee la respuesta de `GET /api/v1/camaras` de la Central (con clave de dispositivo trae host y credenciales). */
object CamarasJson {
    /** Null si la respuesta no trae direcciones/credenciales (clave vieja o Central anterior a la 1.3). */
    fun leer(texto: String): List<Camara>? {
        val o = runCatching { JSONObject(texto) }.getOrNull() ?: return null
        val a = o.optJSONArray("camaras") ?: return emptyList()
        val lista = mutableListOf<Camara>()
        for (i in 0 until a.length()) {
            val c = a.getJSONObject(i)
            val host = c.optString("host").takeIf { it.isNotEmpty() } ?: return null
            val id = c.optString("id").takeIf { it.isNotEmpty() } ?: continue
            val tipo = if (c.optString("tipo") == Camara.DAHUA) Camara.DAHUA else Camara.THINGINO
            lista += Camara(
                id = id,
                nombre = c.optString("nombre", "Cámara"),
                host = host,
                usuario = c.optString("usuario").ifEmpty { if (tipo == Camara.DAHUA) "admin" else "thingino" },
                contrasena = c.optString("contrasena", ""),
                puertoRtsp = c.optInt("puertoRtsp", 554),
                puertoOnvif = c.optInt("puertoOnvif", 80),
                tipo = tipo,
            )
        }
        return lista
    }
}

class CentralError(mensaje: String, val clave: Boolean = false) : IOException(mensaje)

/** HTTP mínimo. Conexiones comunes (sin atarlas al Wi-Fi: con Tailscale activo Android no lo permite). */
internal object Http {
    class Resp(val codigo: Int, val tipo: String, val texto: String)

    suspend fun pedir(
        host: String, puerto: Int, ruta: String, clave: String?,
        metodo: String = "GET", cuerpo: String? = null, tipo: String = "application/json",
    ): Resp = withContext(Dispatchers.IO) {
        val h = if (host.contains(':')) "[$host]" else host
        val con = URL("http://$h:$puerto$ruta").openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 4000
            con.readTimeout = 8000
            con.requestMethod = metodo
            clave?.let { con.setRequestProperty("Authorization", "Bearer $it") }
            if (cuerpo != null) {
                con.doOutput = true
                con.setRequestProperty("Content-Type", tipo)
                con.outputStream.use { it.write(cuerpo.toByteArray(Charsets.UTF_8)) }
            }
            val codigo = con.responseCode
            val texto = (if (codigo in 200..299) con.inputStream else con.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            Resp(codigo, con.contentType.orEmpty(), texto)
        } finally {
            con.disconnect()
        }
    }
}

/**
 * Fábrica de sockets para Media3: en vez de conectar a la cámara, conecta a la pasarela de la Central, se presenta
 * (`CAMARA/1 <id> <clave>`) y, si responde `OK`, entrega el socket; desde ahí es RTSP de punta a punta.
 */
class FabricaPasarela(
    private val host: String,
    private val puerto: Int,
    private val camaraId: String,
    private val clave: String,
) : javax.net.SocketFactory() {
    private fun abrir(): Socket {
        val s = Socket()
        try {
            s.connect(InetSocketAddress(host, puerto), 5000)
            s.soTimeout = 6000
            s.tcpNoDelay = true
            s.getOutputStream().apply { write("CAMARA/1 $camaraId $clave\r\n".toByteArray(Charsets.US_ASCII)); flush() }
            // Byte a byte: lo que venga después del OK ya es RTSP y no hay que consumirlo.
            val linea = StringBuilder()
            val entrada = s.getInputStream()
            while (linea.length < 256) {
                val b = entrada.read()
                if (b < 0 || b == '\n'.code) break
                linea.append(b.toChar())
            }
            val r = linea.toString().trimEnd('\r')
            if (r != "OK") throw CentralError(motivo(r.removePrefix("ERROR ")), clave = r == "ERROR clave")
            s.soTimeout = 0
            return s
        } catch (e: IOException) {
            runCatching { s.close() }
            throw e
        }
    }

    private fun motivo(m: String) = when (m) {
        "clave" -> "Central: ya no reconoce este celular"
        "camara_desconocida" -> "Central: esta cámara ya no está dada de alta"
        "sin_respuesta" -> "Central: la cámara no le responde en casa"
        "ocupada" -> "Central: demasiadas conexiones a la vez"
        "demasiados_intentos" -> "Central: bloqueó por intentos fallidos, esperá un minuto"
        "" -> "Central: cortó la conexión"
        else -> "Central: $m"
    }

    override fun createSocket(host: String?, port: Int): Socket = abrir()
    override fun createSocket(host: String?, port: Int, localHost: java.net.InetAddress?, localPort: Int): Socket = abrir()
    override fun createSocket(host: java.net.InetAddress?, port: Int): Socket = abrir()
    override fun createSocket(address: java.net.InetAddress?, port: Int, localAddress: java.net.InetAddress?, localPort: Int): Socket = abrir()
}
