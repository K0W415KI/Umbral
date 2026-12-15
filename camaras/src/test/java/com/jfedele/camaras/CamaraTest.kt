package com.jfedele.camaras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class CamaraTest {
    private val cam = Camara("Frente", "192.0.2.10", "thingino", "p@ss:w/o#rd ñ")

    @Test
    fun `la contraseña va codificada en la URL RTSP`() {
        assertEquals("rtsp://thingino:p%40ss%3Aw%2Fo%23rd%20%C3%B1@192.0.2.10:554/ch1", cam.urlRtsp(Calidad.LIVIANA))
        assertEquals("rtsp://thingino:p%40ss%3Aw%2Fo%23rd%20%C3%B1@192.0.2.10:554/ch0", cam.urlRtsp(Calidad.ALTA))
    }

    @Test
    fun `Dahua usa realmonitor con la query`() {
        val d = cam.copy(usuario = "admin", tipo = Camara.DAHUA)
        assertEquals("rtsp://admin:p%40ss%3Aw%2Fo%23rd%20%C3%B1@192.0.2.10:554/cam/realmonitor?channel=1&subtype=1", d.urlRtsp(Calidad.LIVIANA))
        assertEquals("/cam/realmonitor?channel=1&subtype=0", d.rutaRtsp(Calidad.ALTA))
        // La URI que arma Media3 conserva la query.
        assertEquals("channel=1&subtype=0", java.net.URI(d.urlRtsp(Calidad.ALTA)).rawQuery)
    }

    @Test
    fun `IPv6 entre corchetes`() {
        assertEquals("http://[fd7a::1]:80/onvif/ptz_service", cam.copy(host = "fd7a::1").urlOnvif("ptz_service"))
    }

    @Test
    fun `toString no muestra la contraseña`() {
        assertFalse(cam.toString().contains("p@ss"))
    }
}
