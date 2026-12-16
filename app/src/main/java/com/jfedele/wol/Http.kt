package com.jfedele.wol

import java.net.HttpRetryException
import java.net.HttpURLConnection

/** Lectura de respuestas HTTP que no pierde el cuerpo de los errores (el motivo que manda la Central). */
object Http {
    /**
     * Código y cuerpo de la respuesta: el de [HttpURLConnection.getErrorStream] si es un error. Si la conexión no pudo
     * leer la respuesta por la autenticación (pasa con el modo «streaming» y un 401), devuelve el código sin cuerpo en
     * vez de tirar la excepción, así no se confunde con «la Central no responde».
     */
    fun leerBytes(c: HttpURLConnection): Pair<Int, ByteArray> = try {
        val codigo = c.responseCode
        codigo to ((if (codigo < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0))
    } catch (e: HttpRetryException) {
        e.responseCode() to ByteArray(0)
    }

    fun leer(c: HttpURLConnection): Pair<Int, String> = leerBytes(c).let { (codigo, datos) -> codigo to datos.toString(Charsets.UTF_8) }
}
