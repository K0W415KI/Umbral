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
 * @param pasarela Puerto de la pasarela de video de las cámaras.
 * @param key Clave completa de este dispositivo (Central 1.7+) o la del QR.
 * @param claveAvisos Clave que sólo lee novedades (Central 1.7+): la usa el trabajo en segundo plano. Null si todavía no
 *   se pidió (vínculos anteriores a la 2.3).
 */
data class CentralLink(
    val name: String,
    val hosts: List<String>,
    val port: Int,
    val key: String,
    val pasarela: Int = Central.DEFAULT_PASARELA,
    val claveAvisos: String? = null,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("name", name).put("hosts", JSONArray(hosts)).put("port", port).put("key", key).put("pasarela", pasarela)
        .apply { claveAvisos?.let { put("claveAvisos", it) } }

    companion object {
        fun fromJson(o: JSONObject?): CentralLink? {
            if (o == null) return null
            val arr = o.optJSONArray("hosts") ?: return null
            val hosts = (0 until arr.length()).map { arr.getString(it) }.filter { it.isNotBlank() }
            val key = o.optString("key", "")
            if (hosts.isEmpty() || key.isBlank()) return null
            return CentralLink(
                o.optString("name", "Central"), hosts, o.optInt("port", Central.DEFAULT_PORT), key,
                o.optInt("pasarela", Central.DEFAULT_PASARELA),
                o.optString("claveAvisos", "").ifBlank { null },
            )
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
    /** La Central entendió y dijo que no (403: sin permiso, 409: dejaría la casa sin administrador…). */
    data class Rejected(val code: Int, val error: String, val detail: String) : CentralResult<Nothing>
    /** No se mandó nada: la clave completa está bloqueada por la huella (o se perdió). */
    data object Bloqueada : CentralResult<Nothing>
}

/** Un miembro de la casa según la Central. [lugar]: "casa", "afuera" o null si no se sabe. */
data class Miembro(
    val id: String,
    val nombre: String,
    val modelo: String,
    val admin: Boolean,
    val lugar: String?,
    val ultimo: Long,
    /** Lo que sigue lo manda la Central 1.7+ sólo a los administradores. */
    val usuario: String? = null,
    val permisos: PermisosCasa? = null,
    val dispositivos: List<DispositivoCasa> = emptyList(),
)

/** Un celular o tablet de una persona de la casa. [este]: el que hace el pedido. */
data class DispositivoCasa(val id: String, val modelo: String, val ultimo: Long, val este: Boolean = false)

/**
 * El grupo de la casa: quién soy yo en él, si administro y todos los miembros. [tieneUsuario] es false para quien
 * viene de antes de la Central 1.7 y todavía no creó su usuario; [permisos], lo que puedo ver y usar.
 */
data class Grupo(
    val yo: String?,
    val administro: Boolean,
    val miembros: List<Miembro>,
    val tieneUsuario: Boolean = true,
    val usuario: String? = null,
    val permisos: PermisosCasa = PermisosCasa.TODOS,
)

object Central {
    const val DEFAULT_PORT = 47812
    const val DEFAULT_PASARELA = 47813
    private const val TIMEOUT_MS = 3500

    /**
     * Si el celular está en un Wi-Fi (lo actualiza la app). En un Wi-Fi se prueban primero las direcciones de la red
     * local: si la Central contesta por ahí, el celular está en casa. Fuera de un Wi-Fi, primero Tailscale.
     */
    @Volatile var enWifi: Boolean = false

    /** Orden en que se prueban las direcciones: el de [link] (la última que respondió primero), salvo el criterio de [enWifi]. */
    fun orden(link: CentralLink, wifi: Boolean = enWifi): List<String> =
        link.hosts.sortedBy { if (BuscarCentral.esTailscale(it) == wifi) 1 else 0 }

    /** Lo que se le dice a la Central sobre dónde está el celular, según por dónde se le llega. */
    fun lugar(host: String): String = if (BuscarCentral.esTailscale(host)) "afuera" else "casa"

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

    fun parseGrupo(json: String): Grupo {
        val o = JSONObject(json)
        val a = o.optJSONArray("miembros") ?: JSONArray()
        val miembros = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { parseMiembro(it) }
        return Grupo(
            if (o.isNull("yo")) null else o.optString("yo"), o.optBoolean("administro"), miembros,
            tieneUsuario = o.optBoolean("tieneUsuario", true),
            usuario = if (o.isNull("usuario")) null else o.optString("usuario").ifBlank { null },
            permisos = PermisosCasa.desde(o.optJSONObject("permisos")),
        )
    }

    fun parseMiembro(m: JSONObject) = Miembro(
        id = m.getString("id"), nombre = m.optString("nombre"), modelo = m.optString("modelo"),
        admin = m.optBoolean("admin"), lugar = m.optString("lugar").takeIf { it == "casa" || it == "afuera" },
        ultimo = m.optLong("ultimo"),
        usuario = if (m.isNull("usuario")) null else m.optString("usuario").ifBlank { null },
        permisos = m.optJSONObject("permisos")?.let { PermisosCasa.desde(it) },
        dispositivos = parseDispositivos(m.optJSONArray("dispositivos")),
    )

    fun parseDispositivos(a: JSONArray?): List<DispositivoCasa> = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }
        .map { DispositivoCasa(it.getString("id"), it.optString("modelo"), it.optLong("ultimo"), it.optBoolean("este")) }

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

    suspend fun grupo(link: CentralLink): CentralResult<Grupo> =
        request(link, "GET", "/api/v1/grupo") { parseGrupo(it) }

    suspend fun miNombre(link: CentralLink, nombre: String): CentralResult<Miembro> =
        request(link, "PUT", "/api/v1/grupo/yo", JSONObject().put("nombre", nombre).toString()) { parseMiembro(JSONObject(it)) }

    suspend fun cambiarMiembro(link: CentralLink, id: String, nombre: String? = null, admin: Boolean? = null): CentralResult<Miembro> {
        val o = JSONObject()
        nombre?.let { o.put("nombre", it) }
        admin?.let { o.put("admin", it) }
        return request(link, "PUT", "/api/v1/grupo/$id", o.toString()) { parseMiembro(JSONObject(it)) }
    }

    suspend fun sacarMiembro(link: CentralLink, id: String): CentralResult<Unit> =
        request(link, "DELETE", "/api/v1/grupo/$id") { }

    // ---- Cuenta de cada persona (Central 1.7+) ----

    suspend fun crearUsuario(link: CentralLink, usuario: String, contrasena: String): CentralResult<Unit> =
        request(link, "POST", "/api/v1/grupo/yo/usuario",
            JSONObject().put("usuario", usuario.trim().lowercase()).put("contrasena", contrasena).toString()) { }

    suspend fun cambiarContrasena(link: CentralLink, actual: String, nueva: String): CentralResult<Unit> =
        request(link, "PUT", "/api/v1/grupo/yo/contrasena", JSONObject().put("actual", actual).put("nueva", nueva).toString()) { }

    suspend fun misDispositivos(link: CentralLink): CentralResult<List<DispositivoCasa>> =
        request(link, "GET", "/api/v1/grupo/yo/dispositivos") { parseDispositivos(JSONObject(it).optJSONArray("dispositivos")) }

    suspend fun sacarMiDispositivo(link: CentralLink, id: String): CentralResult<Unit> =
        request(link, "DELETE", "/api/v1/grupo/yo/dispositivos/$id") { }

    /** Se va de la casa: las claves de este celular dejan de valer. */
    suspend fun salirDeLaCasa(link: CentralLink): CentralResult<Unit> =
        request(link, "DELETE", "/api/v1/grupo/yo") { }

    suspend fun permisos(link: CentralLink, id: String, permisos: PermisosCasa): CentralResult<Miembro> =
        request(link, "PUT", "/api/v1/grupo/$id", JSONObject().put("permisos", permisos.json()).toString()) { parseMiembro(JSONObject(it)) }

    /** Código de recuperación de contraseña para una persona (administradores). Devuelve el código. */
    suspend fun codigoRecuperacion(link: CentralLink, id: String): CentralResult<String> =
        request(link, "POST", "/api/v1/grupo/$id/recuperacion") { JSONObject(it).getString("codigo") }

    suspend fun sacarDispositivo(link: CentralLink, persona: String, id: String): CentralResult<Unit> =
        request(link, "DELETE", "/api/v1/grupo/$persona/dispositivos/$id") { }

    // ---- Invitaciones (Central 1.7+, sólo administradores) ----

    suspend fun invitaciones(link: CentralLink): CentralResult<List<InvitacionPendiente>> =
        request(link, "GET", "/api/v1/grupo/invitaciones") { Invitar.parsePendientes(it) }

    suspend fun invitar(link: CentralLink, nombre: String, admin: Boolean, permisos: PermisosCasa, venceHoras: Int): CentralResult<InvitacionCreada> =
        request(
            link, "POST", "/api/v1/grupo/invitaciones",
            JSONObject().put("nombre", nombre.trim()).put("admin", admin).put("permisos", permisos.json()).put("venceHoras", venceHoras).toString(),
        ) { Invitar.parseCreada(it) }

    suspend fun revocarInvitacion(link: CentralLink, id: String): CentralResult<Unit> =
        request(link, "DELETE", "/api/v1/grupo/invitaciones/$id") { }

    /** Equipos y cámaras de la Central, para elegir permisos. */
    suspend fun elegibles(link: CentralLink): Pair<List<Elegible>, List<Elegible>> {
        val equipos = (pcs(link) as? CentralResult.Ok)?.value?.map { Elegible(it.id, it.name) }.orEmpty()
        val camaras = (camaras(link) as? CentralResult.Ok)?.value?.let { runCatching { Invitar.parseCamaras(it) }.getOrNull() }.orEmpty()
        return equipos to camaras
    }

    /**
     * Novedades posteriores a [desde] para los avisos, con la clave de avisos si la hay (es la que usa el trabajo en
     * segundo plano: no hace falta desbloquear la clave completa).
     */
    suspend fun novedades(link: CentralLink, desde: Long): CentralResult<LoteNovedades> =
        request(link, "GET", "/api/v1/novedades/$desde", clave = link.claveAvisos ?: link.key) { Avisos.parse(it) }

    /** Pide la clave de avisos para este dispositivo (los vinculados antes de la Central 1.7 no la tienen). */
    suspend fun pedirClaveAvisos(link: CentralLink): CentralResult<String> =
        request(link, "POST", "/api/v1/grupo/yo/avisos") { JSONObject(it).getString("claveAvisos") }

    /** Las cámaras (con direcciones y credenciales, si la clave es de un miembro). El texto tal cual, para el módulo. */
    suspend fun camaras(link: CentralLink): CentralResult<String> =
        request(link, "GET", "/api/v1/camaras") { it }

    /** Prueba cada dirección de la Central. Nunca tira excepción. */
    private suspend fun <T> request(
        link: CentralLink, method: String, path: String, body: String? = null, clave: String = link.key, parse: (String) -> T,
    ): CentralResult<T> =
        withContext(Dispatchers.IO) {
            // Sin la huella no hay clave: mandar la marca contaría como intento fallido en la Central (y la bloquea).
            if (clave == PcRepository.SIN_CLAVE || clave.isBlank()) return@withContext CentralResult.Bloqueada
            for (host in orden(link)) {
                val url = runCatching { URL("http", host, link.port, path) }.getOrNull() ?: continue
                val conn = runCatching { url.openConnection() as HttpURLConnection }.getOrNull() ?: continue
                try {
                    conn.connectTimeout = TIMEOUT_MS
                    conn.readTimeout = 10_000          // la Central consulta a la PC antes de responder
                    conn.useCaches = false
                    conn.requestMethod = method
                    conn.setRequestProperty("Authorization", "Bearer $clave")
                    conn.setRequestProperty("Accept", "application/json")
                    conn.setRequestProperty("X-Central-Lugar", lugar(host))
                    if (body != null) {
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        conn.doOutput = true
                        conn.setRequestProperty("Content-Type", "application/json")
                        conn.setFixedLengthStreamingMode(bytes.size)
                        conn.outputStream.use { it.write(bytes) }
                    } else if (method == "POST") {
                        conn.doOutput = true; conn.setFixedLengthStreamingMode(0); conn.outputStream.close()
                    }
                    when (val code = conn.responseCode) {
                        200, 201, 202 -> {
                            val text = conn.inputStream.bufferedReader().use { it.readText() }
                            return@withContext CentralResult.Ok(parse(text), host)
                        }
                        401 -> return@withContext CentralResult.Unauthorized
                        // Los 5xx también traen el motivo (por ejemplo 503 grupo_ilegible): no son «no responde» (n2).
                        400, 403, 404, 409, 410, 429, in 500..599 -> {
                            val e = runCatching { JSONObject(conn.errorStream.bufferedReader().use { it.readText() }) }.getOrNull()
                            return@withContext CentralResult.Rejected(code, e?.optString("error").orEmpty(), e?.optString("detalle").orEmpty())
                        }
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
