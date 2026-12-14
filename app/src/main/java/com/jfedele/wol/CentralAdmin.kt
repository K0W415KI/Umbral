package com.jfedele.wol

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

// ---- Lo que devuelve la API de administración de la Central (ver README de Central-Android) ----

/** Un equipo tal como lo guarda la Central. La clave de su Monitor nunca sale de la Central. */
data class AdminEquipo(
    val id: String, val nombre: String, val mac: String, val ip: String, val puerto: Int, val conMonitor: Boolean,
)

data class AdminBateria(val nivel: Int?, val enchufada: Boolean, val temperatura: Double?, val salud: String)

data class AdminSalud(
    val sinRestriccionBateria: Boolean, val tailscale: Boolean, val wifi: Boolean,
    val senalWifi: Int?, val desbloqueado: Boolean, val encendidoDesde: Long?,
)

data class AdminAcceso(val hora: Long, val ip: String, val tailscale: Boolean, val metodo: String, val ruta: String, val panel: Boolean)

data class AdminInfo(
    val nombre: String, val android: String, val version: String, val puerto: Int,
    val direcciones: List<String>, val activaDesde: Long,
    val bateria: AdminBateria?, val salud: AdminSalud, val accesos: List<AdminAcceso>,
) {
    /** Lo que puede dejar a la Central sin atender, de lo más grave a lo menos. `true` = grave. */
    fun problemas(): List<Pair<Boolean, String>> = buildList {
        if (!salud.desbloqueado) add(true to "El celular se reinició y nadie puso el PIN: Tailscale no arranca hasta desbloquearlo.")
        if (!salud.tailscale) add(true to "Tailscale no está conectado: desde afuera no se llega a la Central.")
        if (!salud.wifi) add(true to "No está en el Wi-Fi de casa: no puede encender las PC.")
        if (!salud.sinRestriccionBateria) add(true to "Android puede cortarla para ahorrar batería.")
        bateria?.let { b ->
            if (!b.enchufada) add(false to "Está desenchufada.")
            if (b.temperatura != null && b.temperatura >= 40) add(false to "La batería está a %.1f °C.".format(b.temperatura))
            if (b.salud != "buena" && b.salud != "desconocida") add(true to "Batería ${b.salud}: revisala (si se infla, desenchufala).")
        }
        salud.senalWifi?.let { if (it < -80) add(false to "La señal del Wi-Fi es muy débil.") }
    }
}

sealed interface AdminResult<out T> {
    data class Ok<T>(val value: T) : AdminResult<T>
    /** La Central respondió con un error; [detalle] viene listo para mostrar. */
    data class Error(val codigo: Int, val detalle: String) : AdminResult<Nothing>
    /** No hay sesión o venció (o la contraseña cambió): hay que entrar de nuevo. */
    data object SinSesion : AdminResult<Nothing>
    /** Ninguna dirección de la Central respondió. */
    data object Unreachable : AdminResult<Nothing>
}

/**
 * Cliente de la API de administración de la Central. Entra con usuario y contraseña y usa el token de sesión;
 * la clave del vínculo (la que usa WOL para encender y ver el estado) no alcanza para administrar.
 * @param link     Vínculo con la Central (direcciones y puerto).
 * @param onHost   Se llama con la dirección que respondió, para probarla primero la próxima vez.
 */
class CentralAdmin(
    private val link: () -> CentralLink,
    var token: String? = null,
    private val onHost: (String) -> Unit = {},
) {
    suspend fun hayUsuario(): AdminResult<Boolean> =
        pedir("GET", "/api/v1/sesion", conSesion = false).map { JSONObject(it.texto()).optBoolean("hayUsuario") }

    /** Devuelve el token y su vencimiento, y lo deja como sesión de este cliente. */
    suspend fun entrar(usuario: String, contrasena: String, recordar: Boolean): AdminResult<Pair<String, Long>> {
        val cuerpo = JSONObject().put("usuario", usuario.trim()).put("contrasena", contrasena).put("recordar", recordar)
        return when (val r = pedir("POST", "/api/v1/sesion", cuerpo, conSesion = false)) {
            is AdminResult.Ok -> {
                val o = JSONObject(r.value.texto())
                token = o.getString("token")
                AdminResult.Ok<Pair<String, Long>>(o.getString("token") to o.optLong("vence"))
            }
            AdminResult.SinSesion -> AdminResult.Error(401, "Usuario o contraseña incorrectos.")
            is AdminResult.Error -> if (r.codigo == 409) AdminResult.Error(409, "Todavía no hay usuario: crealo con el código de la Central.") else r
            AdminResult.Unreachable -> AdminResult.Unreachable
        }
    }

    suspend fun info(): AdminResult<AdminInfo> = pedir("GET", "/api/v1/admin/central").map { parseInfo(it.texto()) }
    suspend fun equipos(): AdminResult<List<AdminEquipo>> = pedir("GET", "/api/v1/admin/equipos").map { parseEquipos(it.texto()) }
    suspend fun usuario(): AdminResult<String?> =
        pedir("GET", "/api/v1/admin/usuario").map { JSONObject(it.texto()).let { o -> if (o.isNull("usuario")) null else o.getString("usuario") } }

    /** Alta (id null) o cambios de un equipo. */
    suspend fun guardar(id: String?, nombre: String, mac: String, ip: String, puerto: Int): AdminResult<AdminEquipo> {
        val cuerpo = JSONObject().put("nombre", nombre).put("mac", mac).put("ip", ip).put("puerto", puerto)
        val r = if (id == null) pedir("POST", "/api/v1/admin/equipos", cuerpo) else pedir("PUT", "/api/v1/admin/equipos/$id", cuerpo)
        return r.map { parseEquipo(JSONObject(it.texto())) }
    }

    /** Alta con el enlace `wolmon://` del QR del Monitor (la Central guarda su clave). */
    suspend fun agregarDesdeMonitor(enlace: String): AdminResult<AdminEquipo> =
        pedir("POST", "/api/v1/admin/equipos", JSONObject().put("enlace", enlace)).map { parseEquipo(JSONObject(it.texto())) }

    suspend fun quitar(id: String): AdminResult<Unit> = pedir("DELETE", "/api/v1/admin/equipos/$id").map { }
    suspend fun qrVinculo(): AdminResult<ByteArray> = pedir("GET", "/api/v1/admin/vinculo.png").map { it.datos }

    /** Clave nueva para los celulares. Devuelve el enlace nuevo (este celular lo usa para seguir vinculado). */
    suspend fun cambiarClaveCelulares(): AdminResult<String> =
        pedir("POST", "/api/v1/admin/vinculo/clave").map { JSONObject(it.texto()).getString("enlace") }

    suspend fun cambiarContrasena(usuario: String, nueva: String, actual: String): AdminResult<Unit> =
        pedir("POST", "/api/v1/admin/usuario", JSONObject().put("usuario", usuario).put("contrasena", nueva).put("actual", actual)).map { }

    suspend fun salir(): AdminResult<Unit> = pedir("DELETE", "/api/v1/admin/sesion").map { }.also { token = null }

    // ---- HTTP ----

    class Cuerpo(val datos: ByteArray) { fun texto() = String(datos, Charsets.UTF_8) }

    private inline fun <T, R> AdminResult<T>.map(f: (T) -> R): AdminResult<R> = when (this) {
        is AdminResult.Ok -> AdminResult.Ok(f(value))
        is AdminResult.Error -> this
        AdminResult.SinSesion -> AdminResult.SinSesion
        AdminResult.Unreachable -> AdminResult.Unreachable
    }

    private suspend fun pedir(metodo: String, ruta: String, cuerpo: JSONObject? = null, conSesion: Boolean = true): AdminResult<Cuerpo> =
        withContext(Dispatchers.IO) {
            if (conSesion && token == null) return@withContext AdminResult.SinSesion
            val l = link()
            for (host in l.hosts) {
                val url = runCatching { URL("http", host, l.port, ruta) }.getOrNull() ?: continue
                val c = runCatching { url.openConnection() as HttpURLConnection }.getOrNull() ?: continue
                try {
                    c.connectTimeout = 3500
                    c.readTimeout = 15_000
                    c.useCaches = false
                    c.requestMethod = metodo
                    if (conSesion) c.setRequestProperty("Authorization", "Bearer $token")
                    if (cuerpo != null) {
                        c.doOutput = true
                        c.setRequestProperty("Content-Type", "application/json")
                        val b = cuerpo.toString().toByteArray(Charsets.UTF_8)
                        c.setFixedLengthStreamingMode(b.size)
                        c.outputStream.use { it.write(b) }
                    }
                    val codigo = c.responseCode
                    onHost(host)
                    val datos = (if (codigo < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
                    val error = runCatching { JSONObject(String(datos, Charsets.UTF_8)) }.getOrNull()
                    return@withContext when {
                        codigo in 200..299 -> AdminResult.Ok(Cuerpo(datos))
                        codigo == 401 -> AdminResult.SinSesion
                        codigo == 403 && error?.optString("error") == "solo_administracion" -> AdminResult.SinSesion
                        codigo == 429 -> AdminResult.Error(429, "Demasiados intentos fallidos: esperá un minuto.")
                        else -> AdminResult.Error(codigo, error?.optString("detalle")?.ifBlank { null } ?: error?.optString("error") ?: "error $codigo")
                    }
                } catch (_: Exception) {
                    continue
                } finally {
                    c.disconnect()
                }
            }
            AdminResult.Unreachable
        }

    companion object {
        fun parseEquipo(o: JSONObject) = AdminEquipo(
            id = o.getString("id"), nombre = o.optString("nombre"), mac = o.optString("mac"),
            ip = o.optString("ip"), puerto = o.optInt("puerto", 3389), conMonitor = !o.isNull("monitor") && o.has("monitor"),
        )

        fun parseEquipos(json: String): List<AdminEquipo> {
            val arr = JSONObject(json).optJSONArray("equipos") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.map { parseEquipo(it) }
        }

        fun parseInfo(json: String): AdminInfo {
            val o = JSONObject(json)
            val s = o.optJSONObject("salud") ?: JSONObject()
            val b = o.optJSONObject("bateria")
            val acc = o.optJSONArray("accesos") ?: JSONArray()
            fun JSONObject.intONull(k: String) = if (isNull(k) || !has(k)) null else optInt(k)
            return AdminInfo(
                nombre = o.optString("nombre"), android = o.optString("android"), version = o.optString("version"),
                puerto = o.optInt("puerto", Central.DEFAULT_PORT),
                direcciones = (o.optJSONArray("direcciones") ?: JSONArray()).let { a -> (0 until a.length()).map { a.optString(it) } },
                activaDesde = o.optLong("activaDesde"),
                bateria = b?.let {
                    AdminBateria(
                        nivel = it.intONull("nivel"), enchufada = it.optBoolean("enchufada"),
                        temperatura = if (it.isNull("temperatura")) null else it.optDouble("temperatura"),
                        salud = it.optString("salud", "desconocida"),
                    )
                },
                salud = AdminSalud(
                    sinRestriccionBateria = s.optBoolean("sinRestriccionBateria", true),
                    tailscale = s.optBoolean("tailscale", true), wifi = s.optBoolean("wifi", true),
                    senalWifi = s.intONull("senalWifi"), desbloqueado = s.optBoolean("desbloqueado", true),
                    encendidoDesde = if (s.has("encendidoDesde")) s.optLong("encendidoDesde") else null,
                ),
                accesos = (0 until acc.length()).mapNotNull { acc.optJSONObject(it) }.map {
                    AdminAcceso(it.optLong("hora"), it.optString("ip"), it.optBoolean("tailscale"), it.optString("metodo"), it.optString("ruta"), it.optBoolean("panel"))
                },
            )
        }
    }
}
