package com.jfedele.wol

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Rostro «débil» en Android 9 y 10 (prueba 1.3 del QA): Android acepta el rostro, pero la llave protegida no se libera
 * y Umbral pide el PIN del celular aparte (createConfirmDeviceCredentialIntent). El resultado tiene que volver a la
 * Activity: eso necesita androidx.fragment 1.3.0 o posterior (commit d00a1bc). El rostro de verdad no se puede emular;
 * acá se fuerza el mismo camino.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [29])
class PinAparteTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val cofre = CofreDePrueba()

    @Before fun preparar() {
        runCatching { androidx.work.WorkManager.initialize(ctx, androidx.work.Configuration.Builder().build()) }
        PcRepository.cofrePorDefecto = cofre
        CelularDePrueba.matarProceso()
        CelularDePrueba.bloqueoDePantalla(ctx, true)
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = true))
    }

    @After fun limpiar() {
        PcRepository.cofrePorDefecto = CofreAndroid
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun abrirTrasLaBiometria(a: MainActivity) =
        MainActivity::class.java.getDeclaredMethod("abrir", Boolean::class.java).apply { isAccessible = true }.invoke(a, false)

    @Test fun laBiometriaNoLiberaLaLlaveYElPinSi() {
        val a = CelularDePrueba.abrir().get()
        assertEquals(true, CelularDePrueba.estado(a, "bloqueada"))
        abrirTrasLaBiometria(a)                                     // el rostro dio OK, pero la llave sigue cerrada
        val pedido = shadowOf(a).nextStartedActivityForResult
        assertNotNull("tiene que pedir el PIN del celular", pedido)
        assertEquals("android.app.action.CONFIRM_DEVICE_CREDENTIAL", pedido.intent.action)
        cofre.identificado = true                                   // el PIN libera la llave
        shadowOf(a).receiveResult(pedido.intent, Activity.RESULT_OK, null)
        repeat(5) { shadowOf(android.os.Looper.getMainLooper()).idle() }
        assertEquals("con el PIN se abre", false, CelularDePrueba.estado(a, "bloqueada"))
    }

    @Test fun siCancelaElPinSigueBloqueadaYLoDice() {
        val a = CelularDePrueba.abrir().get()
        abrirTrasLaBiometria(a)
        val pedido = shadowOf(a).nextStartedActivityForResult
        assertNotNull(pedido)
        shadowOf(a).receiveResult(pedido.intent, Activity.RESULT_CANCELED, null)
        repeat(5) { shadowOf(android.os.Looper.getMainLooper()).idle() }
        assertEquals(true, CelularDePrueba.estado(a, "bloqueada"))
        assertEquals("No se pudo confirmar que sos vos.", CelularDePrueba.estado(a, "motivo"))
    }
}
