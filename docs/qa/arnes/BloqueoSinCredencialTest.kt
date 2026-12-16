package com.jfedele.wol

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** Material de QA (no se compila: está en docs/). NO se commitea en src (falla por un bug): clave protegida y el celular ya sin bloqueo de pantalla. */
@RunWith(AndroidJUnit4::class)
@org.robolectric.annotation.Config(sdk = [34])
class BloqueoSinCredencialTest {
    @Test fun sinBloqueoDePantallaOfreceEntrarConElUsuario() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        runCatching { androidx.work.WorkManager.initialize(ctx, androidx.work.Configuration.Builder().build()) }
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().putString("central", JSONObject().put("name", "Casa")
            .put("hosts", org.json.JSONArray(listOf("127.0.0.1"))).put("port", 1).put("claveCifrada", "p1:AAAA").toString()).commit()
        org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowBiometricManager>(ctx.getSystemService(android.hardware.biometrics.BiometricManager::class.java)).setCanAuthenticate(false)
        runCatching { shadowOf(ctx.getSystemService(android.app.KeyguardManager::class.java)).setIsDeviceSecure(false) }
        assertFalse("en Robolectric no hay biometría ni PIN", Bloqueo.disponible(ctx))
        val c = Robolectric.buildActivity(MainActivity::class.java).create().start().resume().visible()
        repeat(30) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }
        val a = c.get()
        fun estado(n: String) = (MainActivity::class.java.getDeclaredField("$n\$delegate").apply { isAccessible = true }.get(a) as androidx.compose.runtime.MutableState<*>).value
        val msg = "bloqueada=${estado("bloqueada")} llavePerdida=${estado("llavePerdida")} motivo=${estado("motivo")}"
        java.io.File("/tmp/claude-0/s/972389991759/scratchpad/e2e-app.log").appendText("sin credencial: $msg\n")
        assertEquals(msg, true, estado("bloqueada"))
        assertEquals("debería ofrecer «Entrar con mi usuario»: $msg", true, estado("llavePerdida"))
    }
}
