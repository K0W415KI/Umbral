package com.jfedele.wol

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CentralTest {
    @Test fun parsesPairingLink() {
        // Mismo formato que arma Vinculo.enlace() en la app Central.
        val l = Central.parseLink("wolcentral://vincular?v=1&n=moto+g7&h=100.90.1.2%2C192.168.0.30&p=47812&k=a_b-cdefghijklmnopqrstuvwxyz0123")!!
        assertEquals("moto g7", l.name)
        assertEquals(listOf("100.90.1.2", "192.168.0.30"), l.hosts)
        assertEquals(47812, l.port)
        assertEquals("a_b-cdefghijklmnopqrstuvwxyz0123", l.key)
        assertEquals(l, CentralLink.fromJson(l.toJson()))
    }

    @Test fun rejectsOtherCodes() {
        listOf(
            "wolmon://vincular?v=1&h=10.0.0.5&k=abcdefghijklmnopqrstuvwxyz",   // es del Monitor
            "wolcentral://vincular?v=2&h=10.0.0.5&k=abcdefghijklmnopqrstuvwxyz",
            "wolcentral://vincular?v=1&h=&k=abcdefghijklmnopqrstuvwxyz",
            "wolcentral://vincular?v=1&h=10.0.0.5&k=corta",
        ).forEach { assertNull(it, Central.parseLink(it)) }
    }

    @Test fun parsesPcList() {
        val l = Central.parsePcs(
            """{"equipos":[
                {"id":"a","nombre":"PC","mac":"02:1A:2B:3C:4D:5E","monitor":true,"encendida":true},
                {"id":"b","nombre":"TV","mac":"00:11:22:33:44:55","monitor":false,"encendida":null}]}"""
        )
        assertEquals(2, l.size)
        assertEquals(CentralPc("a", "PC", "02:1A:2B:3C:4D:5E", true, true), l[0])
        assertNull(l[1].on)
    }

    @Test fun parsesDetailWithMonitorState() {
        val estado = JSONObject(MonitorFixtures.json)
        val d = Central.parseDetail(JSONObject().put("id", "a").put("encendida", true).put("estado", estado).toString())
        assertEquals(true, d.on)
        assertNotNull(d.estado)
        assertEquals(estado.getString("equipo"), d.estado!!.equipo)
        assertFalse(d.keyIssue)

        val k = Central.parseDetail("""{"id":"a","encendida":true,"problema":"clave_monitor"}""")
        assertTrue(k.keyIssue)
        assertNull(k.estado)
    }
}
