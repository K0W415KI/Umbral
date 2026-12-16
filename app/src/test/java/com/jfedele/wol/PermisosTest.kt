package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PermisosTest {
    @Test fun idaYVueltaConLaCentral() {
        val p = PermisosCasa(equipos = setOf("pc"), monitor = false, camaras = emptySet(), presencia = false)
        assertEquals(p, PermisosCasa.desde(p.json()))
        assertEquals("todas", PermisosCasa.TODOS.json().getString("camaras"))
        assertEquals(PermisosCasa.TODOS, PermisosCasa.desde(null))                      // Central anterior a la 1.7
        assertEquals(PermisosCasa.TODOS, PermisosCasa.desde(JSONObject("""{"equipos":"todos","camaras":"todas"}""")))
    }

    @Test fun queSeMuestra() {
        val p = PermisosCasa(equipos = setOf("pc"), monitor = false, camaras = emptySet(), presencia = false)
        assertTrue(p.veEquipos)
        assertFalse(p.veCamaras)
        assertEquals("1 equipo · sin cámaras · sin Monitor · no ve quién está", p.resumen())
        assertEquals("Ve todo", PermisosCasa.TODOS.resumen())
    }

    @Test fun elMensajeLlevaLosDosLinksEnOrden() {
        val m = Invitar.mensaje("Mamá", "https://login.tailscale.com/admin/invite/abc", "umbral://unirse?v=1&c=x", 48)
        assertTrue(m.indexOf("tailscale.com") < m.indexOf("umbral://unirse"))
        assertTrue(m.contains("vence en 2 días"))
        assertTrue(Invitar.mensaje("Mamá", null, "umbral://unirse?v=1&c=x", 24).contains("te paso aparte el link"))
        assertEquals("7 días", Invitar.textoVigencia(168))
        assertEquals("24 horas", Invitar.textoVigencia(24))
    }

    @Test fun leeInvitacionesYCamaras() {
        val p = Invitar.parsePendientes("""{"invitaciones":[{"id":"i1","nombre":"Mamá","admin":false,"vence":99,"permisos":{"equipos":["pc"]}}]}""")
        assertEquals("Mamá", p.single().nombre)
        assertEquals(setOf("pc"), p.single().permisos.equipos)
        val c = Invitar.parseCreada("""{"id":"i1","nombre":"Mamá","enlace":"umbral://unirse?v=1","vence":99,"codigo":"x"}""")
        assertEquals("umbral://unirse?v=1", c.enlace)
        assertEquals(listOf(Elegible("c1", "Frente")), Invitar.parseCamaras("""{"pasarela":1,"camaras":[{"id":"c1","nombre":"Frente"}]}"""))
    }
}
