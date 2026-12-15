package com.jfedele.camaras

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Direcciones de documentación (RFC 5737 y el rango de Tailscale): nada de la casa real. */
class FuenteTest {

    @Test
    fun `lee las camaras con credenciales de la Central`() {
        val l = CamarasJson.leer(
            """{"pasarela":47813,"camaras":[{"id":"frente","nombre":"Frente","host":"192.0.2.10","puertoRtsp":554,
               "puertoOnvif":80,"usuario":"thingino","contrasena":"ejemplo"}]}"""
        )!!
        assertEquals(listOf(Camara("Frente", "192.0.2.10", "thingino", "ejemplo", 554, 80, "frente")), l)
    }

    @Test
    fun `lee el tipo, con thingino por defecto y admin para Dahua`() {
        val l = CamarasJson.leer(
            """{"camaras":[{"id":"a","nombre":"A","host":"192.0.2.11","tipo":"dahua"},
               {"id":"b","nombre":"B","host":"192.0.2.12","tipo":"otra"}]}"""
        )!!
        assertEquals(Camara.DAHUA, l[0].tipo)
        assertEquals("admin", l[0].usuario)
        assertEquals(Camara.THINGINO, l[1].tipo)
        assertEquals("thingino", l[1].usuario)
    }

    @Test
    fun `sin direcciones (clave vieja o Central vieja) devuelve null`() {
        assertNull(CamarasJson.leer("""{"camaras":[{"id":"frente","nombre":"Frente"}]}"""))
        assertEquals(emptyList<Camara>(), CamarasJson.leer("""{"camaras":[]}"""))
        assertNull(CamarasJson.leer("no es json"))
    }

    @Test
    fun `el acceso a la Central no muestra la clave`() {
        assertFalse(AccesoCentral(listOf("100.64.0.10"), 47812, 47813, "clave-secreta").toString().contains("secreta"))
    }

    /** Pasarela de prueba con el mismo protocolo que la de la Central: saludo, OK y después eco del RTSP. */
    private fun pasarela(responder: (String) -> String): ServerSocket {
        val s = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        thread(isDaemon = true) {
            val c = s.accept()
            val r = BufferedReader(InputStreamReader(c.getInputStream()))
            val respuesta = responder(r.readLine())
            c.getOutputStream().write("$respuesta\r\n".toByteArray())
            if (respuesta == "OK") {
                // En el mismo paquete que el OK ya viene RTSP: la fábrica no tiene que comérselo.
                c.getOutputStream().write("RTSP/1.0 200 OK\r\n".toByteArray())
                c.getOutputStream().flush()
                r.readLine()?.let { c.getOutputStream().write("eco:$it\n".toByteArray()); c.getOutputStream().flush() }
            }
            Thread.sleep(200)
            c.close()
        }
        return s
    }

    @Test
    fun `la fabrica se presenta y entrega el socket listo para RTSP`() {
        var saludo = ""
        val s = pasarela { saludo = it; "OK" }
        val sock = FabricaPasarela("127.0.0.1", s.localPort, "frente", "clave").createSocket("192.0.2.10", 554)
        sock.use {
            val r = BufferedReader(InputStreamReader(it.getInputStream()))
            assertEquals("RTSP/1.0 200 OK", r.readLine())
            it.getOutputStream().write("OPTIONS rtsp://192.0.2.10:554/ch1 RTSP/1.0\n".toByteArray())
            assertEquals("eco:OPTIONS rtsp://192.0.2.10:554/ch1 RTSP/1.0", r.readLine())
        }
        assertEquals("CAMARA/1 frente clave", saludo)
        s.close()
    }

    @Test
    fun `si la Central rechaza la clave lo avisa`() {
        val s = pasarela { "ERROR clave" }
        try {
            FabricaPasarela("127.0.0.1", s.localPort, "frente", "mala").createSocket("192.0.2.10", 554)
            fail("tenía que fallar")
        } catch (e: CentralError) {
            assertTrue(e.clave)
            assertTrue(e.message!!.startsWith("Central: "))
        }
        s.close()
    }
}
