package com.jfedele.camaras

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lo que el módulo guarda por su cuenta: la calidad elegida y una copia de las últimas cámaras (con sus credenciales),
 * cifrada entera con una clave AES del Android Keystore. Con la copia, si la Central no responde, en casa se siguen
 * viendo directo.
 */
class Preferencias(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("camaras_modulo", Context.MODE_PRIVATE)

    var calidad: Calidad
        get() = runCatching { Calidad.valueOf(prefs.getString("calidad", null) ?: "") }.getOrDefault(Calidad.LIVIANA)
        set(v) = prefs.edit().putString("calidad", v.name).apply()

    fun copia(): List<Camara> {
        val cifrada = prefs.getString("copia", null) ?: return emptyList()
        val texto = runCatching { Boveda.descifrar(cifrada) }.getOrNull() ?: return emptyList()
        val a = runCatching { JSONArray(texto) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Camara(
                id = o.getString("id"), nombre = o.optString("nombre", "Cámara"), host = o.getString("host"),
                usuario = o.optString("usuario", "thingino"), contrasena = o.optString("contrasena", ""),
                puertoRtsp = o.optInt("puertoRtsp", 554), puertoOnvif = o.optInt("puertoOnvif", 80),
                tipo = if (o.optString("tipo") == Camara.DAHUA) Camara.DAHUA else Camara.THINGINO,
            )
        }
    }

    fun guardarCopia(lista: List<Camara>) {
        val a = JSONArray()
        lista.forEach { c ->
            a.put(
                JSONObject().put("id", c.id).put("nombre", c.nombre).put("host", c.host).put("usuario", c.usuario)
                    .put("contrasena", c.contrasena).put("puertoRtsp", c.puertoRtsp).put("puertoOnvif", c.puertoOnvif)
                    .put("tipo", c.tipo)
            )
        }
        prefs.edit().putString("copia", Boveda.cifrar(a.toString())).apply()
    }

    /** Para cuando la app se desvincula de la Central: no quedan credenciales guardadas. */
    fun borrarCopia() = prefs.edit().remove("copia").apply()
}

private object Boveda {
    private const val ALIAS = "camaras_modulo"
    private const val TRANSFORMACION = "AES/GCM/NoPadding"

    private fun clave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as SecretKey?)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun cifrar(texto: String): String {
        val c = Cipher.getInstance(TRANSFORMACION).apply { init(Cipher.ENCRYPT_MODE, clave()) }
        val datos = c.doFinal(texto.toByteArray(Charsets.UTF_8))
        return b64(c.iv) + ":" + b64(datos)
    }

    fun descifrar(guardado: String): String {
        val (iv, datos) = guardado.split(':', limit = 2)
        val c = Cipher.getInstance(TRANSFORMACION)
        c.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return String(c.doFinal(Base64.decode(datos, Base64.NO_WRAP)), Charsets.UTF_8)
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
}
