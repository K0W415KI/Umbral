package com.jfedele.wol

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Bloqueo con huella (o rostro, o el PIN del celular) al abrir Umbral y al volver después de [MINUTOS] en segundo
 * plano. La huella nunca sale del celular: Android sólo dice si la persona se identificó. Cada persona lo puede apagar
 * en Casa; las acciones de administración la piden siempre (ver [LocalPedirHuella]).
 */
object Bloqueo {
    private const val PREFS = "bloqueo"
    const val MINUTOS = 5

    fun activo(ctx: Context): Boolean = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("activo", true)
    fun activar(ctx: Context, si: Boolean) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("activo", si).apply()

    /**
     * Con qué se puede identificar según la versión de Android. Con Android 11 o posterior, biometría fuerte o el PIN
     * del celular; antes, «biometría fuerte o PIN» no está soportado (Android 9 y 10), así que se acepta la débil con
     * el PIN como respaldo.
     */
    fun autenticadores(sdk: Int = Build.VERSION.SDK_INT): Int =
        if (sdk >= Build.VERSION_CODES.R) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    /**
     * Si el celular tiene con qué identificarse (huella, rostro o bloqueo de pantalla). Exige el bloqueo de pantalla:
     * sin él no hay llave protegida que valga, aunque Android todavía tenga una huella registrada (pasa si el PIN se
     * saca sin pasar por Configuración).
     */
    fun disponible(ctx: Context): Boolean =
        dispositivoSeguro(ctx) && BiometricManager.from(ctx).canAuthenticate(autenticadores()) == BiometricManager.BIOMETRIC_SUCCESS

    /** Si el celular tiene bloqueo de pantalla (PIN, patrón o contraseña). Sin él no hay llave protegida que valga. */
    fun dispositivoSeguro(ctx: Context): Boolean =
        ctx.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure ?: false

    /** Si al volver a la app hay que pedir la huella: estuvo en segundo plano [MINUTOS] o más. */
    fun vencido(enSegundoPlanoDesde: Long, ahora: Long): Boolean =
        enSegundoPlanoDesde > 0 && ahora - enSegundoPlanoDesde >= MINUTOS * 60_000L

    /**
     * Pantalla del sistema para confirmar con el PIN, patrón o contraseña del celular, que sí libera la llave protegida
     * del cofre. Null si el celular no tiene bloqueo de pantalla.
     */
    @Suppress("DEPRECATION")
    fun intentoPin(ctx: Context, titulo: String): android.content.Intent? =
        ctx.getSystemService(android.app.KeyguardManager::class.java)
            ?.createConfirmDeviceCredentialIntent(titulo, "Confirmá con el PIN, patrón o contraseña del celular")

    /** Pide la huella. [onOk] si se identificó; [onNo] si canceló o falló (con el motivo de Android). */
    fun pedir(activity: FragmentActivity, titulo: String, subtitulo: String?, onOk: () -> Unit, onNo: (String) -> Unit = {}) {
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = onNo(errString.toString())
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(titulo)
            .apply { subtitulo?.let { setSubtitle(it) } }
            .setAllowedAuthenticators(autenticadores())
            .build()
        prompt.authenticate(info)
    }
}

/**
 * Pide la huella antes de una acción delicada (invitar, cambiar permisos, sacar a alguien, códigos de recuperación,
 * cambiar la contraseña) y la hace si se identificó. Sin huella disponible, la hace directamente. En las pruebas y
 * capturas no pide nada.
 */
val LocalPedirHuella = staticCompositionLocalOf<(String, () -> Unit) -> Unit> { { _, accion -> accion() } }

/** Pantalla de bloqueo: no muestra nada de la casa hasta que la persona se identifica. */
@Composable
fun PantallaBloqueo(casa: String?, mensaje: String?, onDesbloquear: () -> Unit, onVolverAEntrar: (() -> Unit)? = null) {
    LaunchedEffect(Unit) { if (onVolverAEntrar == null) onDesbloquear() }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.Fingerprint, contentDescription = null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text("Umbral está bloqueado", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
            casa?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            mensaje?.let {
                Spacer(Modifier.height(16.dp))
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(32.dp))
            if (onVolverAEntrar != null) {
                Button(onClick = onVolverAEntrar, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Entrar con mi usuario") }
            } else {
                Button(onClick = onDesbloquear, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Usar huella") }
            }
        }
    }
}
