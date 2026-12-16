package com.jfedele.wol

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/** Hace falta que la persona se identifique (huella o PIN) para usar la llave: pasaron más de [CofreAndroid.VALIDEZ] s. */
class NecesitaIdentificarse : Exception("hace falta identificarse")

/** La llave ya no existe (se sacó el bloqueo de pantalla o se borraron los datos): hay que volver a entrar con la contraseña. */
class LlavePerdida : Exception("la llave del Keystore ya no sirve")

/**
 * Dónde se cifran las claves de la Central en el celular. Un texto cifrado lleva un prefijo que dice con qué llave:
 * `p1:` la protegida (pide huella o PIN), `s1:` la simple (sólo del celular, sin pedir nada).
 */
interface Cofre {
    /** Cifra [texto]; con [protegida], con la llave que pide huella o PIN para descifrar (cifrar no la pide). */
    fun cifrar(texto: String, protegida: Boolean): String

    /** @throws NecesitaIdentificarse si es de la llave protegida y no hubo huella o PIN hace poco. @throws LlavePerdida */
    fun descifrar(cifrado: String): String

    /**
     * Si la llave con la que se cifró [cifrado] sigue existiendo, sin pedir identificarse. False sólo cuando se sabe
     * que se perdió (se sacó el bloqueo de pantalla, o el texto vino de un respaldo de otro celular): ahí hay que volver
     * a entrar con usuario y contraseña. Si no se puede saber, true.
     */
    fun llaveExiste(cifrado: String): Boolean = true

    /** Borra la llave protegida que ya no sirve, para que la próxima vez se cree una nueva. */
    fun olvidarLlaveProtegida() {}

    companion object {
        fun esProtegida(cifrado: String) = cifrado.startsWith(PROTEGIDA)
        const val PROTEGIDA = "p1:"
        const val SIMPLE = "s1:"
    }
}

/**
 * El cofre del Android Keystore. Las llaves nunca salen del hardware del celular.
 *  - **Simple** (`umbral.simple`): AES-GCM sin requisitos. Para la clave de avisos, que usa el trabajo en segundo plano.
 *  - **Protegida** (`umbral.protegida`): RSA-OAEP cuya parte privada sólo se usa durante [VALIDEZ] segundos después de
 *    identificarse con biometría fuerte o el PIN del celular. Cifrar usa la parte pública, que no pide nada: así la app
 *    puede guardar el vínculo cuando quiera, y sólo para leer la clave completa hace falta la huella.
 *    Por tener una validez de tiempo, Android no la invalida al sumar una huella; sí si se saca el bloqueo de pantalla.
 */
object CofreAndroid : Cofre {
    const val VALIDEZ = 30
    private const val SIMPLE = "umbral.simple"
    private const val PROTEGIDA = "umbral.protegida"
    private const val RSA = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"
    private val OAEP = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

    private val ks: KeyStore get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val b64e = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    override fun cifrar(texto: String, protegida: Boolean): String =
        if (protegida) Cofre.PROTEGIDA + b64e.encodeToString(cifrarRsa(texto.toByteArray()))
        else Cofre.SIMPLE + b64e.encodeToString(cifrarAes(texto.toByteArray()))

    override fun descifrar(cifrado: String): String = when {
        cifrado.startsWith(Cofre.PROTEGIDA) -> String(descifrarRsa(b64d.decode(cifrado.removePrefix(Cofre.PROTEGIDA))))
        cifrado.startsWith(Cofre.SIMPLE) -> String(descifrarAes(b64d.decode(cifrado.removePrefix(Cofre.SIMPLE))))
        else -> throw IllegalArgumentException("formato desconocido")
    }

    override fun llaveExiste(cifrado: String): Boolean {
        val alias = when {
            cifrado.startsWith(Cofre.PROTEGIDA) -> PROTEGIDA
            cifrado.startsWith(Cofre.SIMPLE) -> SIMPLE
            else -> return true
        }
        // getKey no usa la llave: no pide identificarse. Si el Keystore no anda, no se puede saber.
        val ks = runCatching { ks }.getOrNull() ?: return true
        return runCatching { ks.getKey(alias, null) != null }.getOrDefault(true)
    }

    override fun olvidarLlaveProtegida() {
        runCatching { ks.deleteEntry(PROTEGIDA) }
    }

    // ---- simple: AES-GCM

    private fun llaveAes(): SecretKey {
        (ks.getKey(SIMPLE, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(SIMPLE, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return g.generateKey()
    }

    private fun cifrarAes(datos: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llaveAes()) }
        return c.iv + c.doFinal(datos)
    }

    private fun descifrarAes(datos: ByteArray): ByteArray {
        val llave = ks.getKey(SIMPLE, null) as? SecretKey ?: throw LlavePerdida()
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, llave, GCMParameterSpec(128, datos.copyOfRange(0, 12)))
        }
        return c.doFinal(datos, 12, datos.size - 12)
    }

    // ---- protegida: RSA-OAEP con autenticación por tiempo

    private fun crearRsa() {
        val g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
        val b = KeyGenParameterSpec.Builder(PROTEGIDA, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(2048)
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setUserAuthenticationRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            b.setUserAuthenticationParameters(VALIDEZ, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
        } else {
            @Suppress("DEPRECATION") b.setUserAuthenticationValidityDurationSeconds(VALIDEZ)
        }
        g.initialize(b.build())
        g.generateKeyPair()
    }

    private fun cifrarRsa(datos: ByteArray): ByteArray {
        if (!ks.containsAlias(PROTEGIDA)) crearRsa()
        // La parte pública se usa fuera del Keystore: así cifrar no pide identificarse.
        val pub = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(ks.getCertificate(PROTEGIDA).publicKey.encoded))
        return Cipher.getInstance(RSA).apply { init(Cipher.ENCRYPT_MODE, pub, OAEP) }.doFinal(datos)
    }

    private fun descifrarRsa(datos: ByteArray): ByteArray {
        val privada = ks.getKey(PROTEGIDA, null) as? PrivateKey ?: throw LlavePerdida()
        // Según el celular, la falta de identificación aparece al iniciar el cifrador o al descifrar.
        try {
            return Cipher.getInstance(RSA).apply { init(Cipher.DECRYPT_MODE, privada, OAEP) }.doFinal(datos)
        } catch (e: UserNotAuthenticatedException) {
            throw NecesitaIdentificarse()
        } catch (e: KeyPermanentlyInvalidatedException) {
            runCatching { ks.deleteEntry(PROTEGIDA) }
            throw LlavePerdida()
        } catch (e: java.security.GeneralSecurityException) {
            if (e.cause is UserNotAuthenticatedException) throw NecesitaIdentificarse()
            throw e
        }
    }
}
