package com.jfedele.wol

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/** Equipo encontrado en la red. Los campos se completan a medida que llegan respuestas. */
data class FoundDevice(
    val ip: String,
    val name: String? = null,
    val mac: String? = null,
    val openPort: Int? = null,
) {
    fun mergedWith(o: FoundDevice) =
        FoundDevice(ip, name ?: o.name, mac ?: o.mac, openPort ?: o.openPort)
}

sealed interface ScanEvent {
    data class Progress(val value: Float) : ScanEvent
    data class Found(val device: FoundDevice) : ScanEvent
}

/**
 * Descubre equipos ENCENDIDOS en la red local.
 *
 * Desde Android 10 las apps no pueden leer la tabla ARP, así que la MAC se obtiene
 * con una consulta NetBIOS "node status" (UDP 137), igual que `nbtstat -A <ip>` en Windows:
 * la PC responde su nombre y su MAC. En paralelo se prueban puertos TCP comunes para
 * detectar equipos que no hablan NetBIOS y para dejar configurado el chequeo de estado.
 */
object Discovery {

    private val PROBE_PORTS = listOf(3389, 445, 22, 5900)

    class Subnet(val self: InetAddress, val hosts: List<InetAddress>)

    fun currentSubnet(context: Context): Subnet? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return null
        val la = cm.getLinkProperties(network)?.linkAddresses
            ?.firstOrNull { it.address is Inet4Address } ?: return null
        val self = la.address
        // Limitamos a /24 (254 hosts) para que el escaneo sea rápido aunque la red sea más grande.
        val prefix = la.prefixLength.coerceIn(24, 30)
        val ip = self.address.fold(0) { acc, b -> (acc shl 8) or (b.toInt() and 0xFF) }
        val mask = -1 shl (32 - prefix)
        val net = ip and mask
        val bc = net or mask.inv()
        val hosts = ((net + 1) until bc).filter { it != ip }.map { toInet(it) }
        return Subnet(self, hosts)
    }

    private fun toInet(v: Int): InetAddress =
        InetAddress.getByAddress(ByteArray(4) { i -> (v shr (24 - i * 8)).toByte() })

    fun scan(context: Context): Flow<ScanEvent> = channelFlow {
        val subnet = currentSubnet(context)
            ?: throw IllegalStateException("Conectate a la red Wi-Fi de tu casa para buscar equipos.")

        val netbios = launch { netbiosSweep(subnet.hosts) { send(ScanEvent.Found(it)) } }

        val sem = Semaphore(48)
        val done = AtomicInteger()
        subnet.hosts.map { host ->
            launch {
                sem.withPermit {
                    firstOpenPort(host)?.let { send(ScanEvent.Found(FoundDevice(host.hostAddress!!, openPort = it))) }
                }
                send(ScanEvent.Progress(done.incrementAndGet().toFloat() / subnet.hosts.size))
            }
        }.joinAll()
        netbios.join()
    }.flowOn(Dispatchers.IO)

    private fun firstOpenPort(host: InetAddress): Int? {
        for (port in PROBE_PORTS) {
            try {
                Socket().use { it.connect(InetSocketAddress(host, port), 350) }
                return port
            } catch (_: Exception) {
            }
        }
        return null
    }

    private suspend fun netbiosSweep(hosts: List<InetAddress>, onFound: suspend (FoundDevice) -> Unit) {
        DatagramSocket().use { socket ->
            socket.soTimeout = 250
            val query = nbstatQuery(Random.nextInt(0, 0xFFFF))
            // Dos pasadas: UDP puede perder paquetes.
            repeat(2) {
                hosts.forEach { h -> runCatching { socket.send(DatagramPacket(query, query.size, h, 137)) } }
            }
            val buf = ByteArray(1024)
            val deadline = System.currentTimeMillis() + 3500
            val seen = HashSet<String>()
            while (System.currentTimeMillis() < deadline) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    socket.receive(packet)
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val ip = packet.address.hostAddress ?: continue
                if (!seen.add(ip)) continue
                val (name, mac) = parseNbstat(packet.data, packet.length) ?: continue
                onFound(FoundDevice(ip, name = name, mac = mac))
            }
        }
    }

    /** Consulta NetBIOS NBSTAT para el nombre comodín "*". */
    fun nbstatQuery(id: Int): ByteArray = ByteArrayOutputStream().apply {
        write(id shr 8); write(id)
        write(byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0, 0, 0))   // flags=0, QD=1, AN=NS=AR=0
        write(0x20); write("CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".toByteArray()); write(0)
        write(byteArrayOf(0, 0x21, 0, 1))                    // tipo NBSTAT, clase IN
    }.toByteArray()

    /** Devuelve (nombre del equipo, MAC) de una respuesta NBSTAT, o null si no es válida. */
    fun parseNbstat(data: ByteArray, len: Int): Pair<String?, String?>? {
        if (len < 12 + 2) return null
        var off = 12
        while (off < len) {                                  // nombre de la respuesta
            val l = data[off].toInt() and 0xFF
            if (l == 0) { off++; break }
            if (l and 0xC0 == 0xC0) { off += 2; break }
            off += l + 1
        }
        off += 2 + 2 + 4 + 2                                 // tipo, clase, TTL, RDLENGTH
        if (off >= len) return null
        val count = data[off].toInt() and 0xFF
        off++
        var name: String? = null
        repeat(count) {
            if (off + 18 > len) return null
            val n = String(data, off, 15, Charsets.US_ASCII).trim()
            val suffix = data[off + 15].toInt() and 0xFF
            val flags = ((data[off + 16].toInt() and 0xFF) shl 8) or (data[off + 17].toInt() and 0xFF)
            if (name == null && suffix == 0x00 && flags and 0x8000 == 0) name = n  // nombre único de estación
            off += 18
        }
        if (off + 6 > len) return name to null
        val mac = (0 until 6).joinToString(":") { "%02X".format(data[off + it]) }
        return name to mac.takeUnless { it == "00:00:00:00:00:00" }   // Samba responde con ceros
    }
}
