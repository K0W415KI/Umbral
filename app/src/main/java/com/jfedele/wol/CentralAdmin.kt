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

/** Marca de una cámara: define la ruta del video y el usuario por defecto (Central 1.6.0+). */
enum class TipoCamara(val api: String, val nombre: String, val usuario: String) {
    THINGINO("thingino", "Thingino", "thingino"),
    DAHUA("dahua", "Dahua / Imou", "admin"),
    ;

    companion object {
        fun de(api: String?): TipoCamara? = entries.firstOrNull { it.api == api }
    }
}

/** Una cámara dada de alta en la Central. La contraseña nunca viene: sólo si tiene. */
data class AdminCamara(
    val id: String, val nombre: String, val host: String, val puertoRtsp: Int, val puertoOnvif: Int,
    val usuario: String, val tieneContrasena: Boolean, val tipo: TipoCamara = TipoCamara.THINGINO,
)

/** Una cámara que la Central encontró en la red y todavía no está dada de alta (Central 1.4.0+). */
data class AdminEncontrada(
    val id: String, val host: String, val puertoOnvif: Int, val fabricante: String, val modelo: String,
    val primeraVez: Long, val ultimaVez: Long,
    /** Lo que la Central dedujo (null si no pudo). */
    val tipo: TipoCamara? = null,
) {
    /** «Thingino T31», o «Cámara» si no dijo qué es. */
    val descripcion: String get() = listOf(fabricante, modelo).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Cámara" }
}

/** Estado de la búsqueda de cámaras en la red. */
data class AdminBusqueda(val buscando: Boolean, val ultimaBusqueda: Long?, val camaras: List<AdminEncontrada>)

/** Router de casa configurado en la Central (sólo lectura, Central 1.6.0+). */
data class AdminRouter(val configurado: Boolean, val url: String = "", val usuario: String = "", val tieneContrasena: Boolean = false)

/** Un equipo que conoce el router. */
data class AdminEquipoRed(val mac: String, val ip: String, val nombre: String, val activo: Boolean, val interfaz: String)

/** Un celular o app vinculado solo a la Central (Central 1.3.0+). */
/**
 * Un dispositivo de alguien de la casa. [nombre]: el de su persona. Desde la Central 1.7.2: [modelo], [persona],
 * [admin] (la persona administra), [tieneUsuario] y [unico] (es su único dispositivo), para avisar antes de revocarlo.
 */
data class AdminDispositivo(
    val id: String, val nombre: String, val app: String, val creado: Long, val ultimo: Long,
    val modelo: String = "", val persona: String? = null, val admin: Boolean = false,
    val tieneUsuario: Boolean = true, val unico: Boolean = false,
    /** Es el celular que se tiene en la mano, y es de la persona con la que se entró a administrar (ver [CentralAdmin.marcar]). */
    val este: Boolean = false, val deLaSesion: Boolean = false,
)

/** Actualizaciones de la Central (se actualiza sola desde GitHub Releases). */
data class AdminActualizacion(
    val actual: String, val disponible: String?, val automatica: Boolean,
    val ultimaRevision: Long?, val estado: String?, val enCurso: Boolean,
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
    /** Qué persona de la casa es la sesión (Central 1.7.2+; null con una anterior, con la clave del celular o con el QR). */
    suspend fun personaDeLaSesion(): AdminResult<String?> =
        pedir("GET", "/api/v1/admin/usuario").map { parsePersonaSesion(it.texto()) }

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

    /** Null dentro del Ok si la Central es anterior a la 1.1 (no tiene actualizaciones). */
    suspend fun actualizacion(): AdminResult<AdminActualizacion?> =
        when (val r = pedir("GET", "/api/v1/admin/actualizacion")) {
            is AdminResult.Error -> if (r.codigo == 404) AdminResult.Ok(null) else r
            else -> r.map { parseActualizacion(it.texto()) }
        }

    /** Null dentro del Ok si la Central no tiene cámaras (anterior a la 1.2). */
    suspend fun camaras(): AdminResult<List<AdminCamara>?> = when (val r = pedir("GET", "/api/v1/admin/camaras")) {
        is AdminResult.Error -> if (r.codigo == 404) AdminResult.Ok(null) else r
        else -> r.map { parseCamaras(it.texto()) }
    }

    /**
     * Alta (id nuevo) o cambio. [contrasena] vacía = conservar la que tiene. Devuelve si la Central comprobó usuario y
     * contraseña con la cámara (true), si no pudo porque no contestó (false) o si no hizo falta probar (null). Con
     * credenciales que la cámara rechaza, la Central no guarda nada y responde un error con el detalle.
     */
    suspend fun guardarCamara(
        id: String, nombre: String, host: String, usuario: String, contrasena: String, rtsp: Int, onvif: Int,
        tipo: TipoCamara = TipoCamara.THINGINO,
    ): AdminResult<Boolean?> {
        val o = JSONObject().put("id", id).put("nombre", nombre).put("host", host).put("usuario", usuario)
            .put("puertoRtsp", rtsp).put("puertoOnvif", onvif).put("tipo", tipo.api)
        if (contrasena.isNotEmpty()) o.put("contrasena", contrasena)
        return pedir("POST", "/api/v1/admin/camaras", o).map { r ->
            runCatching { JSONObject(r.texto()) }.getOrNull()?.takeIf { it.has("verificada") }?.optBoolean("verificada")
        }
    }

    /** Null dentro del Ok si la Central no busca cámaras (anterior a la 1.4.0). */
    suspend fun encontradas(): AdminResult<AdminBusqueda?> = when (val r = pedir("GET", "/api/v1/admin/camaras/encontradas")) {
        is AdminResult.Error -> if (r.codigo == 404) AdminResult.Ok(null) else r
        else -> r.map { parseBusqueda(it.texto()) }
    }

    /** Null dentro del Ok si la Central no tiene router (anterior a la 1.6.0). */
    suspend fun router(): AdminResult<AdminRouter?> = when (val r = pedir("GET", "/api/v1/admin/router")) {
        is AdminResult.Error -> if (r.codigo == 404) AdminResult.Ok(null) else r
        else -> r.map { parseRouter(it.texto()) }
    }

    /** Prueba entrar al router y, si anda, la Central lo guarda. [contrasena] vacía = conservar la que tiene. */
    suspend fun configurarRouter(url: String, usuario: String, contrasena: String): AdminResult<AdminRouter> {
        val o = JSONObject().put("url", url).put("usuario", usuario)
        if (contrasena.isNotEmpty()) o.put("contrasena", contrasena)
        return pedir("PUT", "/api/v1/admin/router", o).map { parseRouter(it.texto()) }
    }

    suspend fun olvidarRouter(): AdminResult<Unit> = pedir("DELETE", "/api/v1/admin/router").map { }

    suspend fun red(): AdminResult<List<AdminEquipoRed>> = pedir("GET", "/api/v1/admin/red").map { parseRed(it.texto()) }

    suspend fun buscarCamaras(): AdminResult<Unit> = pedir("POST", "/api/v1/admin/camaras/buscar").map { }

    suspend fun ignorarCamara(id: String): AdminResult<Unit> = pedir("POST", "/api/v1/admin/camaras/encontradas/$id/ignorar").map { }

    suspend fun quitarCamara(id: String): AdminResult<Unit> = pedir("DELETE", "/api/v1/admin/camaras/$id").map { }

    /** Null dentro del Ok si la Central es anterior a la 1.3.0 (sin vínculo automático). */
    suspend fun dispositivos(): AdminResult<List<AdminDispositivo>?> = when (val r = pedir("GET", "/api/v1/admin/dispositivos")) {
        is AdminResult.Error -> if (r.codigo == 404) AdminResult.Ok(null) else r
        else -> r.map { parseDispositivos(it.texto()) }
    }

    suspend fun revocar(id: String): AdminResult<Unit> = pedir("DELETE", "/api/v1/admin/dispositivos/$id").map { }

    /** Saca a una persona de la casa (todos sus dispositivos). La Central contesta 409 si es la única que administra. */
    suspend fun sacarPersona(id: String): AdminResult<Unit> = pedir("DELETE", "/api/v1/grupo/$id").map { }

    suspend fun buscarActualizacion(): AdminResult<AdminActualizacion> =
        pedir("POST", "/api/v1/admin/actualizacion/buscar").map { parseActualizacion(it.texto()) }

    suspend fun instalarActualizacion(): AdminResult<AdminActualizacion> =
        pedir("POST", "/api/v1/admin/actualizacion/instalar").map { parseActualizacion(it.texto()) }

    suspend fun actualizarSola(si: Boolean): AdminResult<AdminActualizacion> =
        pedir("PUT", "/api/v1/admin/actualizacion", JSONObject().put("automatica", si)).map { parseActualizacion(it.texto()) }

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
                        c.outputStream.use { it.write(b) }
                    }
                    val (codigo, datos) = Http.leerBytes(c)
                    onHost(host)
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
        fun parseCamaras(json: String): List<AdminCamara> {
            val a = JSONObject(json).optJSONArray("camaras") ?: return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
                AdminCamara(
                    it.getString("id"), it.optString("nombre"), it.optString("host"), it.optInt("puertoRtsp", 554),
                    it.optInt("puertoOnvif", 80), it.optString("usuario"), it.optBoolean("tieneContrasena"),
                    TipoCamara.de(it.optString("tipo")) ?: TipoCamara.THINGINO,
                )
            }
        }

        fun parseRouter(json: String): AdminRouter {
            val o = JSONObject(json)
            return AdminRouter(o.optBoolean("configurado"), o.optString("url"), o.optString("usuario"), o.optBoolean("tieneContrasena"))
        }

        fun parseRed(json: String): List<AdminEquipoRed> {
            val a = JSONObject(json).optJSONArray("equipos")
            return (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.map {
                AdminEquipoRed(it.optString("mac"), it.optString("ip"), it.optString("nombre"), it.optBoolean("activo"), it.optString("interfaz"))
            }
        }

        fun parseBusqueda(json: String): AdminBusqueda {
            val o = JSONObject(json)
            val a = o.optJSONArray("camaras")
            val lista = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.map {
                AdminEncontrada(
                    it.getString("id"), it.optString("host"), it.optInt("puertoOnvif", 80), it.optString("fabricante"),
                    it.optString("modelo"), it.optLong("primeraVez"), it.optLong("ultimaVez"),
                    if (it.isNull("tipo")) null else TipoCamara.de(it.optString("tipo")),
                )
            }
            return AdminBusqueda(o.optBoolean("buscando"), if (o.isNull("ultimaBusqueda")) null else o.optLong("ultimaBusqueda"), lista)
        }

        fun parsePersonaSesion(json: String): String? =
            JSONObject(json).let { o -> if (o.isNull("persona")) null else o.optString("persona").ifBlank { null } }

        /**
         * Marca en la lista cuál es este celular ([miDispositivo], lo dice la Central en «Mis dispositivos») y cuáles son
         * de la persona con la que se entró a administrar: la de la sesión ([personaSesion]) o, si se entró con la clave
         * del propio celular ([conClaveDelCelular]), la dueña de este celular. Con dos registros del mismo modelo es lo
         * que evita revocar el propio por error.
         */
        fun marcar(lista: List<AdminDispositivo>, miDispositivo: String?, personaSesion: String?, conClaveDelCelular: Boolean): List<AdminDispositivo> {
            val persona = personaSesion ?: if (conClaveDelCelular) lista.firstOrNull { it.id == miDispositivo }?.persona else null
            return lista.map { it.copy(este = miDispositivo != null && it.id == miDispositivo, deLaSesion = persona != null && it.persona == persona) }
        }

        fun parseDispositivos(json: String): List<AdminDispositivo> {
            val a = JSONObject(json).optJSONArray("dispositivos") ?: return emptyList()
            return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
                AdminDispositivo(
                    it.getString("id"), it.optString("nombre"), it.optString("app"), it.optLong("creado"), it.optLong("ultimo"),
                    modelo = it.optString("modelo"),
                    persona = if (it.isNull("persona")) null else it.optString("persona").ifBlank { null },
                    admin = it.optBoolean("admin"), tieneUsuario = it.optBoolean("tieneUsuario", true), unico = it.optBoolean("unico"),
                )
            }
        }

        /** Id estable a partir del nombre: «Cámara del frente» → «camara-del-frente-x7k2». */
        fun idCamara(nombre: String): String {
            val base = java.text.Normalizer.normalize(nombre, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
                .lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').take(40).ifBlank { "camara" }
            val sufijo = (1..4).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString("")
            return "$base-$sufijo"
        }

        fun parseActualizacion(json: String): AdminActualizacion {
            val o = JSONObject(json)
            return AdminActualizacion(
                actual = o.optString("actual"),
                disponible = if (o.isNull("disponible")) null else o.optString("disponible").ifBlank { null },
                automatica = o.optBoolean("automatica", true),
                ultimaRevision = if (o.isNull("ultimaRevision") || !o.has("ultimaRevision")) null else o.optLong("ultimaRevision"),
                estado = if (o.isNull("estado")) null else o.optString("estado").ifBlank { null },
                enCurso = o.optBoolean("enCurso"),
            )
        }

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
