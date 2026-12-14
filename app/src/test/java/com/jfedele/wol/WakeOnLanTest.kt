package com.jfedele.wol

import org.junit.Assert.*
import org.junit.Test

class WakeOnLanTest {
    @Test fun magicPacketFormat() {
        val mac = WakeOnLan.parseMac("AA:bb-CC:dd:EE:ff")
        val p = WakeOnLan.buildMagicPacket(mac)
        assertEquals(102, p.size)
        for (i in 0 until 6) assertEquals(0xFF.toByte(), p[i])
        for (rep in 0 until 16) assertArrayEquals(mac, p.copyOfRange(6 + rep * 6, 12 + rep * 6))
    }

    @Test fun macValidation() {
        assertTrue(WakeOnLan.isValidMac("00:11:22:33:44:55"))
        assertTrue(WakeOnLan.isValidMac("001122334455"))
        assertFalse(WakeOnLan.isValidMac("00:11:22:33:44"))
        assertFalse(WakeOnLan.isValidMac("GG:11:22:33:44:55"))
    }
}
