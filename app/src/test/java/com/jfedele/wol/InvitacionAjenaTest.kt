package com.jfedele.wol

import org.junit.Assert.*
import org.junit.Test

/**
 * m9 del QA de la 2.3: un enlace `umbral://unirse` armado por un tercero podía apuntar a cualquier host, y el usuario y
 * la contraseña que eligiera la persona viajaban ahí. Ahora sólo se aceptan direcciones de casa o de Tailscale.
 */
class InvitacionAjenaTest {
    private val c = "c".repeat(43)
    private fun inv(h: String) = CuentaCasa.parseInvitacion("umbral://unirse?v=1&n=Casa&h=$h&p=47812&c=$c")

    @Test fun direccionesDeCasaYDeTailscale() {
        for (h in listOf("192.168.0.50", "10.0.2.2", "172.20.1.1", "100.82.129.79", "127.0.0.1", "a05.tail1234.ts.net", "fd7a:115c:a1e0::1"))
            assertTrue(h, CuentaCasa.direccionDeCasa(h))
        for (h in listOf("8.8.8.8", "172.32.0.1", "100.128.0.1", "192.169.0.1", "malo.com", "central.ts.net.malo.com", "1.2.3", "01.2.3.4", "2001:db8::1", ""))
            assertFalse(h, CuentaCasa.direccionDeCasa(h))
    }

    @Test fun unEnlaceAjenoNoSeAbre() {
        assertNull(inv("8.8.8.8"))
        assertNull(inv("malo.example.com"))
        assertTrue(CuentaCasa.pareceInvitacion("umbral://unirse?v=1&n=Casa&h=8.8.8.8&p=47812&c=$c"))
    }

    @Test fun lasDireccionesAjenasSeDescartan() {
        assertEquals(listOf("100.82.129.79", "192.168.0.50"), inv("8.8.8.8%2C192.168.0.50%2C100.82.129.79")!!.hosts)
    }
}
