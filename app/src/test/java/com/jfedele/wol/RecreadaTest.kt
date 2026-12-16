package com.jfedele.wol

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * B1 del informe de QA: Android mata a Umbral en segundo plano y después la recrea desde Recientes con el estado
 * guardado («bloqueada = false»). Tiene que pedir la huella igual y no mandarle nunca a la Central la marca
 * [PcRepository.SIN_CLAVE] (contaría como intento fallido y la Central bloquearía el celular).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RecreadaTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val cofre = CofreDePrueba()
    private val central = CentralFalsa(401, cabeceras = mapOf("WWW-Authenticate" to "Bearer"))
    private val pedidos get() = central.pedidos

    @Before fun preparar() {
        runCatching { androidx.work.WorkManager.initialize(ctx, androidx.work.Configuration.Builder().build()) }
        PcRepository.cofrePorDefecto = cofre
        CelularDePrueba.bloqueoDePantalla(ctx, true)
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = true), central.puerto)
    }

    @After fun limpiar() {
        central.close()
        PcRepository.cofrePorDefecto = CofreAndroid
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun recreadaDespuesDeMorirElProcesoPideLaHuella() {
        CelularDePrueba.matarProceso()
        val a = CelularDePrueba.abrir(Bundle().apply { putBoolean("bloqueada", false) }).get()
        assertEquals("recreada sin huella", true, CelularDePrueba.estado(a, "bloqueada"))
        assertEquals("tiene que ofrecer la huella, no volver a entrar", false, CelularDePrueba.estado(a, "llavePerdida"))
        assertTrue("con la clave sin desbloquear no se le pide nada a la Central: $pedidos", pedidos.isEmpty())
    }

    @Test fun alRotarLaPantallaNoVuelveAPedirLaHuella() {
        cofre.identificado = true
        val c = CelularDePrueba.abrir()
        val a = c.get()
        assertEquals(true, CelularDePrueba.estado(a, "bloqueada"))
        MainActivity::class.java.getDeclaredMethod("abrir", Boolean::class.java).apply { isAccessible = true }.invoke(a, false)
        assertEquals(false, CelularDePrueba.estado(a, "bloqueada"))
        // Mismo proceso, Activity nueva (cambio de configuración que no está en configChanges).
        val r = c.recreate().get()
        assertEquals("en el mismo proceso, desbloqueada sigue desbloqueada", false, CelularDePrueba.estado(r, "bloqueada"))
    }

    @Test fun recreadaEnElMismoProcesoDespuesDeCincoMinutosPideLaHuella() {
        // «No conservar actividades»: Android destruye la Activity al ir al inicio, pero el proceso sigue vivo.
        cofre.identificado = true
        val c = CelularDePrueba.abrir()
        MainActivity::class.java.getDeclaredMethod("abrir", Boolean::class.java).apply { isAccessible = true }.invoke(c.get(), false)
        assertEquals(false, CelularDePrueba.estado(c.get(), "bloqueada"))
        val estado = Bundle().apply { putBoolean("bloqueada", false) }
        c.pause().stop().saveInstanceState(estado).destroy()
        val campo = MainActivity::class.java.getDeclaredField("enSegundoPlanoDesde").apply { isAccessible = true }
        assertTrue("onStop anotó cuándo pasó a segundo plano", campo.getLong(null) > 0)
        campo.setLong(null, System.currentTimeMillis() - (Bloqueo.MINUTOS * 60_000L + 1_000))
        val a = CelularDePrueba.abrir(estado).get()
        assertEquals("volvió después de 5 minutos: huella", true, CelularDePrueba.estado(a, "bloqueada"))
    }

    @Test fun nuncaSeMandaLaMarcaDeClaveBloqueada() = runBlocking {
        val cargado = PcRepository(ctx).loadCentral()!!
        assertEquals(PcRepository.SIN_CLAVE, cargado.key)
        assertEquals(CentralResult.Bloqueada, Central.grupo(cargado))
        assertEquals(CentralResult.Bloqueada, Central.pcs(cargado))
        assertEquals(CentralResult.Bloqueada, Central.camaras(cargado))
        assertTrue("no tiene que salir ningún pedido: $pedidos", pedidos.isEmpty())
    }

    @Test fun elEstadoDeLaClaveSinIdentificarse() {
        val repo = PcRepository(ctx, cofre)
        assertEquals(EstadoClave.BLOQUEADA, repo.estadoClave(dispositivoSeguro = true))
        cofre.identificado = true
        repo.desbloquear()
        assertEquals(EstadoClave.LISTA, repo.estadoClave(dispositivoSeguro = true))
        repo.olvidarDeMemoria()
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear().commit()
        assertEquals(EstadoClave.SIN_VINCULO, repo.estadoClave(dispositivoSeguro = true))
    }
}
