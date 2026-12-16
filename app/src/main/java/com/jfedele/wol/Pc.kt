package com.jfedele.wol

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Una PC configurada.
 * @param host       Dirección destino del magic packet. Vacío = broadcast de la red Wi-Fi actual.
 *                   Para encender desde afuera: tu IP pública / DDNS con port forwarding UDP.
 * @param port       Puerto UDP (9 es el estándar, a veces 7).
 * @param checkHost  IP de la PC para verificar si está prendida (opcional).
 * @param checkPort  Puerto TCP que la PC tiene abierto cuando está prendida (3389 RDP, 445 SMB, 22 SSH...).
 * @param monitor    Vínculo con «Monitor del sistema» en esa PC, para ver su estado (opcional).
 * @param centralId  Id de esta PC en la Central vinculada, para encenderla y verla desde afuera (opcional).
 */
data class Pc(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val mac: String,
    val host: String = "",
    val port: Int = 9,
    val checkHost: String = "",
    val checkPort: Int = 3389,
    val monitor: MonitorLink? = null,
    val centralId: String? = null,
)

/**
 * Lo que guarda la app en el celular. El vínculo con la Central va en las preferencias, con las claves cifradas en el
 * [Cofre]: la completa con la llave protegida (pide huella o PIN para leerla) si [proteger] dice que sí, y la de avisos
 * con la simple, para que el trabajo en segundo plano la pueda usar siempre.
 */
class PcRepository(
    private val context: Context,
    private val cofre: Cofre = cofrePorDefecto,
    /** Si la clave completa va con la llave protegida: bloqueo con huella prendido y un bloqueo de pantalla con qué identificarse. */
    private val proteger: () -> Boolean = { Bloqueo.activo(context) && Bloqueo.disponible(context) },
) {
    private val prefs = context.getSharedPreferences("wol", Context.MODE_PRIVATE)

    fun load(): List<Pc> {
        val raw = prefs.getString("pcs", null) ?: return emptyList()
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Pc(
                id = o.getString("id"),
                name = o.getString("name"),
                mac = o.getString("mac"),
                host = o.optString("host", ""),
                port = o.optInt("port", 9),
                checkHost = o.optString("checkHost", ""),
                checkPort = o.optInt("checkPort", 3389),
                monitor = MonitorLink.fromJson(o.optJSONObject("monitor")),
                centralId = o.optString("centralId", "").ifBlank { null },
            )
        }
    }

    fun save(pcs: List<Pc>) {
        val arr = JSONArray()
        pcs.forEach {
            arr.put(
                JSONObject()
                    .put("id", it.id).put("name", it.name).put("mac", it.mac)
                    .put("host", it.host).put("port", it.port)
                    .put("checkHost", it.checkHost).put("checkPort", it.checkPort)
                    .apply { it.monitor?.let { m -> put("monitor", m.toJson()) } }
                    .apply { it.centralId?.let { c -> put("centralId", c) } }
            )
        }
        prefs.edit().putString("pcs", arr.toString()).apply()
    }

    /**
     * El vínculo con la Central. Si la clave completa está protegida y todavía no se desbloqueó ([desbloquear]), viene
     * con [CentralLink.key] = [SIN_CLAVE]: alcanza para el nombre y la clave de avisos, no para pedirle cosas a la Central.
     */
    fun loadCentral(): CentralLink? {
        val o = prefs.getString("central", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        o.optString("claveCifrada").ifBlank { null }?.let { cifrada ->
            o.put("key", leerClave(cifrada) ?: SIN_CLAVE)
        }
        o.optString("claveAvisosCifrada").ifBlank { null }?.let { cifrada ->
            runCatching { cofre.descifrar(cifrada) }.getOrNull()?.let { o.put("claveAvisos", it) }
        }
        return runCatching { CentralLink.fromJson(o) }.getOrNull()
    }

    /** La clave completa: de la memoria si ya se desbloqueó, o del cofre si no pide identificarse. Null si hace falta. */
    private fun leerClave(cifrada: String): String? {
        enMemoria?.let { (c, clave) -> if (c == cifrada) return clave }
        return try {
            cofre.descifrar(cifrada)
        } catch (e: NecesitaIdentificarse) {
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Guarda el vínculo con las claves cifradas. Si el cofre no anda (no debería pasar), las guarda como antes, para no
     * dejar a la persona sin acceso. Un vínculo bloqueado ([SIN_CLAVE]) conserva la clave cifrada que había.
     */
    fun saveCentral(link: CentralLink?) {
        if (link == null) {
            enMemoria = null
            prefs.edit().remove("central").remove("sinUsuario").apply()
            return
        }
        val o = link.toJson()
        if (link.key == SIN_CLAVE) {
            val antes = prefs.getString("central", null)?.let { runCatching { JSONObject(it) }.getOrNull() }
            o.remove("key")
            antes?.optString("claveCifrada")?.ifBlank { null }?.let { o.put("claveCifrada", it) }
        } else {
            // Si la llave protegida no se puede crear, con la simple; sólo si el cofre no anda en absoluto, en claro.
            val protegida = proteger()
            (runCatching { cofre.cifrar(link.key, protegida) }.getOrNull()
                ?: if (protegida) runCatching { cofre.cifrar(link.key, false) }.getOrNull() else null)?.let { cifrada ->
                o.remove("key")
                o.put("claveCifrada", cifrada)
                if (Cofre.esProtegida(cifrada)) enMemoria = cifrada to link.key
            }
        }
        link.claveAvisos?.let { avisos ->
            runCatching { cofre.cifrar(avisos, protegida = false) }.getOrNull()?.let { o.remove("claveAvisos"); o.put("claveAvisosCifrada", it) }
        }
        prefs.edit().putString("central", o.toString()).apply()
    }

    /**
     * En qué estado está la clave completa, sin pedir identificarse. [dispositivoSeguro]: si el celular tiene bloqueo de
     * pantalla (sin él, Android ya borró la llave protegida, aunque todavía no lo haya dicho).
     */
    fun estadoClave(dispositivoSeguro: Boolean): EstadoClave {
        val o = prefs.getString("central", null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return EstadoClave.SIN_VINCULO
        val cifrada = o.optString("claveCifrada").ifBlank { null } ?: return EstadoClave.LISTA   // en claro (2.2) o sin clave
        if (Cofre.esProtegida(cifrada)) {
            if (enMemoria?.first == cifrada) return EstadoClave.LISTA
            return if (!dispositivoSeguro || !cofre.llaveExiste(cifrada)) EstadoClave.PERDIDA else EstadoClave.BLOQUEADA
        }
        // La simple no pide nada: si no se puede leer, la llave no es la de este celular (un respaldo restaurado).
        if (!cofre.llaveExiste(cifrada)) return EstadoClave.PERDIDA
        return try {
            cofre.descifrar(cifrada)
            EstadoClave.LISTA
        } catch (e: java.security.KeyStoreException) {
            EstadoClave.LISTA          // el Keystore no anda: no se puede saber (no pasa en un celular)
        } catch (e: Exception) {
            EstadoClave.PERDIDA
        }
    }

    /** Si la persona es un miembro migrado que todavía no creó su usuario (según la última respuesta del grupo). */
    fun sinUsuario(): Boolean = prefs.getBoolean("sinUsuario", false)
    fun marcarSinUsuario(si: Boolean) { if (si != sinUsuario()) prefs.edit().putBoolean("sinUsuario", si).apply() }

    /** Si la clave completa está protegida y todavía no se desbloqueó en esta apertura. */
    fun claveBloqueada(): Boolean {
        val cifrada = clavePrivada() ?: return false
        return Cofre.esProtegida(cifrada) && enMemoria?.first != cifrada
    }

    private fun clavePrivada(): String? = prefs.getString("central", null)
        ?.let { runCatching { JSONObject(it).optString("claveCifrada").ifBlank { null } }.getOrNull() }

    /**
     * Después de la huella o el PIN: lee la clave protegida y la deja en memoria mientras la app esté abierta.
     * @throws NecesitaIdentificarse si la identificación no liberó la llave (por ejemplo, un rostro «débil»).
     * @throws LlavePerdida si la llave ya no existe (se sacó el bloqueo de pantalla): hay que volver a entrar.
     */
    fun desbloquear() {
        val cifrada = clavePrivada() ?: return
        if (!Cofre.esProtegida(cifrada)) return
        enMemoria = cifrada to cofre.descifrar(cifrada)
    }

    /**
     * La llave protegida se perdió (se sacó el bloqueo de pantalla): se olvida el vínculo y también la llave, así la
     * próxima clave no se cifra con una llave que ya no se puede usar.
     */
    fun olvidarClavePerdida() {
        saveCentral(null)
        cofre.olvidarLlaveProtegida()
    }

    /** Al bloquear la app: la clave completa sale de la memoria hasta la próxima huella. */
    fun olvidarDeMemoria() { enMemoria = null }

    /**
     * Vuelve a guardar la clave con la llave que corresponde ahora (al prender o apagar la huella, o para cifrar un
     * vínculo guardado en claro por una versión anterior). Necesita la clave en claro: desbloqueada o sin proteger.
     */
    fun reproteger() {
        val link = loadCentral() ?: return
        if (link.key == SIN_CLAVE) return
        saveCentral(link)
    }

    /** Sesión de administración de la Central guardada con «Recordar en este celular» (null si venció o no hay). */
    fun loadCentralSession(): String? {
        val vence = prefs.getLong("centralSesionVence", 0L)
        if (vence <= System.currentTimeMillis()) return null
        return prefs.getString("centralSesion", null)
    }

    companion object {
        /**
         * La clave completa todavía no se desbloqueó con la huella (o ya no se puede leer). Es sólo una marca dentro de
         * la app: [Central] nunca la manda.
         */
        const val SIN_CLAVE = "(bloqueada)"

        /** El cofre que usa la app (en las pruebas, uno de mentira: Robolectric no tiene Android Keystore). */
        @androidx.annotation.VisibleForTesting
        internal var cofrePorDefecto: Cofre = CofreAndroid

        /** La clave completa ya desbloqueada (y con qué texto cifrado se corresponde), mientras la app esté abierta. */
        @Volatile private var enMemoria: Pair<String, String>? = null
    }

    fun saveCentralSession(token: String?, vence: Long = 0L) {
        prefs.edit().apply {
            if (token == null) { remove("centralSesion"); remove("centralSesionVence") }
            else { putString("centralSesion", token); putLong("centralSesionVence", vence) }
        }.apply()
    }
}

/** La clave completa guardada, vista sin pedir identificarse (ver [PcRepository.estadoClave]). */
enum class EstadoClave {
    /** Este celular no está en ninguna casa. */
    SIN_VINCULO,
    /** Se puede usar: desbloqueada en esta apertura, sin proteger, o en claro (versión anterior). */
    LISTA,
    /** Protegida por la huella y sin desbloquear: hay que identificarse. */
    BLOQUEADA,
    /** La llave ya no existe (se sacó el bloqueo de pantalla o se restauró un respaldo): hay que volver a entrar. */
    PERDIDA,
}
