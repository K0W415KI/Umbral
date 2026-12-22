package com.jfedele.wol

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jfedele.wol.ui.WolTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Central issue #10: sacar el último dispositivo de una persona avisa que se queda sin dispositivos y ofrece sacarla;
 * si administra, lo advierte de forma explícita. En la ficha de Casa y en «Administrar la Central».
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class UltimoDispositivoTest {
    @get:Rule val rule = createComposeRule()

    private val ahora = 1_765_800_000_000L
    private val viejo = DispositivoCasa("d1", "motorola edge 60 fusion", ahora - 3 * 86_400_000L)
    private val fantasma = Miembro("p1", "Juan (celular viejo)", "motorola edge 60 fusion", admin = true, lugar = null,
        ultimo = viejo.ultimo, usuario = "juan", permisos = PermisosCasa.TODOS, dispositivos = listOf(viejo))

    @Test fun laCentralNuevaDiceDeQuienEsYSiEsElUnico() {
        val l = CentralAdmin.parseDispositivos("""{"dispositivos":[
            {"id":"d1","nombre":"Juan","app":"wol","creado":1,"ultimo":2,"modelo":"motorola edge 60 fusion","persona":"p1","admin":true,"tieneUsuario":true,"unico":true},
            {"id":"d2","nombre":"Ana","app":"wol","creado":3,"ultimo":4}]}""")
        assertEquals(AdminDispositivo("d1", "Juan", "wol", 1, 2, "motorola edge 60 fusion", "p1", admin = true, tieneUsuario = true, unico = true), l[0])
        // Una Central anterior a la 1.7.2 no lo dice: no se avisa de más ni se ofrece sacar a nadie.
        assertFalse(l[1].unico)
        assertFalse(l[1].admin)
        assertNull(l[1].persona)
    }

    // La ficha de una persona (MiembroDialog) no se puede dibujar en Robolectric: se queda midiendo texto hasta agotar
    // la memoria, también sin estos cambios. Se prueba la confirmación directamente; el recorrido completo, en el emulador.
    @Test fun avisaQueSeQuedaSinDispositivosYOfreceSacarla() {
        var sacados = 0
        var personas = 0
        rule.setContent {
            WolTheme(dark = true) {
                ConfirmarSacarDispositivo(fantasma, viejo, onSoloDispositivo = { sacados++ }, onSacarPersona = { personas++ }, onCancelar = {}, ahora = ahora)
            }
        }
        rule.onNodeWithText("¿Sacar motorola edge 60 fusion de Juan (celular viejo)?").assertIsDisplayed()
        rule.onNodeWithText("Usado hace 3 días").assertIsDisplayed()
        rule.onNodeWithText("se queda sin dispositivos", substring = true).assertIsDisplayed()
        rule.onNodeWithText("administra la casa: sin dispositivos sigue administrando", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Sacar a Juan (celular viejo) de la casa").performClick()
        rule.onNodeWithText("Sacar sólo el dispositivo").performClick()
        assertEquals(1, personas)
        assertEquals(1, sacados)
    }

    @Test fun cancelarNoSacaNada() {
        var sacados = 0
        rule.setContent {
            WolTheme(dark = true) {
                ConfirmarSacarDispositivo(fantasma, viejo, onSoloDispositivo = { sacados++ }, onSacarPersona = { sacados++ }, onCancelar = {}, ahora = ahora)
            }
        }
        rule.onNodeWithText("Cancelar").performClick()
        assertEquals(0, sacados)
    }

    @Test fun conVariosDispositivosNoAvisa() {
        var sacados = 0
        val conTablet = fantasma.copy(admin = false, dispositivos = listOf(viejo, DispositivoCasa("d3", "Galaxy Tab A9", ahora)))
        rule.setContent {
            WolTheme(dark = true) {
                ConfirmarSacarDispositivo(conTablet, viejo, onSoloDispositivo = { sacados++ }, onSacarPersona = {}, onCancelar = {}, ahora = ahora)
            }
        }
        rule.onNodeWithText("se queda sin dispositivos", substring = true).assertDoesNotExist()
        rule.onNodeWithText("de la casa", substring = true).assertDoesNotExist()
        rule.onNodeWithText("Sacar").performClick()
        assertEquals(1, sacados)
    }

    @Test fun sinUsuarioDiceQueSaleDeLaCasa() {
        rule.setContent {
            WolTheme(dark = true) {
                ConfirmarSacarDispositivo(fantasma.copy(usuario = null, admin = false), viejo, {}, {}, {}, ahora)
            }
        }
        rule.onNodeWithText("no tiene usuario: al sacarlo", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Sacarlo y que Juan (celular viejo) salga").assertIsDisplayed()
    }

    @Test fun enAdministrarLaCentralTambien() {
        var revocados = 0
        var personas = 0
        val d = AdminDispositivo("d1", "Juan", "wol", ahora - 4 * 86_400_000L, ahora - 3 * 86_400_000L,
            "motorola edge 60 fusion", "p1", admin = true, tieneUsuario = true, unico = true)
        rule.setContent {
            WolTheme(dark = true) { ConfirmarRevocar(d, onRevocar = { revocados++ }, onSacarPersona = { personas++ }, onCancelar = {}) }
        }
        rule.onNodeWithText("Juan se queda sin dispositivos", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Juan administra la casa", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Revocar sólo el dispositivo").performClick()
        rule.onNodeWithText("Sacar a Juan de la casa").performClick()
        assertEquals(1, revocados)
        assertEquals(1, personas)
    }

    /**
     * QA del 22/12/2026 (emulador): un miembro migrado de la 1.6 se llama como su celular («Google Android SDK built for
     * x86_64»). Con ese nombre, «Sacar a … de la casa» ocupa dos renglones y «Cancelar» quedaba encimado.
     */
    @Test fun conUnNombreLargoLosBotonesNoSeEnciman() {
        val largo = "Google Android SDK built for x86_64"
        fun sinEncimarse(sacar: String) {
            val a = rule.onNodeWithText(sacar).assertIsDisplayed().getUnclippedBoundsInRoot()
            val c = rule.onNodeWithText("Cancelar").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("«Cancelar» ($c) tiene que quedar debajo de «$sacar» ($a)", c.top >= a.bottom)
        }
        val d = AdminDispositivo("d1", largo, "wol", ahora - 4 * 86_400_000L, ahora - 3 * 86_400_000L,
            largo, "p1", admin = true, tieneUsuario = true, unico = true)
        var enCasa by androidx.compose.runtime.mutableStateOf(false)
        rule.setContent {
            WolTheme(dark = true) {
                if (!enCasa) ConfirmarRevocar(d, onRevocar = {}, onSacarPersona = {}, onCancelar = {})
                else ConfirmarSacarDispositivo(fantasma.copy(nombre = largo), viejo.copy(modelo = largo), {}, {}, {}, ahora)
            }
        }
        sinEncimarse("Sacar a $largo de la casa")
        enCasa = true
        rule.waitForIdle()
        sinEncimarse("Sacar a $largo de la casa")
    }

    /**
     * QA-7 y QA-8: con dos registros del mismo modelo, la lista y la confirmación dicen cuál es este celular, y avisan
     * si la persona es la misma con la que se entró a administrar.
     */
    @Test fun marcaEsteCelularYLaPersonaDeLaSesion() {
        val viejoD = AdminDispositivo("d1", "Juan", "wol", 1, 2, "motorola edge 60 fusion", "p-viejo", admin = true, tieneUsuario = true, unico = true)
        val nuevoD = AdminDispositivo("d2", "Juan", "wol", 3, 4, "motorola edge 60 fusion", "p-nuevo", admin = true, tieneUsuario = false, unico = true)
        // Entró con la cuenta del registro viejo desde el celular nuevo.
        val conCuenta = CentralAdmin.marcar(listOf(viejoD, nuevoD), miDispositivo = "d2", personaSesion = "p-viejo", conClaveDelCelular = false)
        assertEquals(listOf(false, true), conCuenta.map { it.este })
        assertEquals(listOf(true, false), conCuenta.map { it.deLaSesion })
        // Entró con la clave del propio celular: la persona de la sesión es la dueña de este celular.
        val conClave = CentralAdmin.marcar(listOf(viejoD, nuevoD), miDispositivo = "d2", personaSesion = null, conClaveDelCelular = true)
        assertEquals(listOf(false, true), conClave.map { it.deLaSesion })
        // Sin saber cuál es este celular (Central anterior, clave bloqueada) no se marca nada.
        assertTrue(CentralAdmin.marcar(listOf(viejoD, nuevoD), null, null, true).none { it.este || it.deLaSesion })
        assertEquals("p-viejo", CentralAdmin.parsePersonaSesion("""{"usuario":"juan","persona":"p-viejo","rol":"PANEL"}"""))
        assertNull(CentralAdmin.parsePersonaSesion("""{"usuario":"juan","persona":null,"rol":"PANEL"}"""))
        assertNull(CentralAdmin.parsePersonaSesion("""{"usuario":"juan"}"""))

        rule.setContent { WolTheme(dark = true) { ConfirmarRevocar(conCuenta[0], onRevocar = {}, onSacarPersona = {}, onCancelar = {}) } }
        rule.onNodeWithText("es la persona con la que entraste a administrar", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Es este celular", substring = true).assertDoesNotExist()
    }

    @Test fun avisaAntesDeRevocarEsteCelular() {
        val d = AdminDispositivo("d2", "Juan", "wol", 3, 4, "motorola edge 60 fusion", "p-nuevo", admin = true, tieneUsuario = false, unico = true, este = true)
        rule.setContent { WolTheme(dark = true) { ConfirmarRevocar(d, onRevocar = {}, onSacarPersona = {}, onCancelar = {}) } }
        rule.onNodeWithText("Es este celular: al revocarlo, Umbral deja de entrar a la casa desde acá.").assertIsDisplayed()
    }
}
