package com.jfedele.wol

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject

/** Una novedad de la Central (ver `GET /api/v1/novedades`). */
data class NovedadCentral(
    val id: Long,
    val ts: Long,
    val tipo: String,
    val titulo: String,
    val texto: String,
    val nivel: String,
    val miembro: String?,
)

/** Lo que devuelve `GET /api/v1/novedades`: el último número, quién soy en la casa (Central 1.7+) y las nuevas. */
data class LoteNovedades(val ultimo: Long, val yo: String?, val novedades: List<NovedadCentral>)

/** Canal de Android de cada tipo de aviso: cada uno se puede silenciar aparte desde los ajustes del celular. */
enum class CanalAviso(val id: String, val nombre: String, val descripcion: String, val importancia: Int) {
    EQUIPOS("equipos", "Equipos", "Una PC se encendió o el Monitor marcó un problema grave", NotificationManager.IMPORTANCE_DEFAULT),
    CENTRAL("central", "Central", "La Central se desenchufó, se quedó sin batería o está caliente", NotificationManager.IMPORTANCE_HIGH),
    CASA("casa", "Casa", "Alguien llegó, salió o se sumó al grupo", NotificationManager.IMPORTANCE_DEFAULT),
    CAMARAS("camaras", "Cámaras", "Apareció una cámara nueva en la red para agregar", NotificationManager.IMPORTANCE_DEFAULT),
    ;

    companion object {
        fun de(tipo: String): CanalAviso = when {
            tipo.startsWith("central_") -> CENTRAL
            tipo == "llego" || tipo == "salio" || tipo == "miembro_nuevo" || tipo == "invitacion_usada" || tipo == "dispositivo_nuevo" ||
                tipo == "intentos_fallidos" || tipo == "contrasena_cambiada" || tipo == "rol_cambiado" ||
                tipo == "persona_sacada" || tipo == "dispositivo_revocado" -> CASA
            tipo.startsWith("camara") -> CAMARAS
            else -> EQUIPOS
        }
    }
}

/**
 * Avisos sin nube: el celular le pregunta a la Central qué pasó desde la última vez (cada 15 minutos con
 * [Presencia], y al abrir la app) y lo muestra como notificación. Por eso un aviso puede demorar hasta 15 minutos.
 */
object Avisos {
    private const val PREFS = "avisos"
    private const val ULTIMA = "ultimaNovedad"

    fun parse(json: String): LoteNovedades {
        val o = JSONObject(json)
        val a = o.optJSONArray("novedades")
        val lista = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }.map {
            NovedadCentral(
                it.getLong("id"), it.optLong("ts"), it.optString("tipo"), it.optString("titulo"), it.optString("texto"),
                it.optString("nivel", "info"), if (it.isNull("miembro")) null else it.optString("miembro"),
            )
        }
        return LoteNovedades(o.optLong("ultimo"), if (o.isNull("yo")) null else o.optString("yo").ifBlank { null }, lista)
    }

    /**
     * Qué mostrar: las novedades nuevas menos las que hablan de este mismo celular (no te avisa que llegaste vos).
     * Un cambio de rol sí se muestra aunque sea el propio: lo hizo otro (el panel, la pantalla de la Central u otro
     * administrador), y la persona tiene que enterarse de que ahora administra la casa (Central 1.7.2, issue #10).
     */
    fun aMostrar(novedades: List<NovedadCentral>, yo: String?): List<NovedadCentral> =
        novedades.filter { yo == null || it.miembro != yo || it.tipo == "rol_cambiado" }

    /**
     * Pide las novedades nuevas y las notifica. La primera vez sólo aprende hasta dónde llegó (no muestra el historial).
     * Si la Central se reinició y numera desde menos, vuelve a empezar desde su último número. Quién es este celular
     * en la casa lo dice la respuesta (Central 1.7+); si no, [yo].
     */
    suspend fun revisar(context: Context, link: CentralLink, yo: String? = null) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ultima = prefs.getLong(ULTIMA, -1L)
        val r = Central.novedades(link, ultima.coerceAtLeast(0)) as? CentralResult.Ok ?: return
        val (ultimo, quien, nuevas) = r.value
        if (ultima < 0 || ultimo < ultima) {
            prefs.edit().putLong(ULTIMA, ultimo).apply()
            return
        }
        aMostrar(nuevas, quien ?: yo).takeLast(MAX_POR_VEZ).forEach { notificar(context, it) }
        prefs.edit().putLong(ULTIMA, maxOf(ultimo, nuevas.maxOfOrNull { it.id } ?: ultima)).apply()
    }

    fun crearCanales(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        CanalAviso.entries.forEach {
            nm.createNotificationChannel(NotificationChannel(it.id, it.nombre, it.importancia).apply { description = it.descripcion })
        }
    }

    fun puedeNotificar(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @android.annotation.SuppressLint("MissingPermission") // se revisa con puedeNotificar
    private fun notificar(context: Context, n: NovedadCentral) {
        if (!puedeNotificar(context)) return
        crearCanales(context)
        val abrir = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val aviso = NotificationCompat.Builder(context, CanalAviso.de(n.tipo).id)
            .setSmallIcon(R.drawable.ic_aviso)
            .setContentTitle(n.titulo)
            .setContentText(n.texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.texto))
            .setWhen(n.ts)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(abrir)
            .setPriority(if (n.nivel == "grave") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify((n.id % Int.MAX_VALUE).toInt(), aviso) }
    }

    /** Si llegaron muchas juntas (el celular estuvo apagado), sólo las últimas. */
    private const val MAX_POR_VEZ = 5
}
