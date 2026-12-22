package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** n2 del re-QA: un error de la Central (500, 503) se mostraba como «La Central no responde». */
@RunWith(AndroidJUnit4::class)
class ErrorDeLaCentralTest {
    private fun link(puerto: Int) = CentralLink("Casa", listOf("127.0.0.1"), puerto, "clave-completa-0123456789")

    @Test fun un503TraeElMotivo() = runBlocking {
        CentralFalsa(503, """{"error":"grupo_ilegible","detalle":"no se pudo leer el grupo guardado"}""").use { c ->
            val r = Central.grupo(link(c.puerto))
            assertEquals(CentralResult.Rejected(503, "grupo_ilegible", "no se pudo leer el grupo guardado"), r)
            assertEquals("La Central no puede leer los datos de la casa. Revisala en su pantalla o en el panel.", problemaCasa(503, "grupo_ilegible", ""))
        }
    }

    @Test fun un500NoEsNoResponde() = runBlocking {
        CentralFalsa(500, """{"error":"error_interno"}""").use { c ->
            assertEquals(CentralResult.Rejected(500, "error_interno", ""), Central.grupo(link(c.puerto)))
            assertEquals("La Central tuvo un problema.", problemaCasa(500, "error_interno", ""))
        }
    }

    @Test fun soloUn403EsTodaviaNoSosMiembro() {
        assertTrue(problemaCasa(403, "necesita_invitacion", "").startsWith("Este celular todavía no es miembro"))
        assertFalse(problemaCasa(404, "", "no existe").startsWith("Este celular todavía no es miembro"))
    }
}
