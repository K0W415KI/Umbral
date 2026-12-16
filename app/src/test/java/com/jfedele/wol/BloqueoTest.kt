package com.jfedele.wol

import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BloqueoTest {
    @Test fun vuelveAPedirLaHuellaDespuesDeCincoMinutos() {
        val ahora = 10_000_000L
        assertFalse(Bloqueo.vencido(0, ahora))                                   // nunca se fue a segundo plano
        assertFalse(Bloqueo.vencido(ahora - 4 * 60_000, ahora))
        assertTrue(Bloqueo.vencido(ahora - 5 * 60_000, ahora))
    }

    @Test fun conQueSePuedeIdentificarSegunLaVersion() {
        assertEquals(BIOMETRIC_STRONG or DEVICE_CREDENTIAL, Bloqueo.autenticadores(30))
        // En Android 9 y 10 «biometría fuerte o PIN» no está soportado.
        assertEquals(BIOMETRIC_WEAK or DEVICE_CREDENTIAL, Bloqueo.autenticadores(29))
        assertEquals(BIOMETRIC_WEAK or DEVICE_CREDENTIAL, Bloqueo.autenticadores(26))
    }
}
