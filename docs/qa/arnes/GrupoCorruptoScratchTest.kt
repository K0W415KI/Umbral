package com.jfedele.central

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** NO está en el repo de la Central (falla por un bug): un grupo ilegible deja la casa «vacía». */
@RunWith(AndroidJUnit4::class)
class GrupoCorruptoScratchTest {
    @Test fun grupoIlegibleNoDejaLaCasaAbierta() {
        val c = CasaDePrueba()
        try {
            val (admin, _, _) = c.primerAdmin()
            c.guardaGrupo.grupo = c.guardaGrupo.grupo!!.dropLast(5)          // se cortó la escritura
            val r = c.deApp("/api/v1/vincular", JSONObject().put("dispositivo", "Intruso").put("usuario", "intruso").put("contrasena", "clave-del-intruso"))
            // Resultado medido: vincular=201 (el intruso queda como admin) y la clave del admin anterior da 401.
            assertNotEquals(201, r.codigo)
            assertEquals(200, c.pedir("GET", "/api/v1/grupo", admin).codigo)
        } finally { c.cerrar() }
    }
}
