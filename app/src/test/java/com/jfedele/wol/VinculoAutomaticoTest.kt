package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VinculoAutomaticoTest {
    @Test fun leeLaRespuestaDeVincularConTailscalePrimero() {
        val l = BuscarCentral.parseVinculo(
            """{"clave":"clave-propia-0123456789abcdef","dispositivo":{"id":"d1","nombre":"moto"},
               "central":{"nombre":"SM-A055M","hosts":["192.168.0.81","100.82.129.79"],"puerto":47812,"pasarela":47813}}"""
        )!!
        assertEquals("SM-A055M", l.name)
        assertEquals(listOf("100.82.129.79", "192.168.0.81"), l.hosts)
        assertEquals(47812, l.port)
        assertEquals("clave-propia-0123456789abcdef", l.key)
    }

    @Test fun rechazaRespuestasIncompletas() {
        assertNull(BuscarCentral.parseVinculo("""{"clave":"corta","central":{"hosts":["100.82.129.79"]}}"""))
        assertNull(BuscarCentral.parseVinculo("""{"clave":"clave-propia-0123456789abcdef","central":{"hosts":[]}}"""))
        assertNull(BuscarCentral.parseVinculo("no es json"))
    }

    @Test fun direcciones() {
        assertTrue(BuscarCentral.esTailscale("100.82.129.79"))
        assertFalse(BuscarCentral.esTailscale("100.128.0.1"))
        assertFalse(BuscarCentral.esTailscale("192.168.0.81"))
        assertTrue(ipDeCasa("192.168.0.80"))
        assertTrue(ipDeCasa("10.0.0.5"))
        assertTrue(ipDeCasa("172.20.1.1"))
        listOf("8.8.8.8", "192.168.0", "192.168.0.80.1", "192.168.0.300", "camara.local").forEach { assertFalse(it, ipDeCasa(it)) }
    }

    @Test fun camarasYDispositivosDeLaAdministracion() {
        val c = CentralAdmin.parseCamaras(
            """{"camaras":[{"id":"frente-a1b2","nombre":"Frente","host":"192.168.0.80","puertoRtsp":554,"puertoOnvif":80,"usuario":"admin","tieneContrasena":true}]}"""
        )
        assertEquals(AdminCamara("frente-a1b2", "Frente", "192.168.0.80", 554, 80, "admin", true), c.single())
        val d = CentralAdmin.parseDispositivos("""{"dispositivos":[{"id":"d1","nombre":"moto edge 60","app":"wol","creado":1,"ultimo":2}]}""")
        assertEquals("wol", d.single().app)
        val id = CentralAdmin.idCamara("Cámara del frente")
        assertTrue(id, Regex("^camara-del-frente-[a-z0-9]{4}$").matches(id))
    }
}
