package com.jfedele.wol

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * B3 del informe de QA: desde la Central 1.7 la clave fija del QR de celulares no sirve para entrar (la Central la
 * rechaza). Umbral no la guarda como vínculo: si la guardara, el celular quedaría con una clave que da 401.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class QrDeLaCentralTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @After fun limpiar() { ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun elQrDeLaCentralNoQuedaComoVinculo() {
        runCatching { androidx.work.WorkManager.initialize(ctx, androidx.work.Configuration.Builder().build()) }
        ctx.getSharedPreferences("wol", Context.MODE_PRIVATE).edit().clear().commit()
        val qr = "wolcentral://vincular?v=1&n=Casa&h=127.0.0.1&p=1&k=clave-fija-del-qr-0123456789"
        assertNotNull("el QR es válido: lo que cambia es que no se acepta", Central.parseLink(qr))
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(qr)).setClass(ctx, MainActivity::class.java)
        Robolectric.buildActivity(MainActivity::class.java, i).create().start().resume().visible()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        assertNull(PcRepository(ctx).loadCentral())
    }
}
