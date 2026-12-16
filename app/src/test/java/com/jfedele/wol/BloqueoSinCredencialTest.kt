package com.jfedele.wol

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * B2 del informe de QA: la persona sacó el bloqueo de pantalla del celular, así que Android borró la llave protegida.
 * Umbral tiene que darse cuenta sin pedir la huella (que ya no puede servir) y ofrecer «Entrar con mi usuario».
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BloqueoSinCredencialTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val cofre = CofreDePrueba()

    @Before fun preparar() {
        runCatching { androidx.work.WorkManager.initialize(ctx, androidx.work.Configuration.Builder().build()) }
        PcRepository.cofrePorDefecto = cofre
        CelularDePrueba.matarProceso()
    }

    @After fun limpiar() {
        PcRepository.cofrePorDefecto = CofreAndroid
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun sinBloqueoDePantallaOfreceEntrarConElUsuario() {
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = true))
        CelularDePrueba.bloqueoDePantalla(ctx, false)
        assertFalse(Bloqueo.disponible(ctx))
        val a = CelularDePrueba.abrir().get()
        val msg = "bloqueada=${CelularDePrueba.estado(a, "bloqueada")} llavePerdida=${CelularDePrueba.estado(a, "llavePerdida")}"
        assertEquals(msg, true, CelularDePrueba.estado(a, "bloqueada"))
        assertEquals("debería ofrecer «Entrar con mi usuario»: $msg", true, CelularDePrueba.estado(a, "llavePerdida"))
        assertTrue(CelularDePrueba.estado(a, "motivo").toString().contains("usuario y contraseña"))
    }

    @Test fun conPinNuevoPeroSinLaLlaveTambienOfreceEntrar() {
        // Sacó el PIN y puso otro: el celular vuelve a ser seguro, pero la llave vieja ya no existe.
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = true))
        CelularDePrueba.bloqueoDePantalla(ctx, true)
        cofre.perdida = true
        val a = CelularDePrueba.abrir().get()
        assertEquals(true, CelularDePrueba.estado(a, "llavePerdida"))
    }

    @Test fun elMigradoSinUsuarioSabeQueNecesitaUnaInvitacion() {
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = true), sinUsuario = true)
        CelularDePrueba.bloqueoDePantalla(ctx, false)
        val a = CelularDePrueba.abrir().get()
        assertEquals(true, CelularDePrueba.estado(a, "llavePerdida"))
        assertTrue(CelularDePrueba.estado(a, "motivo").toString().contains("invitación nueva"))
    }

    /**
     * Encontrado en el emulador: sin PIN pero con una huella todavía registrada (el PIN se sacó sin pasar por
     * Configuración), la clave nueva se volvía a cifrar con la llave protegida y en cada apertura pedía entrar de nuevo.
     */
    @Test fun sinPinAunqueQuedeUnaHuellaLaClaveNuevaVaConLaLlaveSimple() {
        CelularDePrueba.bloqueoDePantalla(ctx, false)
        org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(
            ctx.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(true)
        assertFalse("sin bloqueo de pantalla no hay con qué identificarse", Bloqueo.disponible(ctx))
        PcRepository(ctx).saveCentral(CentralLink("Casa", listOf("127.0.0.1"), 1, "clave-completa-nueva", 1, "clave-de-avisos"))
        CelularDePrueba.matarProceso()
        assertEquals(EstadoClave.LISTA, PcRepository(ctx).estadoClave(Bloqueo.dispositivoSeguro(ctx)))
        val a = CelularDePrueba.abrir().get()
        assertEquals("no vuelve a pedir entrar", false, CelularDePrueba.estado(a, "llavePerdida"))
    }

    @Test fun volverAEntrarOlvidaLaLlavePerdida() {
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = true))
        CelularDePrueba.bloqueoDePantalla(ctx, false)
        val a = CelularDePrueba.abrir().get()
        MainActivity::class.java.getDeclaredMethod("volverAEntrar").apply { isAccessible = true }.invoke(a)
        assertTrue(cofre.olvidoProtegida)
        assertNull(PcRepository(ctx).loadCentral())
    }

    @Test fun conLaLlaveYElPinSigueOfreciendoLaHuella() {
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = true))
        CelularDePrueba.bloqueoDePantalla(ctx, true)
        val a = CelularDePrueba.abrir().get()
        assertEquals(true, CelularDePrueba.estado(a, "bloqueada"))
        assertEquals(false, CelularDePrueba.estado(a, "llavePerdida"))
    }
}
