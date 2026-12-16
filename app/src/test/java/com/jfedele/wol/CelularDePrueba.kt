package com.jfedele.wol

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.os.Bundle
import android.os.Looper
import androidx.compose.runtime.MutableState
import org.json.JSONArray
import org.json.JSONObject
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowBiometricManager

/** Arma un celular de prueba y abre [MainActivity] como lo hace Android. */
object CelularDePrueba {
    fun guardarVinculo(ctx: Context, claveCifrada: String, puerto: Int = 1, sinUsuario: Boolean = false) {
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear()
            .putString("central", JSONObject().put("name", "Casa").put("hosts", JSONArray(listOf("127.0.0.1"))).put("port", puerto)
                .put("pasarela", puerto).put("claveCifrada", claveCifrada).toString())
            .putBoolean("sinUsuario", sinUsuario)
            .commit()
    }

    /** Con o sin bloqueo de pantalla (y, si lo tiene, con huella). */
    fun bloqueoDePantalla(ctx: Context, si: Boolean) {
        Shadow.extract<ShadowBiometricManager>(ctx.getSystemService(BiometricManager::class.java)).setCanAuthenticate(si)
        shadowOf(ctx.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(si)
    }

    /** Lo que pasa cuando Android mató el proceso: se pierde todo lo que estaba en memoria. */
    fun matarProceso() {
        MainActivity::class.java.getDeclaredField("desbloqueadaEnEsteProceso").apply { isAccessible = true }.setBoolean(null, false)
        PcRepository(org.robolectric.RuntimeEnvironment.getApplication()).olvidarDeMemoria()
    }

    fun abrir(guardado: Bundle? = null): ActivityController<MainActivity> {
        val c = Robolectric.buildActivity(MainActivity::class.java).create(guardado).start().resume().visible()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        return c
    }

    fun estado(a: MainActivity, campo: String): Any? =
        (MainActivity::class.java.getDeclaredField("$campo\$delegate").apply { isAccessible = true }.get(a) as MutableState<*>).value
}
