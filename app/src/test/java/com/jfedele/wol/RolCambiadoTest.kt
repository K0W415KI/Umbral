package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Central issue #10 (1.7.2): cuando el panel, la pantalla de la Central u otro administrador le cambian el rol a
 * alguien, la Central anota `rol_cambiado` con esa persona en `miembro`. QA del 22/12/2026: la persona nombrada no se
 * enteraba, porque Umbral no muestra las novedades que hablan de uno mismo, y el aviso caía en el canal de Equipos.
 */
@RunWith(AndroidJUnit4::class)
class RolCambiadoTest {
    private fun novedad(id: Long, tipo: String, miembro: String?) =
        NovedadCentral(id, 1_765_800_000_000L, tipo, "Juan ahora administra la casa", "Desde la pantalla de la Central.", "info", miembro)

    @Test fun elCambioDeRolVaAlCanalDeCasa() {
        assertEquals(CanalAviso.CASA, CanalAviso.de("rol_cambiado"))
        // Central 1.7.2: sacar a alguien o revocarle un dispositivo también queda anotado para quienes administran.
        assertEquals(CanalAviso.CASA, CanalAviso.de("persona_sacada"))
        assertEquals(CanalAviso.CASA, CanalAviso.de("dispositivo_revocado"))
    }

    @Test fun aQuienNombranAdministradorLeLlegaElAviso() {
        val lote = Avisos.parse("""{"ultimo":4,"yo":"p-juan","novedades":[
            {"id":3,"ts":1,"tipo":"llego","titulo":"Juan llegó a casa","texto":"","miembro":"p-juan"},
            {"id":4,"ts":2,"tipo":"rol_cambiado","titulo":"Juan ahora administra la casa","texto":"Desde la pantalla de la Central.","miembro":"p-juan"}]}""")
        // Que llegó él mismo no se le avisa; que ahora administra, sí.
        assertEquals(listOf("rol_cambiado"), Avisos.aMostrar(lote.novedades, lote.yo).map { it.tipo })
    }

    @Test fun loDeLosDemasSeSigueMostrando() {
        val lista = listOf(novedad(1, "rol_cambiado", "p-ana"), novedad(2, "llego", "p-ana"), novedad(3, "llego", "p-juan"))
        assertEquals(listOf(1L, 2L), Avisos.aMostrar(lista, "p-juan").map { it.id })
    }
}
