package com.jfedele.wol

import android.content.Context
import android.os.Bundle
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * El código cliente real de Umbral contra la Central viva del arnés (`ArnesVivoTest` en el repo de la Central, que
 * escribe `arnes.json` en `ARNES_DIR`). Sin la Central levantada, se saltea: no corre en la suite de siempre.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class E2EContraCentralTest {
    private val dir = File(System.getenv("ARNES_DIR") ?: "build/arnes")
    init { org.junit.Assume.assumeTrue("sin la Central viva del arnés", File(dir, "arnes.json").exists()) }
    private val s = JSONObject(File(dir, "arnes.json").readText())
    private val ts = s.getInt("tailscale")
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private fun link(clave: String, avisos: String? = null) = CentralLink("Casa", listOf("127.0.0.1"), ts, clave, s.getInt("pasarela"), avisos)
    private fun log(m: String) = File(dir, "e2e-app.log").appendText(m + "\n")
    private fun esperar() = Thread.sleep(1100)   // el arnés deja 10 intentos por minuto por IP: ir despacio en las altas
    private fun authLog() = File(dir, "arnes-auth.log").readLines()

    private fun invitar(admin: CentralLink, nombre: String, permisos: PermisosCasa = PermisosCasa(monitor = false), esAdmin: Boolean = false) = runBlocking {
        val r = Central.invitar(admin, nombre, esAdmin, permisos, 48)
        assertTrue("$r", r is CentralResult.Ok)
        (r as CentralResult.Ok).value
    }

    @Test fun a_migradoCreaUsuarioYPideClaveDeAvisos() = runBlocking {
        val juan = link(s.getString("claveJuan"))
        val g = Central.grupo(juan)
        assertTrue("$g", g is CentralResult.Ok)
        g as CentralResult.Ok
        assertTrue(g.value.administro); assertFalse(g.value.tieneUsuario)
        assertEquals(2, g.value.miembros.size)
        val avisos = Central.pedirClaveAvisos(juan)
        assertTrue("$avisos", avisos is CentralResult.Ok)
        val conAvisos = juan.copy(claveAvisos = (avisos as CentralResult.Ok).value)
        val lote = Central.novedades(conAvisos, 0)
        assertTrue("$lote", lote is CentralResult.Ok)
        assertEquals("a1", (lote as CentralResult.Ok).value.yo)
        // crear usuario
        assertTrue(Central.crearUsuario(juan, "Juan", "una-clave-larga-1") is CentralResult.Ok)
        val g2 = Central.grupo(juan) as CentralResult.Ok
        assertTrue(g2.value.tieneUsuario); assertEquals("juan", g2.value.usuario)
        val otra = Central.crearUsuario(juan, "juan2", "una-clave-larga-1")
        log("crearUsuario dos veces: $otra")
        assertTrue(otra is CentralResult.Rejected)
        // Mamá (miembro migrado) también
        assertTrue(Central.crearUsuario(link(s.getString("claveMama")), "mama", "clave-de-mama-1") is CentralResult.Ok)
    }

    @Test fun b_invitarYUnirseConElEnlace() = runBlocking {
        val juan = link(s.getString("claveJuan"))
        val creada = invitar(juan, "Tía Ñoña & Co. 😀", PermisosCasa(equipos = setOf("nb"), monitor = false, camaras = setOf("frente"), presencia = false))
        log("enlace: ${creada.enlace}")
        val inv = CuentaCasa.parseInvitacion(creada.enlace)
        assertNotNull(creada.enlace, inv)
        inv!!
        // El arnés anuncia también 10.0.2.2, la PC vista desde el emulador.
        assertTrue("${inv.hosts}", "127.0.0.1" in inv.hosts); assertEquals(ts, inv.puerto)
        assertEquals("Casa de Mamá & Papá", inv.casa)
        val pend = Central.invitaciones(juan) as CentralResult.Ok
        assertTrue(pend.value.any { it.nombre == "Tía Ñoña & Co. 😀" })
        assertEquals(setOf("nb"), pend.value.first { it.nombre.startsWith("Tía") }.permisos.equipos)
        // usuario ocupado y después bien
        val ocupado = CuentaCasa.unirse(inv, "juan", "otra-clave-larga-2")
        log("unirse con usuario ocupado: $ocupado")
        assertTrue(ocupado is ResultadoCuenta.Problema && ocupado.mensaje.contains("ya existe"))
        esperar()
        val ok = CuentaCasa.unirse(inv, "Tia.Nona", "otra-clave-larga-2")
        assertTrue("$ok", ok is ResultadoCuenta.Ok)
        val tia = (ok as ResultadoCuenta.Ok).valor
        log("link de la tía: hosts=${tia.hosts} port=${tia.port} pasarela=${tia.pasarela} avisos=${tia.claveAvisos != null} name=${tia.name}")
        assertNotNull(tia.claveAvisos)
        File(dir, "tia.json").writeText(tia.toJson().toString())
        val g = Central.grupo(tia) as CentralResult.Ok
        assertFalse(g.value.administro)
        assertEquals(setOf("nb"), g.value.permisos.equipos)
        assertEquals(listOf(Pestana.EQUIPOS, Pestana.CAMARAS, Pestana.CASA), pestanasVisibles(g.value.permisos))
        assertTrue(g.value.miembros.filter { it.id != g.value.yo }.all { it.lugar == null })
        val pcs = Central.pcs(tia) as CentralResult.Ok
        assertEquals(listOf("nb"), pcs.value.map { it.id })
        val det = Central.detail(tia, "pc")
        log("detalle de una PC sin permiso: $det")
        assertTrue(det is CentralResult.Rejected && det.code == 403)
        val cams = Central.camaras(tia) as CentralResult.Ok
        assertEquals(listOf("frente"), Invitar.parseCamaras(cams.value).map { it.id })
        // reuso del código
        esperar()
        val reuso = CuentaCasa.unirse(inv, "otro", "otra-clave-larga-3")
        log("reuso: $reuso")
        assertTrue(reuso is ResultadoCuenta.Problema && reuso.error == "codigo_usado")
        // código inventado: el mensaje tiene que ser el de invitación inválida
        esperar()
        val falso = CuentaCasa.unirse(inv.copy(codigo = "codigo-inventado-0123456789"), "otro", "otra-clave-larga-3")
        log("código inventado: $falso")
        assertTrue("$falso", falso is ResultadoCuenta.Problema)
    }

    @Test fun c_entrarDesdeOtroCelularYSusDispositivos() = runBlocking {
        esperar()
        val mal = CuentaCasa.entrar(listOf("127.0.0.1"), ts, "tia.nona", "equivocada-123")
        log("entrar con contraseña mala: $mal")
        assertTrue("$mal", mal is ResultadoCuenta.Problema)
        esperar()
        val r = CuentaCasa.entrar(listOf("127.0.0.1"), ts, " TIA.NONA ", "otra-clave-larga-2")
        assertTrue("$r", r is ResultadoCuenta.Ok)
        val tablet = (r as ResultadoCuenta.Ok).valor
        val mis = Central.misDispositivos(tablet) as CentralResult.Ok
        assertEquals(2, mis.value.size)
        assertEquals(1, mis.value.count { it.este })
        val otro = mis.value.first { !it.este }
        assertTrue(Central.sacarMiDispositivo(tablet, otro.id) is CentralResult.Ok)
        val tia = CentralLink.fromJson(JSONObject(File(dir, "tia.json").readText()))!!
        val g = Central.grupo(tia)
        log("celular sacado pide grupo: $g")
        assertEquals(CentralResult.Unauthorized, g)
        File(dir, "tia.json").writeText(tablet.toJson().toString())
    }

    @Test fun d_permisosDesdeElAdminYSalirDeLaCasa() = runBlocking {
        val juan = link(s.getString("claveJuan"))
        val tia = CentralLink.fromJson(JSONObject(File(dir, "tia.json").readText()))!!
        val idTia = (Central.grupo(tia) as CentralResult.Ok).value.yo!!
        val r = Central.permisos(juan, idTia, PermisosCasa(equipos = emptySet(), monitor = false, camaras = emptySet(), presencia = true))
        assertTrue("$r", r is CentralResult.Ok)
        val g = Central.grupo(tia) as CentralResult.Ok
        assertEquals(listOf(Pestana.CASA), pestanasVisibles(g.value.permisos))
        assertEquals(0, (Central.pcs(tia) as CentralResult.Ok).value.size)
        val wake = Central.wake(tia, "nb")
        assertTrue("$wake", wake is CentralResult.Rejected && wake.code == 403)
        // Recuperación
        val cod = Central.codigoRecuperacion(juan, idTia)
        assertTrue("$cod", cod is CentralResult.Ok)
        esperar()
        val rec = CuentaCasa.recuperar(listOf("127.0.0.1"), ts, (cod as CentralResult.Ok).value, "recuperada-larga-1")
        assertEquals(ResultadoCuenta.Ok("tia.nona"), rec)
        // Salir de la casa
        assertTrue(Central.salirDeLaCasa(tia) is CentralResult.Ok)
        assertEquals(CentralResult.Unauthorized, Central.grupo(tia))
        assertEquals(CentralResult.Unauthorized, Central.novedades(tia, 0))
    }

    @Test fun e_presenciaConClaveBloqueadaNoMandaNada() {
        // PcRepository con un cofre falso: la completa protegida, la app cerrada.
        val cofre = object : Cofre {
            var identificado = false
            override fun cifrar(texto: String, protegida: Boolean) = (if (protegida) Cofre.PROTEGIDA else Cofre.SIMPLE) + texto.reversed()
            override fun descifrar(cifrado: String): String {
                if (Cofre.esProtegida(cifrado) && !identificado) throw NecesitaIdentificarse()
                return cifrado.drop(3).reversed()
            }
        }
        val repo = PcRepository(ctx, cofre) { true }
        val juan = link(s.getString("claveJuan"))
        val avisos = runBlocking { (Central.pedirClaveAvisos(juan) as CentralResult.Ok).value }
        repo.saveCentral(juan.copy(claveAvisos = avisos))
        repo.olvidarDeMemoria()
        val cargado = repo.loadCentral()!!
        assertEquals(PcRepository.SIN_CLAVE, cargado.key)
        val antes = authLog().size
        runBlocking { Avisos.revisar(ctx, cargado, null) }
        val nuevos = authLog().drop(antes)
        log("presencia con avisos: $nuevos")
        assertTrue(nuevos.isNotEmpty() && nuevos.all { it.startsWith(avisos) && it.endsWith("DISPOSITIVO") })
        // Sin clave de avisos y bloqueada: Presencia no pregunta nada.
        repo.saveCentral(null)
        repo.saveCentral(juan)
        repo.olvidarDeMemoria()
        val sinAvisos = repo.loadCentral()!!
        assertNull(sinAvisos.claveAvisos)
        assertEquals(PcRepository.SIN_CLAVE, sinAvisos.key)
        repo.saveCentral(null)
    }

    /**
     * La app murió en segundo plano estando desbloqueada y Android la recrea con su estado guardado: ¿vuelve a pedir la
     * huella? ¿le manda «(bloqueada)» a la Central?
     */
    @Test fun f_recreadaDespuesDeMorirElProceso() {
        CelularDePrueba.matarProceso()
        val prefs = ctx.getSharedPreferences("wol", Context.MODE_PRIVATE)
        // Vínculo guardado por la 2.3 con la completa protegida (p1:) y la de avisos simple; sin Keystore en Robolectric
        // ninguna se puede descifrar: es lo mismo que una clave protegida sin desbloquear.
        prefs.edit().putString("central", JSONObject().put("name", "Casa").put("hosts", org.json.JSONArray(listOf("127.0.0.1")))
            .put("port", ts).put("pasarela", s.getInt("pasarela")).put("claveCifrada", "p1:AAAA").toString()).commit()
        runCatching { androidx.work.WorkManager.initialize(ctx, androidx.work.Configuration.Builder().build()) }
        val estado = Bundle().apply { putBoolean("bloqueada", false) }
        val antes = authLog().size
        val c = Robolectric.buildActivity(MainActivity::class.java).create(estado).start().resume().visible()
        val a = c.get()
        repeat(60) { shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200)); Thread.sleep(100) }
        val f = MainActivity::class.java.getDeclaredField("bloqueada\$delegate").apply { isAccessible = true }
        val bloqueada = (f.get(a) as androidx.compose.runtime.MutableState<*>).value
        val nuevos = authLog().drop(antes)
        log("recreada tras morir el proceso: bloqueada=$bloqueada ; pedidos a la Central = $nuevos")
        val fresca = Robolectric.buildActivity(MainActivity::class.java).create().get()
        log("abierta de cero: bloqueada=${(f.get(fresca) as androidx.compose.runtime.MutableState<*>).value}")
        // Lo mismo que hace UmbralApp al abrir (LaunchedEffect de Umbral.kt): pedir el grupo con el vínculo cargado.
        val cargado = PcRepository(ctx).loadCentral()!!
        val antes2 = authLog().size
        runBlocking { log("Central.grupo con el vínculo cargado: ${Central.grupo(cargado)} key=${cargado.key}") }
        log("pedidos: ${authLog().drop(antes2)}")
        c.pause().stop().destroy()
        prefs.edit().clear().commit()
        assertEquals("recreada sin huella", true, bloqueada)
        assertTrue("con la clave sin desbloquear no debería pedir nada: $nuevos", nuevos.none { it.startsWith("(bloqueada)") })
    }
}
