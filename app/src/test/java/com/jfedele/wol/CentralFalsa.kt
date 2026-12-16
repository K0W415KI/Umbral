package com.jfedele.wol

import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread

/**
 * Una «Central» HTTP mínima en localhost para las pruebas: anota cada pedido («MÉTODO ruta Authorization») y contesta
 * siempre [codigo] con [cabeceras] y [cuerpo]. (En las pruebas no está com.sun.net.httpserver.)
 */
class CentralFalsa(
    private val codigo: Int,
    private val cuerpo: String = "",
    private val cabeceras: Map<String, String> = emptyMap(),
) : AutoCloseable {
    private val socket = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
    val puerto: Int get() = socket.localPort
    val pedidos: MutableList<String> = Collections.synchronizedList(mutableListOf())

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val s = runCatching { socket.accept() }.getOrNull() ?: break
                runCatching {
                    s.use {
                        val entrada = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                        val pedido = entrada.readLine() ?: return@use
                        val h = generateSequence { entrada.readLine()?.takeIf { l -> l.isNotEmpty() } }
                            .associate { l -> l.substringBefore(':').trim().lowercase() to l.substringAfter(':').trim() }
                        val largo = h["content-length"]?.toIntOrNull() ?: 0
                        repeat(largo) { entrada.read() }
                        val (metodo, ruta) = pedido.split(' ').let { p -> p[0] to p[1] }
                        pedidos += "$metodo $ruta ${h["authorization"]}"
                        val bytes = cuerpo.toByteArray(Charsets.UTF_8)
                        val respuesta = buildString {
                            append("HTTP/1.1 $codigo X\r\n")
                            cabeceras.forEach { (k, v) -> append("$k: $v\r\n") }
                            append("Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
                        }
                        it.getOutputStream().apply { write(respuesta.toByteArray(Charsets.ISO_8859_1)); write(bytes); flush() }
                    }
                }
            }
        }
    }

    override fun close() = socket.close()
}
