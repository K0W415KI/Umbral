package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/**
 * M5 del informe de QA: la Central contesta los 401 con `WWW-Authenticate: Bearer` y el motivo en el cuerpo. Con el
 * modo «streaming», el HttpURLConnection de la JVM perdía el cuerpo y la persona veía «La Central respondió 401».
 */
@RunWith(AndroidJUnit4::class)
class MotivoDelRechazoTest {
    private fun central401(error: String) =
        CentralFalsa(401, """{"error":"$error","detalle":"x"}""", mapOf("WWW-Authenticate" to "Bearer"))

    @Test fun contrasenaMalaDiceUsuarioOContrasenaIncorrectos() = runBlocking {
        central401("credenciales").use { c ->
            val r = CuentaCasa.entrar(listOf("127.0.0.1"), c.puerto, "juan", "una-clave-mala-1")
            assertEquals(ResultadoCuenta.Problema("credenciales", "Usuario o contraseña incorrectos."), r)
        }
    }

    @Test fun codigoInventadoDiceQueLaInvitacionNoEsValida() = runBlocking {
        central401("codigo_invalido").use { c ->
            val inv = CuentaCasa.parseInvitacion("umbral://unirse?v=1&n=Casa&h=127.0.0.1&p=${c.puerto}&c=inventado-0123456789abcdef")!!
            val r = CuentaCasa.unirse(inv, "tia.nona", "otra-clave-larga-2")
            assertTrue("$r", r is ResultadoCuenta.Problema && r.mensaje.startsWith("La invitación no es válida"))
        }
    }

    @Test fun codigoDeRecuperacionMaloTambienTraeElMotivo() = runBlocking {
        central401("codigo_invalido").use { c ->
            val r = CuentaCasa.recuperar(listOf("127.0.0.1"), c.puerto, "inventado-0123456789abcdef", "otra-clave-larga-2")
            assertTrue("$r", r is ResultadoCuenta.Problema && r.error == "codigo_invalido")
        }
    }
}
