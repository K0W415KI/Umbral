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
import org.xmlpull.v1.XmlPullParser

/**
 * M3 del informe de QA: el respaldo de Android se llevaba las claves cifradas (y las versiones anteriores, en claro) a
 * otro celular, donde no hay llave para leerlas, y la app quedaba abierta mandando «(bloqueada)».
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RespaldoTest {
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

    /** Lo que excluye una regla de respaldo: «dominio/archivo» de cada <exclude>, por sección. */
    private fun excluidos(xml: Int): Map<String, Set<String>> {
        val p = ctx.resources.getXml(xml)
        val r = mutableMapOf<String, MutableSet<String>>()
        var seccion = ""
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.name) {
                "exclude" -> r.getOrPut(seccion) { mutableSetOf() } += p.getAttributeValue(null, "domain") + "/" + p.getAttributeValue(null, "path")
                else -> seccion = p.name
            }
        }
        return r
    }

    @Test fun lasClavesNoVanAlRespaldo() {
        // Los dos atributos del manifest: Android 11 o anterior usa uno y Android 12 o posterior, el otro.
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("""android:fullBackupContent="@xml/reglas_respaldo""""))
        assertTrue(manifest.contains("""android:dataExtractionRules="@xml/reglas_extraccion""""))
        assertTrue("${excluidos(R.xml.reglas_respaldo)}", excluidos(R.xml.reglas_respaldo).values.flatten().containsAll(setOf("sharedpref/wol.xml", "sharedpref/camaras_modulo.xml")))
        val extraccion = excluidos(R.xml.reglas_extraccion)
        for (seccion in listOf("cloud-backup", "device-transfer")) {
            assertTrue("$seccion: $extraccion", extraccion[seccion].orEmpty().containsAll(setOf("sharedpref/wol.xml", "sharedpref/camaras_modulo.xml")))
        }
    }

    @Test fun unRespaldoRestauradoConLaHuellaApagadaOfreceEntrar() {
        // La huella apagada: la completa va con la llave simple (s1:), que en otro celular no existe.
        CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = false))
        CelularDePrueba.bloqueoDePantalla(ctx, true)
        cofre.deOtroCelular = true
        assertEquals(EstadoClave.PERDIDA, PcRepository(ctx).estadoClave(dispositivoSeguro = true))
        val a = CelularDePrueba.abrir().get()
        assertEquals(true, CelularDePrueba.estado(a, "bloqueada"))
        assertEquals(true, CelularDePrueba.estado(a, "llavePerdida"))
    }

    @Test fun conLaHuellaApagadaYLaLlaveDeEsteCelularAbreDirecto() {
        Bloqueo.activar(ctx, false)
        try {
            CelularDePrueba.guardarVinculo(ctx, cofre.cifrar("clave-completa-123", protegida = false))
            CelularDePrueba.bloqueoDePantalla(ctx, true)
            assertEquals(EstadoClave.LISTA, PcRepository(ctx).estadoClave(dispositivoSeguro = true))
            val a = CelularDePrueba.abrir().get()
            assertEquals(false, CelularDePrueba.estado(a, "bloqueada"))
        } finally {
            Bloqueo.activar(ctx, true)
        }
    }
}
