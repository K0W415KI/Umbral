package com.jfedele.wol

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class MonitorTest {
    @Test fun parsesPairingLink() {
        val v = Monitor.parseVinculo(
            "wolmon://vincular?v=1&n=DESKTOP-JF01&h=192.168.1.50%2C100.101.7.3&p=47811&k=Qk1tY3J0eV9jbGF2ZV9kZV9wcnVlYmFfMTIz&m=1c-69-7a-0b-2f-4d"
        )!!
        assertEquals("DESKTOP-JF01", v.name)
        assertEquals("1C:69:7A:0B:2F:4D", v.mac)
        assertEquals(listOf("192.168.1.50", "100.101.7.3"), v.link.hosts)
        assertEquals(47811, v.link.port)
        assertEquals("Qk1tY3J0eV9jbGF2ZV9kZV9wcnVlYmFfMTIz", v.link.key)
    }

    @Test fun pairingLinkWithoutMacOrPort() {
        val v = Monitor.parseVinculo("wolmon://vincular?v=1&n=PC&h=10.0.0.5&k=abcdefghijklmnopqrstuvwxyz012345")!!
        assertNull(v.mac)
        assertEquals(Monitor.DEFAULT_PORT, v.link.port)
    }

    @Test fun rejectsOtherCodes() {
        listOf(
            "https://example.com",
            "wolmon://otra?v=1&h=10.0.0.5&k=abcdefghijklmnopqrstuvwxyz",
            "wolmon://vincular?v=2&h=10.0.0.5&k=abcdefghijklmnopqrstuvwxyz",   // versión que no conocemos
            "wolmon://vincular?v=1&h=&k=abcdefghijklmnopqrstuvwxyz",            // sin direcciones
            "wolmon://vincular?v=1&h=10.0.0.5&k=corta",                         // clave inválida
            "no es un enlace",
        ).forEach { assertNull(it, Monitor.parseVinculo(it)) }
    }

    @Test fun parsesEstado() {
        val e = MonitorFixtures.estado
        assertEquals("DESKTOP-JF01", e.equipo)
        assertTrue(e.hasReading)
        assertEquals(64.2, e.cpu!!, 0.01)
        assertEquals(38.75, e.ramPercent!!, 0.1)
        assertEquals("RTX 4070", e.mainGpu!!.name)
        assertNull(e.battery)
        assertEquals(listOf("C"), e.disks[0].drives)
        assertEquals(0.936f, e.disks[0].usedFraction, 0.01f)
        assertEquals(Level.CRITICAL, e.worstLevel)
        assertEquals("Chrome", e.incidents[0].cause)
        assertNull(e.incidents[1].cause)
        assertEquals(120, e.series.cpu.size)
        assertNull(e.series.cpu[41])
        assertTrue(e.series.temp.isEmpty())
    }

    @Test fun parsesEstadoBeforeFirstReading() {
        val e = Monitor.parseEstado(
            """{"api":1,"version":"2.3.0","equipo":"PC","hora":"2026-12-14T17:00:00Z","lectura":null,
               "aprendiendo":{"dia":1,"de":3},"incidentes":[],"serie":{"pasoSeg":30,"cpu":[],"ram":[],"temp":[],"gpu":[]}}"""
        )
        assertFalse(e.hasReading)
        assertNull(e.cpu)
        assertEquals(1 to 3, e.learning)
        assertTrue(e.gpus.isEmpty())
    }

    @Test fun linkSurvivesRepository() {
        val repo = PcRepository(ApplicationProvider.getApplicationContext())
        val pc = Pc(name = "PC", mac = "1C:69:7A:0B:2F:4D", monitor = MonitorFixtures.link)
        repo.save(listOf(pc, Pc(name = "Otra", mac = "00:11:22:33:44:55")))
        val back = repo.load()
        assertEquals(pc, back[0])
        assertNull(back[1].monitor)
    }

    @Test fun fetchSendsKeyAndFallsBackToNextHost() = runBlocking {
        val key = "abcdefghijklmnopqrstuvwxyz012345"
        var auth: String? = null
        val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                sock.use {
                    val reader = it.getInputStream().bufferedReader()
                    val headers = generateSequence { reader.readLine() }.takeWhile { l -> l.isNotEmpty() }.toList()
                    auth = headers.firstOrNull { h -> h.startsWith("Authorization:", true) }?.substringAfter(':')?.trim()
                    val ok = auth == "Bearer $key"
                    val body = (if (ok) MonitorFixtures.json else """{"error":"clave"}""").toByteArray()
                    val head = "HTTP/1.1 ${if (ok) "200 OK" else "401 Unauthorized"}\r\nContent-Type: application/json\r\n" +
                        "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    it.getOutputStream().apply { write(head.toByteArray()); write(body); flush() }
                }
            }
        }
        try {
            val port = server.localPort
            // La primera dirección no existe (TEST-NET), responde la segunda.
            val r = Monitor.fetch(MonitorLink(listOf("192.0.2.1", "127.0.0.1"), port, key))
            assertTrue(r is MonitorResult.Ok)
            assertEquals("127.0.0.1", (r as MonitorResult.Ok).host)
            assertEquals("Bearer $key", auth)
            assertEquals("DESKTOP-JF01", r.estado.equipo)

            assertEquals(MonitorResult.Unauthorized, Monitor.fetch(MonitorLink(listOf("127.0.0.1"), port, "otra-clave-xxxxxxxxxxxx")))
        } finally {
            server.close()
        }
        assertEquals(MonitorResult.Unreachable, Monitor.fetch(MonitorLink(listOf("127.0.0.1"), 1, key)))
    }

    @Test fun formats() {
        assertEquals("60,0 GB", formatBytes(64424509440))
        assertEquals("932 GB", formatBytes(1000204886016))
        assertEquals("512 MB", formatBytes(536870912))
        assertEquals("64 %", formatPct(64.2))
        assertEquals("—", formatTemp(null))
    }
}
