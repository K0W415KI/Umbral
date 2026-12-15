package com.jfedele.camaras

import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

class OnvifError(mensaje: String, val autenticacion: Boolean = false) : IOException(mensaje)

data class Preset(val token: String, val nombre: String)

/**
 * Cliente ONVIF mínimo para el PTZ de Thingino: mover, frenar, ir a la posición inicial y a los presets.
 *
 * La firma WS-Security lleva la hora en que se creó el pedido, y la cámara la compara con su propio reloj. Como el
 * reloj de la cámara puede estar desfasado (sin internet no tiene NTP), primero se le pregunta la hora — eso no pide
 * credenciales — y se firma con la hora de ella.
 */
class Onvif(private val conexion: Conexion) {
    private val camara = conexion.camara
    private var desfaseMs: Long? = null
    private var perfil: String? = null

    suspend fun mover(pan: Float, tilt: Float) = pedir("ptz_service", OnvifXml.continuousMove(token(), pan, tilt))

    suspend fun detener() = pedir("ptz_service", OnvifXml.stop(token()))

    suspend fun irAInicio() = pedir("ptz_service", OnvifXml.gotoHome(token()))

    suspend fun irAPreset(preset: Preset) = pedir("ptz_service", OnvifXml.gotoPreset(token(), preset.token))

    /**
     * Si la cámara atiende ONVIF (la hora no pide credenciales). Las Dahua/Imou suelen venir con ONVIF apagado: ahí no
     * hay PTZ y la vista no muestra el pad.
     */
    suspend fun disponible(): Boolean = runCatching { desfase() }.isSuccess

    suspend fun presets(): List<Preset> = OnvifXml.leerPresets(pedir("ptz_service", OnvifXml.getPresets(token())))

    private suspend fun token(): String = perfil ?: run {
        val respuesta = pedir("media_service", OnvifXml.GET_PROFILES)
        (OnvifXml.leerPerfiles(respuesta).firstOrNull() ?: throw OnvifError("La cámara no informó perfiles de video"))
            .also { perfil = it }
    }

    private suspend fun desfase(): Long = desfaseMs ?: run {
        val respuesta = enviar("device_service", OnvifXml.sobre(null, OnvifXml.GET_SYSTEM_DATE_AND_TIME))
        val horaCamara = OnvifXml.leerHoraUtc(respuesta) ?: System.currentTimeMillis()
        (horaCamara - System.currentTimeMillis()).also { desfaseMs = it }
    }

    private suspend fun pedir(servicio: String, cuerpo: String): String {
        val creado = Instant.ofEpochMilli(System.currentTimeMillis() + desfase())
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val seguridad = OnvifXml.seguridad(camara.usuario, camara.contrasena, nonce, creado)
        return enviar(servicio, OnvifXml.sobre(seguridad, cuerpo))
    }

    /** Directo a la cámara o por la Central, según la ruta que elija [Conexion]. */
    private suspend fun enviar(servicio: String, sobre: String): String {
        val (codigo, texto) = conexion.onvif(servicio, sobre)
        if (codigo == 401 || OnvifXml.esErrorDeAutenticacion(texto)) {
            throw OnvifError("La cámara rechazó el usuario o la contraseña", autenticacion = true)
        }
        if (codigo !in 200..299 || texto.contains(":Fault>")) {
            throw OnvifError(OnvifXml.leerFalla(texto) ?: "La cámara respondió con error $codigo")
        }
        return texto
    }
}

/** Armado y lectura de los mensajes SOAP. Sin dependencias de Android, para poder probarlo con JUnit. */
object OnvifXml {
    private const val WSSE = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-secext-1.0.xsd"
    private const val WSU = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity-utility-1.0.xsd"
    private const val DIGEST = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordDigest"
    private const val B64 = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0#Base64Binary"
    private const val PTZ = "http://www.onvif.org/ver20/ptz/wsdl"
    private const val TT = "http://www.onvif.org/ver10/schema"

    const val GET_SYSTEM_DATE_AND_TIME = """<GetSystemDateAndTime xmlns="http://www.onvif.org/ver10/device/wsdl"/>"""
    const val GET_PROFILES = """<GetProfiles xmlns="http://www.onvif.org/ver10/media/wsdl"/>"""

    private val FORMATO_CREADO: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).withZone(ZoneOffset.UTC)

    fun sobre(seguridad: String?, cuerpo: String): String =
        """<?xml version="1.0" encoding="UTF-8"?><s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">""" +
            (seguridad?.let { "<s:Header>$it</s:Header>" } ?: "") +
            "<s:Body>$cuerpo</s:Body></s:Envelope>"

    /** UsernameToken con PasswordDigest = Base64(SHA-1(nonce + creado + contraseña)). */
    fun seguridad(usuario: String, contrasena: String, nonce: ByteArray, creado: Instant): String {
        val creadoTexto = FORMATO_CREADO.format(creado)
        val sha = MessageDigest.getInstance("SHA-1")
        sha.update(nonce)
        sha.update(creadoTexto.toByteArray(Charsets.UTF_8))
        sha.update(contrasena.toByteArray(Charsets.UTF_8))
        val digest = Base64.getEncoder().encodeToString(sha.digest())
        val nonceB64 = Base64.getEncoder().encodeToString(nonce)
        return """<Security s:mustUnderstand="1" xmlns="$WSSE"><UsernameToken>""" +
            "<Username>${escapar(usuario)}</Username>" +
            """<Password Type="$DIGEST">$digest</Password>""" +
            """<Nonce EncodingType="$B64">$nonceB64</Nonce>""" +
            """<Created xmlns="$WSU">$creadoTexto</Created>""" +
            "</UsernameToken></Security>"
    }

    fun continuousMove(perfil: String, pan: Float, tilt: Float): String =
        """<ContinuousMove xmlns="$PTZ"><ProfileToken>${escapar(perfil)}</ProfileToken><Velocity>""" +
            """<PanTilt xmlns="$TT" x="${num(pan)}" y="${num(tilt)}"/></Velocity></ContinuousMove>"""

    fun stop(perfil: String): String =
        """<Stop xmlns="$PTZ"><ProfileToken>${escapar(perfil)}</ProfileToken><PanTilt>true</PanTilt><Zoom>false</Zoom></Stop>"""

    fun gotoHome(perfil: String): String =
        """<GotoHomePosition xmlns="$PTZ"><ProfileToken>${escapar(perfil)}</ProfileToken></GotoHomePosition>"""

    fun getPresets(perfil: String): String =
        """<GetPresets xmlns="$PTZ"><ProfileToken>${escapar(perfil)}</ProfileToken></GetPresets>"""

    fun gotoPreset(perfil: String, preset: String): String =
        """<GotoPreset xmlns="$PTZ"><ProfileToken>${escapar(perfil)}</ProfileToken>""" +
            "<PresetToken>${escapar(preset)}</PresetToken></GotoPreset>"

    /** Hora UTC que informa GetSystemDateAndTime, en milisegundos. */
    fun leerHoraUtc(xml: String): Long? {
        val utc = Regex("""<(?:[\w.-]+:)?UTCDateTime>(.*?)</(?:[\w.-]+:)?UTCDateTime>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1) ?: return null
        fun campo(n: String) = Regex("""<(?:[\w.-]+:)?$n>\s*(\d+)\s*<""").find(utc)?.groupValues?.get(1)?.toIntOrNull()
        val anio = campo("Year") ?: return null
        return runCatching {
            LocalDateTime.of(anio, campo("Month")!!, campo("Day")!!, campo("Hour")!!, campo("Minute")!!, campo("Second")!!)
                .toInstant(ZoneOffset.UTC).toEpochMilli()
        }.getOrNull()
    }

    /** Tokens de los perfiles de media, en orden (el primero es el principal). */
    fun leerPerfiles(xml: String): List<String> =
        Regex("""<(?:[\w.-]+:)?Profiles\b[^>]*?\btoken="([^"]+)"""").findAll(xml).map { desescapar(it.groupValues[1]) }.toList()

    fun leerPresets(xml: String): List<Preset> =
        Regex("""<(?:[\w.-]+:)?Preset\b[^>]*?\btoken="([^"]+)"[^>]*>(.*?)</(?:[\w.-]+:)?Preset>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml)
            .map { m ->
                val token = desescapar(m.groupValues[1])
                val nombre = Regex("""<(?:[\w.-]+:)?Name>(.*?)</(?:[\w.-]+:)?Name>""", RegexOption.DOT_MATCHES_ALL)
                    .find(m.groupValues[2])?.groupValues?.get(1)?.trim()?.let(::desescapar)
                Preset(token, if (nombre.isNullOrEmpty()) token else nombre)
            }
            .toList()

    fun esErrorDeAutenticacion(xml: String): Boolean =
        xml.contains("NotAuthorized") || xml.contains("FailedAuthentication") || xml.contains("InvalidSecurity")

    fun leerFalla(xml: String): String? =
        Regex("""<(?:[\w.-]+:)?Text[^>]*>(.*?)</(?:[\w.-]+:)?Text>""", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }?.let(::desescapar)

    private fun num(v: Float) = String.format(Locale.US, "%.2f", v.coerceIn(-1f, 1f))

    fun escapar(t: String) = t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    private fun desescapar(t: String) = t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&apos;", "'").replace("&amp;", "&")
}
