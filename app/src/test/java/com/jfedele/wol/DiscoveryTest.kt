package com.jfedele.wol

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class DiscoveryTest {
    private fun entry(name: String, suffix: Int, group: Boolean) =
        name.padEnd(15).toByteArray() + byteArrayOf(suffix.toByte(), if (group) 0x84.toByte() else 0x04, 0)

    private fun response(mac: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        write(byteArrayOf(0x12, 0x34, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 0))
        write(0x20); write("CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".toByteArray()); write(0)
        write(byteArrayOf(0, 0x21, 0, 1, 0, 0, 0, 0, 0, 0x41))
        write(3)
        write(entry("WORKGROUP", 0x00, group = true))
        write(entry("DESKTOP-JF01", 0x00, group = false))
        write(entry("DESKTOP-JF01", 0x20, group = false))
        write(mac)
    }.toByteArray()

    @Test fun parsesNameAndMac() {
        val r = response(byteArrayOf(0x1C, 0x69, 0x7A, 0x0B, 0x2F, 0x4D))
        assertEquals("DESKTOP-JF01" to "1C:69:7A:0B:2F:4D", Discovery.parseNbstat(r, r.size))
    }

    @Test fun sambaZeroMacIsNull() {
        val r = response(ByteArray(6))
        assertEquals("DESKTOP-JF01" to null, Discovery.parseNbstat(r, r.size))
    }

    @Test fun queryShape() {
        val q = Discovery.nbstatQuery(0xABCD)
        assertEquals(50, q.size)
        assertEquals(0x21, q[q.size - 3].toInt())
    }

    @Test fun normalizesMac() {
        assertEquals("1C:69:7A:0B:2F:4D", WakeOnLan.normalizeMac("1c-69-7a 0b2f4d"))
    }
}
