package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.json.JSONArray
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** El cliente de administración contra una Central falsa que responde como la de verdad. */
@RunWith(AndroidJUnit4::class)
class CentralAdminTest {
    private lateinit var srv: ServerSocket
    private val pedidos = mutableListOf<String>()
    private val equipos = mutableListOf(
        JSONObject("""{"id":"pc","nombre":"DESKTOP","mac":"02:1A:2B:3C:4D:5E","ip":"192.168.0.50","puerto":3389,"monitor":{"direcciones":["192.168.0.50"],"puerto":47811}}"""),
    )

    /** Central falsa: un HTTP mínimo con ServerSocket (el HttpServer de Java no está en las pruebas de Android). */
    private fun atender(metodo: String, ruta: String, auth: String?, cuerpo: String): Pair<Int, JSONObject> {
        pedidos += "$metodo $ruta ${auth ?: "-"}"
        return when {
            ruta == "/api/v1/sesion" && metodo == "GET" -> 200 to JSONObject().put("hayUsuario", true)
            ruta == "/api/v1/sesion" -> {
                val o = JSONObject(cuerpo)
                if (o.getString("usuario") == "ana" && o.getString("contrasena") == "una-clave-larga")
                    200 to JSONObject().put("token", "tok-1").put("vence", 99L).put("usuario", "ana")
                else 401 to JSONObject().put("error", "credenciales")
            }
            auth != "Bearer tok-1" -> 401 to JSONObject().put("error", "clave")
            ruta == "/api/v1/admin/equipos" && metodo == "GET" -> 200 to JSONObject().put("equipos", JSONArray(equipos))
            ruta == "/api/v1/admin/equipos" && metodo == "POST" -> {
                val o = JSONObject(cuerpo)
                if (o.optString("mac") == "mala") 400 to JSONObject().put("error", "datos_invalidos").put("detalle", "la MAC no es válida")
                else { val e = o.put("id", "nuevo").put("monitor", JSONObject.NULL); equipos += e; 201 to e }
            }
            ruta.startsWith("/api/v1/admin/equipos/") && metodo == "DELETE" -> {
                equipos.removeAll { it.getString("id") == ruta.substringAfterLast('/') }; 200 to JSONObject().put("quitado", true)
            }
            ruta == "/api/v1/admin/vinculo/clave" ->
                200 to JSONObject().put("enlace", "wolcentral://vincular?v=1&n=moto&h=100.64.0.10%2C192.168.0.60&p=47812&k=clave-nueva-0123456789abcdef")
            else -> 404 to JSONObject().put("error", "no_existe")
        }
    }

    @Before fun iniciar() {
        srv = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!srv.isClosed) {
                val s = runCatching { srv.accept() }.getOrNull() ?: break
                s.use {
                    val ent = BufferedInputStream(it.getInputStream())
                    val cab = StringBuilder()
                    while (!cab.endsWith("\r\n\r\n")) { val b = ent.read(); if (b < 0) break; cab.append(b.toChar()) }
                    val lineas = cab.toString().trim().split("\r\n")
                    val (metodo, ruta) = lineas.first().split(' ').let { p -> p[0] to p[1] }
                    val h = lineas.drop(1).associate { l -> l.substringBefore(':').trim().lowercase() to l.substringAfter(':').trim() }
                    val largo = h["content-length"]?.toIntOrNull() ?: 0
                    val cuerpo = String(ByteArray(largo).also { b -> var n = 0; while (n < largo) { val r = ent.read(b, n, largo - n); if (r < 0) break; n += r } })
                    val (codigo, o) = atender(metodo, ruta, h["authorization"], cuerpo)
                    val datos = o.toString().toByteArray()
                    it.getOutputStream().apply {
                        write("HTTP/1.1 $codigo X\r\nContent-Type: application/json\r\nContent-Length: ${datos.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(datos); flush()
                    }
                }
            }
        }
    }
    @After fun detener() = srv.close()

    private var hostUsado: String? = null
    // La primera dirección no responde (como la de Tailscale sin conexión): tiene que probar la siguiente.
    private fun cliente() = CentralAdmin({ CentralLink("moto", listOf("127.0.0.2", "127.0.0.1"), srv.localPort, "clave-del-vinculo") }) { hostUsado = it }

    @Test fun sinSesionNoPideNada() = runBlocking {
        assertEquals(AdminResult.SinSesion, cliente().equipos())
        assertTrue(pedidos.isEmpty())
    }

    @Test fun entraYUsaElTokenNoLaClaveDelVinculo() = runBlocking {
        val c = cliente()
        assertTrue(c.entrar("ana", "otra", false) is AdminResult.Error)
        val r = c.entrar("ana", "una-clave-larga", true)
        assertEquals("tok-1" to 99L, (r as AdminResult.Ok).value)
        val l = (c.equipos() as AdminResult.Ok).value
        assertEquals(1, l.size)
        assertTrue(l[0].conMonitor)
        assertEquals("127.0.0.1", hostUsado)
        assertTrue(pedidos.none { it.contains("clave-del-vinculo") })
        assertTrue(pedidos.last().endsWith("Bearer tok-1"))
    }

    @Test fun altaConErrorYBaja() = runBlocking {
        val c = cliente().apply { token = "tok-1" }
        assertEquals(AdminResult.Error(400, "la MAC no es válida"), c.guardar(null, "X", "mala", "", 3389))
        val e = (c.guardar(null, "Plex", "00:11:32:AB:CD:01", "192.168.0.10", 445) as AdminResult.Ok).value
        assertEquals("Plex", e.nombre)
        assertEquals(2, equipos.size)
        assertTrue(c.quitar("nuevo") is AdminResult.Ok)
        assertEquals(1, equipos.size)
    }

    @Test fun tokenVencidoPideEntrarDeNuevo() = runBlocking {
        val c = cliente().apply { token = "vencido" }
        assertEquals(AdminResult.SinSesion, c.info())
    }

    @Test fun cambiarClaveDevuelveElEnlaceNuevo() = runBlocking {
        val c = cliente().apply { token = "tok-1" }
        val enlace = (c.cambiarClaveCelulares() as AdminResult.Ok).value
        assertEquals("clave-nueva-0123456789abcdef", Central.parseLink(enlace)!!.key)
    }

    @Test fun centralApagada() = runBlocking {
        val c = CentralAdmin({ CentralLink("moto", listOf("127.0.0.2"), 1, "k".repeat(20)) }, token = "tok-1")
        assertEquals(AdminResult.Unreachable, c.info())
    }

    @Test fun leeLaSaludYDetectaProblemas() {
        val i = CentralAdmin.parseInfo(
            """{"nombre":"SM-A055M","android":"14","version":"1.0","puerto":47812,"direcciones":["192.168.0.60"],
               "activaDesde":1,"bateria":{"nivel":80,"enchufada":false,"temperatura":41.5,"salud":"buena"},
               "accesos":[{"hora":5,"ip":"100.64.0.20","tailscale":true,"metodo":"GET","ruta":"/api/v1/equipos","panel":false}],
               "salud":{"sinRestriccionBateria":true,"tailscale":false,"wifi":true,"senalWifi":-50,"desbloqueado":true,"encendidoDesde":2}}"""
        )
        assertEquals(1, i.accesos.size)
        val p = i.problemas()
        assertTrue(p.first().first)                                 // lo grave primero: Tailscale caído
        assertTrue(p.any { it.second.contains("desenchufada") })
        assertTrue(p.any { it.second.contains("41,5") || it.second.contains("41.5") })
    }

    @Test fun leeLasCamarasEncontradas() {
        val b = CentralAdmin.parseBusqueda(
            """{"buscando":false,"ultimaBusqueda":5,"camaras":[
                {"id":"u1","host":"192.0.2.71","puertoOnvif":8080,"fabricante":"Thingino","modelo":"T31","primeraVez":1,"ultimaVez":2},
                {"id":"ip-192-0-2-9","host":"192.0.2.9","puertoOnvif":80,"fabricante":"","modelo":"","primeraVez":1,"ultimaVez":2}]}""",
        )
        assertFalse(b.buscando)
        assertEquals(5L, b.ultimaBusqueda)
        assertEquals(8080, b.camaras[0].puertoOnvif)
        assertEquals("Thingino T31", b.camaras[0].descripcion)
        assertEquals("Cámara", b.camaras[1].descripcion)              // sólo contestó el 554: no se sabe qué es
        assertNull(CentralAdmin.parseBusqueda("""{"buscando":true,"ultimaBusqueda":null}""").ultimaBusqueda)
    }

    @Test fun leeLaMarcaDeCadaCamara() {
        val c = CentralAdmin.parseCamaras(
            """{"camaras":[{"id":"a","nombre":"Frente","host":"192.0.2.70","tipo":"dahua"},{"id":"b","nombre":"Patio","host":"192.0.2.71"}]}""",
        )
        assertEquals(TipoCamara.DAHUA, c[0].tipo)
        assertEquals(TipoCamara.THINGINO, c[1].tipo)                  // sin el campo (Central anterior): Thingino
        val b = CentralAdmin.parseBusqueda("""{"buscando":false,"camaras":[{"id":"x","host":"192.0.2.62","tipo":"dahua"},{"id":"y","host":"192.0.2.63","tipo":null}]}""")
        assertEquals(TipoCamara.DAHUA, b.camaras[0].tipo)
        assertNull(b.camaras[1].tipo)
        assertEquals("admin", TipoCamara.DAHUA.usuario)
    }

    @Test fun leeElRouterYSusEquipos() {
        val r = CentralAdmin.parseRouter("""{"configurado":true,"url":"https://192.0.2.1","usuario":"admin","tieneContrasena":true}""")
        assertTrue(r.configurado && r.tieneContrasena)
        assertFalse(CentralAdmin.parseRouter("""{"configurado":false}""").configurado)
        val red = CentralAdmin.parseRed("""{"equipos":[{"mac":"AA","ip":"192.0.2.20","nombre":"notebook","activo":true,"interfaz":"WiFi"}]}""")
        assertEquals("notebook", red.single().nombre)
        assertTrue(red.single().activo)
        assertFalse(red.toString().contains("contrasena"))
    }
}