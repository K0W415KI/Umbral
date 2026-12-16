package com.jfedele.wol

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jfedele.wol.ui.WolTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Los flujos de las pantallas nuevas de la 2.3, tocando como lo haría una persona. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class FlujosPantallasTest {
    @get:Rule val rule = createComposeRule()

    private val inv = Invitacion("Casa de Juan", listOf("100.64.0.10"), 47812, "codigo-de-prueba-0123456789")

    @Test fun unirseNoDejaSeguirHastaQueUsuarioYContrasenasSirven() {
        var enviado: Pair<String, String>? = null
        rule.setContent {
            WolTheme { UnirseContent(inv, reemplaza = "Casa vieja", paso = PasoUnirse.DATOS, problema = null, onUnirse = { u, c -> enviado = u to c }) }
        }
        rule.onNodeWithText("Este celular ya está vinculado con «Casa vieja». Si te unís a esta casa, la reemplaza.").assertIsDisplayed()
        val boton = rule.onNodeWithText("Unirme a la casa")
        boton.assertIsNotEnabled()
        rule.onNodeWithText("Usuario").performTextInput("Mama.Gomez")
        rule.onNodeWithText("Contraseña").performTextInput("una-clave-larga")
        rule.onNodeWithText("Repetí la contraseña").performTextInput("otra-clave-larga")
        rule.onNodeWithText("Las contraseñas no coinciden").assertIsDisplayed()
        boton.assertIsNotEnabled()
        rule.onNodeWithText("Repetí la contraseña").performTextInput("x")   // sigue sin coincidir
        boton.assertIsNotEnabled()
        boton.performScrollTo()
        assertNull(enviado)
    }

    @Test fun unirseConDatosValidosMandaUsuarioYContrasena() {
        var enviado: Pair<String, String>? = null
        rule.setContent { WolTheme { UnirseContent(inv, reemplaza = null, paso = PasoUnirse.DATOS, problema = "Ese usuario ya existe en la casa: elegí otro.", onUnirse = { u, c -> enviado = u to c }) } }
        rule.onNodeWithText("Ese usuario ya existe en la casa: elegí otro.").assertIsDisplayed()
        rule.onNodeWithText("Usuario").performTextInput("ana")
        rule.onNodeWithText("Contraseña").performTextInput("una-clave-larga")
        rule.onNodeWithText("Repetí la contraseña").performTextInput("una-clave-larga")
        rule.onNodeWithText("Unirme a la casa").performScrollTo().assertIsEnabled().performClick()
        assertEquals("ana" to "una-clave-larga", enviado)
    }

    @Test fun unirseSinTailscaleOfreceInstalarlo() {
        var abrio = 0
        rule.setContent { WolTheme { UnirseContent(inv, reemplaza = null, paso = PasoUnirse.TAILSCALE, problema = null, onTailscale = { abrio++ }) } }
        rule.onNodeWithText("Instalar Tailscale").performClick()
        assertEquals(1, abrio)
    }

    @Test fun invitarArrancaConTodoMenosElMonitor() {
        var invitado: PermisosCasa? = null
        rule.setContent {
            WolTheme {
                InvitarForm(listOf(Elegible("pc", "PC")), listOf(Elegible("frente", "Frente")), enviando = false, problema = null,
                    onCancelar = {}, onInvitar = { _, _, p, _ -> invitado = p })
            }
        }
        rule.onNodeWithText("Crear invitación").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Nombre").performTextInput("Mamá")
        rule.onNodeWithText("Crear invitación").performScrollTo().performClick()
        assertEquals(PermisosCasa(monitor = false), invitado)
    }

    @Test fun pantallaDeBloqueoConLlavePerdidaOfreceEntrarConElUsuario() {
        var volvio = 0
        rule.setContent { WolTheme { PantallaBloqueo("Casa de Juan", "Se sacó el bloqueo de pantalla", onDesbloquear = {}, onVolverAEntrar = { volvio++ }) } }
        rule.onNodeWithText("Umbral está bloqueado").assertIsDisplayed()
        rule.onNodeWithText("Casa de Juan").assertIsDisplayed()
        rule.onNodeWithText("Entrar con mi usuario").performClick()
        assertEquals(1, volvio)
    }

    @Test fun pantallaDeBloqueoPideLaHuellaSola() {
        var pedidas = 0
        rule.setContent { WolTheme { PantallaBloqueo("Casa de Juan", null, onDesbloquear = { pedidas++ }) } }
        rule.waitForIdle()
        assertEquals(1, pedidas)                   // al aparecer
        rule.onNodeWithText("Usar huella").performClick()
        assertEquals(2, pedidas)
    }
}
