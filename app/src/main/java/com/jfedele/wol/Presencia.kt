package com.jfedele.wol

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Presencia y avisos: cada 15 minutos (lo mínimo que deja Android) el celular le avisa a la Central si está en casa
 * o afuera, para que los demás miembros lo vean aunque nadie abra la app, y trae las novedades para notificarlas. Sólo un pedido chico; si no hay red, Android
 * lo posterga solo.
 */
class Presencia(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val link = PcRepository(applicationContext).loadCentral() ?: return Result.success()
        // Sin clave de avisos y con la completa bloqueada por la huella no hay con qué preguntar: se espera a que se
        // abra la app (que pide la clave de avisos). Mandar otra cosa contaría como intento fallido en la Central.
        if (link.claveAvisos == null && link.key == PcRepository.SIN_CLAVE) return Result.success()
        Central.enWifi = WakeOnLan.currentBroadcast(applicationContext) != null
        // Con la clave de avisos (Central 1.7+) alcanza con un pedido: la respuesta dice quién es y la Central anota
        // dónde está. Con un vínculo anterior, hace falta preguntar el grupo para saber quién es.
        val yo = if (link.claveAvisos != null) null else (Central.grupo(link) as? CentralResult.Ok)?.value?.yo
        Avisos.revisar(applicationContext, link, yo)
        return Result.success()
    }

    companion object {
        private const val NOMBRE = "presencia"

        fun programar(context: Context) {
            val pedido = PeriodicWorkRequestBuilder<Presencia>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NOMBRE, ExistingPeriodicWorkPolicy.KEEP, pedido)
        }

        fun cancelar(context: Context) = WorkManager.getInstance(context).cancelUniqueWork(NOMBRE)
    }
}