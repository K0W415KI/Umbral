package com.jfedele.wol

import org.json.JSONArray
import org.json.JSONObject

/**
 * Qué puede ver y usar una persona de la casa (Central 1.7+). [equipos] y [camaras] en null quieren decir «todos»,
 * incluidos los que se agreguen después; un conjunto vacío, «ninguno».
 */
data class PermisosCasa(
    val equipos: Set<String>? = null,
    val monitor: Boolean = true,
    val camaras: Set<String>? = null,
    val presencia: Boolean = true,
) {
    val veEquipos: Boolean get() = equipos == null || equipos.isNotEmpty()
    val veCamaras: Boolean get() = camaras == null || camaras.isNotEmpty()

    fun json(): JSONObject = JSONObject()
        .put("equipos", equipos?.let { JSONArray(it.sorted()) } ?: "todos")
        .put("monitor", monitor)
        .put("camaras", camaras?.let { JSONArray(it.sorted()) } ?: "todas")
        .put("presencia", presencia)

    /** Resumen para mostrar debajo del nombre: «Todo», «2 equipos · sin cámaras»… */
    fun resumen(): String {
        if (this == TODOS) return "Ve todo"
        val partes = mutableListOf<String>()
        partes += when {
            equipos == null -> "todos los equipos"
            equipos.isEmpty() -> "sin equipos"
            equipos.size == 1 -> "1 equipo"
            else -> "${equipos.size} equipos"
        }
        partes += when {
            camaras == null -> "todas las cámaras"
            camaras.isEmpty() -> "sin cámaras"
            camaras.size == 1 -> "1 cámara"
            else -> "${camaras.size} cámaras"
        }
        if (!monitor) partes += "sin Monitor"
        if (!presencia) partes += "no ve quién está"
        return partes.joinToString(" · ").replaceFirstChar { it.uppercase() }
    }

    companion object {
        val TODOS = PermisosCasa()

        /** Lo que falta (Centrales anteriores a la 1.7), como en [TODOS]. */
        fun desde(o: JSONObject?): PermisosCasa {
            if (o == null) return TODOS
            fun ids(campo: String): Set<String>? = (o.opt(campo) as? JSONArray)?.let { a ->
                (0 until a.length()).map { a.optString(it) }.filter { it.isNotBlank() }.toSet()
            }
            return PermisosCasa(ids("equipos"), o.optBoolean("monitor", true), ids("camaras"), o.optBoolean("presencia", true))
        }
    }
}

/** Algo que se puede elegir en los permisos: un equipo o una cámara de la Central. */
data class Elegible(val id: String, val nombre: String)

/** Una invitación sin usar (`GET /api/v1/grupo/invitaciones`). */
data class InvitacionPendiente(val id: String, val nombre: String, val admin: Boolean, val vence: Long, val permisos: PermisosCasa)

/** Una invitación recién creada: el código y el enlace se ven sólo esta vez. */
data class InvitacionCreada(val id: String, val nombre: String, val enlace: String, val vence: Long)

object Invitar {
    /** Vigencias que se ofrecen, en horas. */
    val VIGENCIAS = listOf(24, 48, 7 * 24)

    fun textoVigencia(horas: Int): String = if (horas % 24 == 0 && horas >= 48) "${horas / 24} días" else "$horas horas"

    /**
     * El mensaje para mandar por WhatsApp (u otra app): los dos links en orden, con lo que hay que hacer en cada uno.
     * Sin el link de Tailscale (el administrador todavía no lo cargó), sólo el de Umbral con el aviso de pedirlo.
     */
    fun mensaje(nombre: String, tailscale: String?, enlace: String, venceHoras: Int): String = buildString {
        append("¡Hola ${nombre.trim()}! Te invito a la casa en Umbral.\n\n")
        if (!tailscale.isNullOrBlank()) {
            append("1. Instalá Tailscale, entrá con tu cuenta y aceptá este link:\n${tailscale.trim()}\n\n")
        } else {
            append("1. Instalá Tailscale y entrá con tu cuenta (te paso aparte el link para conectarte a la casa).\n\n")
        }
        append("2. Instalá Umbral: https://github.com/K0W415KI/Umbral/releases\n\n")
        append("3. Tocá este enlace desde el celular para unirte:\n$enlace\n\n")
        append("La invitación es para una sola persona y vence en ${textoVigencia(venceHoras)}.")
    }

    fun parsePendientes(json: String): List<InvitacionPendiente> {
        val a = JSONObject(json).optJSONArray("invitaciones") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            InvitacionPendiente(it.getString("id"), it.optString("nombre"), it.optBoolean("admin"), it.optLong("vence"),
                PermisosCasa.desde(it.optJSONObject("permisos")))
        }
    }

    fun parseCreada(json: String): InvitacionCreada {
        val o = JSONObject(json)
        return InvitacionCreada(o.getString("id"), o.optString("nombre"), o.getString("enlace"), o.optLong("vence"))
    }

    /** Las cámaras de `GET /api/v1/camaras` (sólo id y nombre, para elegir permisos). */
    fun parseCamaras(json: String): List<Elegible> {
        val a = JSONObject(json).optJSONArray("camaras") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }
            .map { Elegible(it.getString("id"), it.optString("nombre", "Cámara")) }
    }
}
