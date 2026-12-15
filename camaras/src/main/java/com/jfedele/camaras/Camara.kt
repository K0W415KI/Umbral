package com.jfedele.camaras

/** Calidad del video: stream principal (1080p en Thingino: `ch0`) o secundario, liviano (`ch1`). */
enum class Calidad(val canal: String, val etiqueta: String) {
    LIVIANA("ch1", "Liviana"),
    ALTA("ch0", "Alta"),
}

/** Datos para hablar con una cámara (Thingino o Dahua/Imou) directo, sin servidor en el medio. */
data class Camara(
    val nombre: String,
    val host: String,
    val usuario: String,
    val contrasena: String,
    val puertoRtsp: Int = 554,
    val puertoOnvif: Int = 80,
    /** Identificador estable: la cámara se puede renombrar o cambiar de IP sin perder su lugar. */
    val id: String = java.util.UUID.randomUUID().toString(),
    /** [THINGINO] o [DAHUA] (también Imou): cambia la ruta RTSP. Lo dice la Central. */
    val tipo: String = THINGINO,
) {
    /** Ruta RTSP de cada calidad, con su query si la tiene (Dahua: `/cam/realmonitor?channel=1&subtype=0|1`). */
    fun rutaRtsp(calidad: Calidad): String =
        if (tipo == DAHUA) "/cam/realmonitor?channel=1&subtype=${if (calidad == Calidad.ALTA) 0 else 1}" else "/${calidad.canal}"

    /** URL RTSP con las credenciales codificadas (Media3 las toma de la parte de usuario de la URL). */
    fun urlRtsp(calidad: Calidad): String =
        "rtsp://${codificar(usuario)}:${codificar(contrasena)}@${hostUrl()}:$puertoRtsp${rutaRtsp(calidad)}"

    fun urlOnvif(servicio: String): String = "http://${hostUrl()}:$puertoOnvif/onvif/$servicio"

    /** IPv6 va entre corchetes dentro de una URL. */
    private fun hostUrl(): String = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host

    /** Para mostrar o registrar sin exponer la contraseña. */
    override fun toString(): String = "Camara($nombre, $host)"

    companion object {
        const val THINGINO = "thingino"
        const val DAHUA = "dahua"

        /** Codificación por porcentaje (RFC 3986): sólo quedan sin codificar los caracteres no reservados. */
        fun codificar(texto: String): String = buildString {
            for (b in texto.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                val ch = c.toChar()
                if (ch in 'A'..'Z' || ch in 'a'..'z' || ch in '0'..'9' || ch == '-' || ch == '.' || ch == '_' || ch == '~') {
                    append(ch)
                } else {
                    append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xF])
                }
            }
        }
    }
}
