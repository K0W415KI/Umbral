package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CasaTest {
    private val ahora = 10_000_000_000L
    private fun m(lugar: String?, haceMin: Long, admin: Boolean = false) =
        Miembro("x", "Ana", "moto g", admin, lugar, ahora - haceMin * 60_000)

    @Test fun leeElGrupo() {
        val g = Central.parseGrupo(
            """{"yo":"a","administro":true,"miembros":[
                {"id":"a","nombre":"Joni","modelo":"moto edge","admin":true,"lugar":"casa","ultimo":5},
                {"id":"b","nombre":"Ana","modelo":"galaxy","admin":false,"lugar":null,"ultimo":7}]}""",
        )
        assertEquals("a", g.yo)
        assertTrue(g.administro)
        assertEquals(2, g.miembros.size)
        assertEquals("casa", g.miembros[0].lugar)
        assertNull(g.miembros[1].lugar)
        assertFalse(g.miembros[1].admin)
        // Sin ser miembro (la administración por panel) no hay «yo».
        assertNull(Central.parseGrupo("""{"yo":null,"administro":true,"miembros":[]}""").yo)
    }

    @Test fun dondeEstaCadaUno() {
        assertEquals(Donde.CASA, donde(m("casa", 5), ahora))
        assertEquals(Donde.AFUERA, donde(m("afuera", 20), ahora))
        assertEquals(Donde.NO_SE, donde(m(null, 1), ahora))
        assertEquals(Donde.NO_SE, donde(m("casa", 60), ahora))              // un aviso viejo no dice nada del presente
        assertEquals("En casa · hace 5 min", estadoMiembro(m("casa", 5), ahora))
        assertEquals("Afuera · recién", estadoMiembro(m("afuera", 0), ahora))
        assertEquals("Estuvo en casa · hace 3 h", estadoMiembro(m("casa", 180), ahora))
        assertEquals("Se conectó hace 2 días", estadoMiembro(m(null, 2 * 24 * 60), ahora))
    }

    @Test fun enUnWiFiPruebaPrimeroLaRedDeCasa() {
        val link = CentralLink("Central", listOf("100.64.0.10", "192.168.0.60"), 47812, "k".repeat(20))
        assertEquals(listOf("192.168.0.60", "100.64.0.10"), Central.orden(link, wifi = true))
        assertEquals(listOf("100.64.0.10", "192.168.0.60"), Central.orden(link, wifi = false))
        assertEquals("casa", Central.lugar("192.168.0.60"))
        assertEquals("afuera", Central.lugar("100.64.0.10"))
    }

    @Test fun elVinculoGuardaLaPasarela() {
        val l = CentralLink("Central", listOf("100.64.0.10"), 47812, "k".repeat(20), pasarela = 50000)
        assertEquals(50000, CentralLink.fromJson(l.toJson())!!.pasarela)
        val viejo = l.toJson().apply { remove("pasarela") }                     // guardado por una versión anterior
        assertEquals(Central.DEFAULT_PASARELA, CentralLink.fromJson(viejo)!!.pasarela)
        val v = BuscarCentral.parseVinculo(
            """{"clave":"${"c".repeat(20)}","central":{"nombre":"Central","hosts":["192.168.0.60","100.64.0.10"],"puerto":47812,"pasarela":47900}}""",
        )!!
        assertEquals(47900, v.pasarela)
        assertEquals("100.64.0.10", v.hosts.first())
    }
}
