package com.jfedele.wol

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

object WakeOnLan {

    private val MAC_REGEX = Regex("^([0-9A-Fa-f]{2}[:-]?){5}[0-9A-Fa-f]{2}$")

    fun isValidMac(mac: String) = MAC_REGEX.matches(mac.trim())

    /** "aabb-cc ddeeff" -> "AA:BB:CC:DD:EE:FF" */
    fun normalizeMac(mac: String): String =
        mac.filter { it.isLetterOrDigit() }.uppercase().chunked(2).joinToString(":")

    fun parseMac(mac: String): ByteArray {
        val hex = mac.trim().replace(":", "").replace("-", "")
        require(hex.length == 12) { "MAC inválida" }
        return ByteArray(6) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    /** Magic packet: 6 bytes 0xFF + la MAC repetida 16 veces (102 bytes). */
    fun buildMagicPacket(mac: ByteArray): ByteArray {
        val packet = ByteArray(6 + 16 * 6) { 0xFF.toByte() }
        for (i in 0 until 16) System.arraycopy(mac, 0, packet, 6 + i * 6, 6)
        return packet
    }

    /**
     * Calcula la dirección de broadcast de la red actual (ej. 192.168.1.255).
     * Muchos teléfonos descartan paquetes a 255.255.255.255, así que esto es más confiable.
     */
    fun currentBroadcast(context: Context): InetAddress? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = homeNetwork(cm) ?: return null
        val lp = cm.getLinkProperties(network) ?: return null
        val la = lp.linkAddresses.firstOrNull { it.address is Inet4Address } ?: return null
        val ip = la.address.address
        val prefix = la.prefixLength
        val ipInt = ip.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
        val mask = if (prefix == 0) 0 else -1 shl (32 - prefix)
        val bc = ipInt or mask.inv()
        return InetAddress.getByAddress(ByteArray(4) { i -> (bc shr (24 - i * 8)).toByte() })
    }

    /**
     * El Wi-Fi (o Ethernet) de verdad. Con una VPN como Tailscale activa, la red activa es el túnel: el broadcast
     * calculado sobre su dirección no llega a ninguna PC.
     */
    @Suppress("DEPRECATION")
    private fun homeNetwork(cm: ConnectivityManager): Network? = cm.allNetworks.firstOrNull { n ->
        val c = cm.getNetworkCapabilities(n) ?: return@firstOrNull false
        !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
            (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    }

    /** Envía el magic packet varias veces (UDP no garantiza entrega). Devuelve la dirección usada. */
    suspend fun wake(context: Context, pc: Pc): String = withContext(Dispatchers.IO) {
        val packet = buildMagicPacket(parseMac(pc.mac))
        val targets = mutableListOf<InetAddress>()
        if (pc.host.isNotBlank()) {
            targets += InetAddress.getByName(pc.host.trim())
        } else {
            currentBroadcast(context)?.let { targets += it }
            targets += InetAddress.getByName("255.255.255.255")
        }
        DatagramSocket().use { socket ->
            // El broadcast sale por el Wi-Fi aunque haya una VPN; a un destino remoto se va por la ruta normal.
            if (pc.host.isBlank()) context.getSystemService(ConnectivityManager::class.java)
                ?.let { homeNetwork(it) }?.let { runCatching { it.bindSocket(socket) } }
            socket.broadcast = true
            repeat(3) {
                targets.forEach { addr ->
                    socket.send(DatagramPacket(packet, packet.size, addr, pc.port))
                }
                delay(100)
            }
        }
        targets.first().hostAddress ?: pc.host
    }

    /** true si la PC responde en el puerto TCP de verificación. */
    suspend fun isOnline(pc: Pc, timeoutMs: Int = 1500): Boolean = withContext(Dispatchers.IO) {
        if (pc.checkHost.isBlank()) return@withContext false
        try {
            Socket().use { it.connect(InetSocketAddress(pc.checkHost.trim(), pc.checkPort), timeoutMs) }
            true
        } catch (e: Exception) {
            false
        }
    }
}
