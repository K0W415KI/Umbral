package com.jfedele.wol

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder

/**
 * Una invitación a la casa: `umbral://unirse?v=1&n=<casa>&h=<ip,ip>&p=<puerto>&c=<código>` (la arma la Central al
 * invitar). Trae cómo llegar a la Central por Tailscale, así que se puede usar desde cualquier lado.
 */
data class Invitacion(val casa: String, val hosts: List<String>, val puerto: Int, val codigo: String)

/** Cómo terminó unirse, entrar o recuperar la contraseña. */
sealed interface ResultadoCuenta<out T> {
    data class Ok<T>(val valor: T) : ResultadoCuenta<T>
    /** La Central contestó que no: [mensaje] ya está listo para mostrar; [error] es el código de la API. */
    data class Problema(val error: String, val mensaje: String) : ResultadoCuenta<Nothing>
    /** Ninguna dirección respondió (Tailscale apagado o la invitación de Tailscale sin aceptar). */
    data object SinRespuesta : ResultadoCuenta<Nothing>
}

/**
 * Lo que se hace con la Central sin tener todavía una clave propia: unirse con una invitación, entrar con usuario y
 * contraseña desde un celular nuevo y recuperar la contraseña (Central 1.7+). Todo va con `X-Central-App: wol` y sin
 * `Origin`, como pide la Central para no atender páginas web.
 */
object CuentaCasa {
    const val TAILSCALE = "com.tailscale.ipn"
    private const val TIMEOUT_MS = 4000

    fun parseInvitacion(raw: String?): Invitacion? {
        val uri = runCatching { URI(raw?.trim() ?: return null) }.getOrNull() ?: return null
        if (!uri.scheme.equals("umbral", true) || !uri.host.equals("unirse", true)) return null
        val q = consulta(uri) ?: return null
        if (q["v"]?.toIntOrNull() != 1) return null
        // Sólo direcciones de casa o de Tailscale: un enlace armado por un tercero no puede mandar el usuario y la
        // contraseña que elija la persona a cualquier lado (m9 del QA de la 2.3).
        val hosts = q["h"].orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() && direccionDeCasa(it) }
            .sortedBy { if (BuscarCentral.esTailscale(it)) 0 else 1 }
        val puerto = q["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: Central.DEFAULT_PORT
        val codigo = q["c"].orEmpty()
        if (hosts.isEmpty() || codigo.length < 16) return null
        return Invitacion(q["n"].orEmpty().ifBlank { "Central" }, hosts, puerto, codigo)
    }

    /** Si [raw] tiene forma de invitación (`umbral://unirse`), aunque no sirva. */
    fun pareceInvitacion(raw: String?): Boolean = runCatching {
        val uri = URI(raw?.trim() ?: return false)
        uri.scheme.equals("umbral", true) && uri.host.equals("unirse", true)
    }.getOrDefault(false)

    /**
     * Si [host] puede ser la Central de una casa: una IP de la red de casa (10/8, 172.16/12, 192.168/16), de Tailscale
     * (100.64/10 o `fd7a:115c:a1e0::/48`), un nombre de Tailscale (`*.ts.net`) o el propio celular (127/8). No resuelve
     * nombres: lo decide con el texto.
     */
    fun direccionDeCasa(host: String): Boolean {
        val h = host.trim().lowercase().removePrefix("[").removeSuffix("]")
        if (h.endsWith(".ts.net")) return h.length <= 253 && h.all { it.isLetterOrDigit() || it == '.' || it == '-' }
        if (h.startsWith("fd7a:115c:a1e0:")) return h.all { it.isDigit() || it in 'a'..'f' || it == ':' }
        val p = h.split('.')
        if (p.size != 4) return false
        val n = p.map { it.toIntOrNull()?.takeIf { v -> v in 0..255 && it == v.toString() } ?: return false }
        return n[0] == 10 || n[0] == 127 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168) ||
            (n[0] == 100 && n[1] in 64..127)
    }

    private fun consulta(uri: URI): Map<String, String>? = uri.rawQuery?.split('&')?.mapNotNull {
        val i = it.indexOf('=')
        if (i <= 0) null
        else URLDecoder.decode(it.substring(0, i), "UTF-8") to URLDecoder.decode(it.substring(i + 1), "UTF-8")
    }?.toMap()

    /** Usuario y contraseña tal como los pide la Central: null si sirven; si no, qué corregir. */
    fun problemaCredenciales(usuario: String, contrasena: String, repetida: String): String? = when {
        !Regex("^[a-z0-9._-]{3,32}$").matches(usuario.trim().lowercase()) ->
            "El usuario va de 3 a 32 letras, números, punto, guion o guion bajo"
        contrasena.length < 10 -> "La contraseña tiene que tener al menos 10 caracteres"
        contrasena != repetida -> "Las contraseñas no coinciden"
        else -> null
    }

    /** El mensaje para la persona según lo que contestó la Central. */
    fun mensaje(codigo: Int, error: String, detalle: String): String = when (error) {
        "codigo_invalido" -> "La invitación no es válida. Pedile una nueva a quien te invitó."
        "codigo_usado" -> "Esa invitación ya se usó. Pedile una nueva a quien te invitó."
        "codigo_vencido" -> "La invitación venció. Pedile una nueva a quien te invitó."
        "usuario_ocupado" -> "Ese usuario ya existe en la casa: elegí otro."
        "credenciales" -> "Usuario o contraseña incorrectos."
        "bloqueado" -> "Demasiados intentos con ese usuario: probá más tarde."
        "demasiados_intentos" -> "Demasiados intentos: esperá un minuto."
        "necesita_invitacion" -> "La casa ya tiene miembros: pedile una invitación a un administrador."
        "sin_usuario" -> "Esa persona todavía no creó su usuario."
        else -> detalle.replaceFirstChar { it.uppercase() }.ifBlank {
            if (codigo == 429) "Demasiados intentos: esperá un minuto." else "La Central respondió $codigo"
        }
    }

    /** Si Tailscale está instalado (hace falta para llegar a la Central desde afuera). */
    fun tailscaleInstalado(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(TAILSCALE, 0); true
    }.getOrDefault(false)

    /** Abre Tailscale si está; si no, su página en Play Store. */
    fun abrirTailscale(context: Context) {
        val abrir = context.packageManager.getLaunchIntentForPackage(TAILSCALE)
        val intent = abrir ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$TAILSCALE"))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$TAILSCALE"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    /**
     * La primera dirección en la que contesta la Central, o null. Pregunta `GET /api/v1/sesion`, que no necesita clave
     * ni cuenta como intento fallido.
     */
    suspend fun responde(hosts: List<String>, puerto: Int): String? = withContext(Dispatchers.IO) {
        hosts.firstOrNull { host ->
            runCatching {
                val c = URL("http", host, puerto, "/api/v1/sesion").openConnection() as HttpURLConnection
                try {
                    c.connectTimeout = TIMEOUT_MS; c.readTimeout = TIMEOUT_MS
                    c.responseCode == 200
                } finally { c.disconnect() }
            }.getOrDefault(false)
        }
    }

    /** Se une a la casa con la invitación: devuelve el vínculo con las dos claves de este celular. */
    suspend fun unirse(inv: Invitacion, usuario: String, contrasena: String): ResultadoCuenta<CentralLink> =
        alta(inv.hosts, inv.puerto, inv.casa, "/api/v1/unirse",
            JSONObject().put("codigo", inv.codigo).put("usuario", usuario.trim().lowercase()).put("contrasena", contrasena))

    /** Suma este celular a una persona que ya es de la casa, con su usuario y contraseña. */
    suspend fun entrar(hosts: List<String>, puerto: Int, usuario: String, contrasena: String): ResultadoCuenta<CentralLink> =
        alta(hosts, puerto, "Central", "/api/v1/entrar",
            JSONObject().put("usuario", usuario.trim().lowercase()).put("contrasena", contrasena))

    /** Define una contraseña nueva con un código de recuperación. Devuelve el usuario. */
    suspend fun recuperar(hosts: List<String>, puerto: Int, codigo: String, contrasena: String): ResultadoCuenta<String> =
        when (val r = post(hosts, puerto, "/api/v1/recuperar", JSONObject().put("codigo", codigo).put("contrasena", contrasena))) {
            is ResultadoCuenta.Ok -> ResultadoCuenta.Ok(r.valor.second.optString("usuario"))
            is ResultadoCuenta.Problema -> r
            ResultadoCuenta.SinRespuesta -> ResultadoCuenta.SinRespuesta
        }

    private suspend fun alta(
        hosts: List<String>, puerto: Int, casa: String, ruta: String, cuerpo: JSONObject,
    ): ResultadoCuenta<CentralLink> {
        cuerpo.put("dispositivo", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
        return when (val r = post(hosts, puerto, ruta, cuerpo)) {
            is ResultadoCuenta.Ok -> parseAlta(r.valor.second.toString(), casa, hosts)
                ?.let { ResultadoCuenta.Ok(it) } ?: ResultadoCuenta.Problema("respuesta", "La Central respondió algo inesperado")
            is ResultadoCuenta.Problema -> r
            ResultadoCuenta.SinRespuesta -> ResultadoCuenta.SinRespuesta
        }
    }

    /**
     * La respuesta de `/unirse` o `/entrar` como vínculo: las direcciones que manda la Central más las que ya se
     * conocían (Tailscale primero) y el nombre de la casa de la invitación si la Central no manda uno mejor.
     */
    fun parseAlta(json: String, casa: String, conocidos: List<String>): CentralLink? {
        val l = BuscarCentral.parseVinculo(json) ?: return null
        val hosts = (l.hosts + conocidos).distinct().sortedBy { if (BuscarCentral.esTailscale(it)) 0 else 1 }
        return l.copy(name = l.name.takeIf { it != "Central" } ?: casa, hosts = hosts)
    }

    /** POST sin clave a la primera dirección que conteste: (host, respuesta) si fue 2xx. */
    private suspend fun post(hosts: List<String>, puerto: Int, ruta: String, cuerpo: JSONObject): ResultadoCuenta<Pair<String, JSONObject>> =
        withContext(Dispatchers.IO) {
            val bytes = cuerpo.toString().toByteArray(Charsets.UTF_8)
            for (host in hosts) {
                val c = runCatching { URL("http", host, puerto, ruta).openConnection() as HttpURLConnection }.getOrNull() ?: continue
                try {
                    c.connectTimeout = TIMEOUT_MS
                    c.readTimeout = 15_000
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.setRequestProperty("X-Central-App", "wol")
                    c.setRequestProperty("Content-Type", "application/json")
                    c.setRequestProperty("Accept", "application/json")
                    // Sin modo «streaming»: con él, un 401 (que la Central manda con WWW-Authenticate) deja sin cuerpo
                    // al HttpURLConnection de la JVM y se pierde el motivo («credenciales», «codigo_invalido»…).
                    c.outputStream.use { it.write(bytes) }
                    val (codigo, texto) = Http.leer(c)
                    val o = runCatching { JSONObject(texto) }.getOrDefault(JSONObject())
                    return@withContext if (codigo in 200..299) ResultadoCuenta.Ok(host to o)
                    else {
                        val error = o.optString("error")
                        ResultadoCuenta.Problema(error, mensaje(codigo, error, o.optString("detalle")))
                    }
                } catch (_: Exception) {
                    continue
                } finally {
                    c.disconnect()
                }
            }
            ResultadoCuenta.SinRespuesta
        }
}
