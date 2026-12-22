package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InvitacionesTest {
    private val codigo = "codigo-de-invitacion-0123456789"

    @Test fun leeLaInvitacionConTailscalePrimero() {
        val inv = CuentaCasa.parseInvitacion("umbral://unirse?v=1&n=SM-A055M&h=192.168.0.60%2C100.64.0.10&p=47812&c=$codigo")!!
        assertEquals("SM-A055M", inv.casa)
        assertEquals(listOf("100.64.0.10", "192.168.0.60"), inv.hosts)
        assertEquals(47812, inv.puerto)
        assertEquals(codigo, inv.codigo)
    }

    @Test fun rechazaLoQueNoEsUnaInvitacion() {
        assertNull(CuentaCasa.parseInvitacion(null))
        assertNull(CuentaCasa.parseInvitacion("wolcentral://vincular?v=1&h=100.64.0.10&k=$codigo"))
        assertNull(CuentaCasa.parseInvitacion("umbral://unirse?v=2&h=100.64.0.10&c=$codigo"))      // otra versión
        assertNull(CuentaCasa.parseInvitacion("umbral://unirse?v=1&h=&c=$codigo"))                 // sin direcciones
        assertNull(CuentaCasa.parseInvitacion("umbral://unirse?v=1&h=100.64.0.10&c=corto"))
        assertEquals(Central.DEFAULT_PORT, CuentaCasa.parseInvitacion("umbral://unirse?v=1&h=100.64.0.10&c=$codigo")!!.puerto)
    }

    @Test fun revisaUsuarioYContrasenaAntesDeMandarlos() {
        assertNull(CuentaCasa.problemaCredenciales("Mama", "una-clave-larga", "una-clave-larga"))
        assertNotNull(CuentaCasa.problemaCredenciales("ma", "una-clave-larga", "una-clave-larga"))
        assertNotNull(CuentaCasa.problemaCredenciales("mamá", "una-clave-larga", "una-clave-larga"))
        assertNotNull(CuentaCasa.problemaCredenciales("mama", "corta", "corta"))
        assertEquals("Las contraseñas no coinciden", CuentaCasa.problemaCredenciales("mama", "una-clave-larga", "otra-clave-larga"))
    }

    @Test fun explicaCadaRespuestaDeLaCentral() {
        assertTrue(CuentaCasa.mensaje(410, "codigo_vencido", "").contains("venció"))
        assertTrue(CuentaCasa.mensaje(410, "codigo_usado", "").contains("ya se usó"))
        assertTrue(CuentaCasa.mensaje(409, "usuario_ocupado", "").contains("elegí otro"))
        assertEquals("Esa contraseña es muy común: elegí otra", CuentaCasa.mensaje(400, "contrasena_debil", "esa contraseña es muy común: elegí otra"))
        assertTrue(CuentaCasa.mensaje(429, "", "").contains("esperá"))
    }

    @Test fun laRespuestaDeUnirseSeVuelveElVinculo() {
        val json = """{"clave":"clave-propia-0123456789abcdef","claveAvisos":"avisos-0123456789abcdef",
            "persona":{"id":"p1","nombre":"Mamá","admin":false},
            "central":{"nombre":"SM-A055M","hosts":["192.168.0.60","100.64.0.10"],"puerto":47812,"pasarela":47813}}"""
        val l = CuentaCasa.parseAlta(json, "Casa", listOf("central.tailnet.ts.net"))!!
        assertEquals("SM-A055M", l.name)
        // Desde la 2.3.1 (m5) el nombre MagicDNS cuenta como Tailscale: va con la IP de Tailscale, antes de la de casa.
        assertEquals(listOf("100.64.0.10", "central.tailnet.ts.net", "192.168.0.60"), l.hosts)
        assertEquals("avisos-0123456789abcdef", l.claveAvisos)
        assertNull(CuentaCasa.parseAlta("""{"error":"x"}""", "Casa", emptyList()))
    }
}
