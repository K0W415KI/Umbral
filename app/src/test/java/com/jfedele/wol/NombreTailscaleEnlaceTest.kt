package com.jfedele.wol

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/**
 * m5 del QA de la 2.3: desde la Central 1.7.1 el enlace trae también el nombre MagicDNS (`h=<ip-ts>,<nombre>,<ip-casa>`).
 * Si en el tailnet del invitado la Central quedó con otra IP, Umbral prueba el nombre, que siempre sirve.
 */
@RunWith(AndroidJUnit4::class)
class NombreTailscaleEnlaceTest {
    private val nombre = "a05-de-juan.tail1234.ts.net"

    @Test fun elNombreCuentaComoTailscale() {
        assertTrue(BuscarCentral.esTailscale(nombre))
        assertTrue(BuscarCentral.esTailscale("A05.Tail1234.TS.NET"))
        assertFalse(BuscarCentral.esTailscale("central.ejemplo.com"))
        assertFalse(BuscarCentral.esTailscale("192.168.0.50"))
        assertEquals("afuera", Central.lugar(nombre))
    }

    @Test fun laInvitacionPruebaLaIpYDespuesElNombre() {
        val enlace = "umbral://unirse?v=1&n=Casa&h=192.168.0.50%2C100.82.129.79%2C$nombre&p=47812&c=" + "c".repeat(43)
        val inv = CuentaCasa.parseInvitacion(enlace)!!
        assertEquals(listOf("100.82.129.79", nombre, "192.168.0.50"), inv.hosts)
    }

    @Test fun elVinculoGuardaElNombre() {
        val alta = """{"clave":"${"k".repeat(43)}","central":{"nombre":"Casa","hosts":["100.82.129.79","$nombre","192.168.0.50"],"puerto":47812,"pasarela":47813}}"""
        val link = CuentaCasa.parseAlta(alta, "Casa", listOf("100.82.129.79", nombre))!!
        assertTrue(nombre in link.hosts)
        // Fuera de casa se prueban primero las de Tailscale (IP y nombre); en el Wi-Fi de casa, la de casa.
        assertEquals(listOf("100.82.129.79", nombre, "192.168.0.50"), Central.orden(link, wifi = false))
        assertEquals("192.168.0.50", Central.orden(link, wifi = true).first())
    }
}
