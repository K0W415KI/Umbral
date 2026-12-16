package com.jfedele.wol

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Cómo se guardan las claves de la Central: cifradas, la completa detrás de la huella y la de avisos siempre a mano. */
@RunWith(AndroidJUnit4::class)
class ClaveProtegidaTest {
    /** Cofre de mentira: «cifra» al revés; la llave protegida sólo descifra con [identificado]. */
    private class CofreFalso : Cofre {
        var identificado = false
        var perdida = false
        var roto = false
        var sinProtegida = false
        override fun cifrar(texto: String, protegida: Boolean): String {
            if (roto || (protegida && sinProtegida)) throw IllegalStateException("sin Keystore")
            return (if (protegida) Cofre.PROTEGIDA else Cofre.SIMPLE) + texto.reversed()
        }
        override fun descifrar(cifrado: String): String {
            if (Cofre.esProtegida(cifrado)) {
                if (perdida) throw LlavePerdida()
                if (!identificado) throw NecesitaIdentificarse()
            }
            return cifrado.drop(3).reversed()
        }
    }

    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val cofre = CofreFalso()
    private var proteger = true
    private val repo = PcRepository(ctx, cofre) { proteger }
    private val link = CentralLink("SM-A055M", listOf("100.64.0.10", "192.168.0.10"), 47812, "clave-completa-123", 47813, "clave-de-avisos-456")

    private fun guardado() = JSONObject(ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).getString("central", null)!!)

    @Before fun limpiar() {
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear().commit()
        repo.olvidarDeMemoria()
    }

    @Test fun lasClavesNuncaQuedanEnClaro() {
        repo.saveCentral(link)
        val o = guardado()
        assertFalse(o.has("key"))
        assertFalse(o.has("claveAvisos"))
        assertTrue(o.getString("claveCifrada").startsWith(Cofre.PROTEGIDA))
        assertTrue(o.getString("claveAvisosCifrada").startsWith(Cofre.SIMPLE))   // la de avisos, sin huella
        assertFalse(o.toString().contains("clave-completa-123"))
    }

    @Test fun sinHuellaSoloHayClaveDeAvisos() {
        repo.saveCentral(link)
        repo.olvidarDeMemoria()                                                     // la app se cerró
        assertTrue(repo.claveBloqueada())
        val bloqueado = repo.loadCentral()!!
        assertEquals(PcRepository.SIN_CLAVE, bloqueado.key)
        assertEquals("clave-de-avisos-456", bloqueado.claveAvisos)                  // los avisos siguen andando
        assertEquals("SM-A055M", bloqueado.name)

        // Sin identificarse, desbloquear falla y la clave sigue sin verse.
        assertThrows(NecesitaIdentificarse::class.java) { repo.desbloquear() }
        cofre.identificado = true
        repo.desbloquear()
        cofre.identificado = false                                                  // pasaron los 30 segundos
        assertFalse(repo.claveBloqueada())
        assertEquals("clave-completa-123", repo.loadCentral()!!.key)                // queda en memoria
    }

    @Test fun guardarUnVinculoBloqueadoConservaLaClave() {
        repo.saveCentral(link)
        repo.olvidarDeMemoria()
        repo.saveCentral(repo.loadCentral()!!.copy(hosts = listOf("192.168.0.10", "100.64.0.10")))
        cofre.identificado = true
        repo.desbloquear()
        assertEquals("clave-completa-123", repo.loadCentral()!!.key)
        assertEquals("192.168.0.10", repo.loadCentral()!!.hosts.first())
    }

    @Test fun conLaHuellaApagadaVaConLaLlaveSimple() {
        proteger = false
        repo.saveCentral(link)
        assertTrue(guardado().getString("claveCifrada").startsWith(Cofre.SIMPLE))
        repo.olvidarDeMemoria()
        assertFalse(repo.claveBloqueada())
        assertEquals("clave-completa-123", repo.loadCentral()!!.key)

        // Prenderla vuelve a guardar la clave con la llave protegida.
        proteger = true
        repo.reproteger()
        assertTrue(guardado().getString("claveCifrada").startsWith(Cofre.PROTEGIDA))
        assertEquals("clave-completa-123", repo.loadCentral()!!.key)                // sigue en memoria
    }

    @Test fun unVinculoDeAntesSeCifraAlVolverAGuardarlo() {
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().putString("central", link.toJson().toString()).commit()
        assertFalse(repo.claveBloqueada())
        assertEquals("clave-completa-123", repo.loadCentral()!!.key)                // se lee como antes
        repo.reproteger()
        assertFalse(guardado().has("key"))
        assertTrue(guardado().getString("claveCifrada").startsWith(Cofre.PROTEGIDA))
    }

    @Test fun siSePerdioLaLlaveHayQueVolverAEntrar() {
        repo.saveCentral(link)
        repo.olvidarDeMemoria()
        cofre.perdida = true
        assertThrows(LlavePerdida::class.java) { repo.desbloquear() }
        repo.saveCentral(null)
        assertNull(repo.loadCentral())
        assertFalse(repo.claveBloqueada())
    }

    @Test fun siNoSePuedeCrearLaLlaveProtegidaVaConLaSimple() {
        cofre.sinProtegida = true
        repo.saveCentral(link)
        assertTrue(guardado().getString("claveCifrada").startsWith(Cofre.SIMPLE))
    }

    @Test fun siElCofreNoAndaSeGuardaComoAntes() {
        cofre.roto = true
        repo.saveCentral(link)
        assertEquals("clave-completa-123", guardado().getString("key"))
        assertEquals("clave-completa-123", repo.loadCentral()!!.key)
    }
}
