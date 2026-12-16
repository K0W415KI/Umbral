package com.jfedele.wol

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/** En qué paso está quien abrió una invitación. */
enum class PasoUnirse { TAILSCALE, BUSCANDO, SIN_RESPUESTA, DATOS, ENVIANDO }

/**
 * Pantalla de una invitación: «Te invitaron a una casa». Guía los pasos (Tailscale instalado, la Central
 * responde) y pide usuario y contraseña para unirse. Revisa de nuevo cada vez que se vuelve a la app (por ejemplo,
 * después de aceptar la invitación en Tailscale).
 */
@Composable
fun UnirsePantalla(
    inv: Invitacion,
    actual: CentralLink?,
    onListo: (CentralLink) -> Unit,
    onCancelar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var paso by remember { mutableStateOf(PasoUnirse.BUSCANDO) }
    var problema by remember { mutableStateOf<String?>(null) }

    suspend fun revisar() {
        if (paso == PasoUnirse.DATOS || paso == PasoUnirse.ENVIANDO) return
        if (!CuentaCasa.tailscaleInstalado(ctx)) { paso = PasoUnirse.TAILSCALE; return }
        paso = PasoUnirse.BUSCANDO
        paso = if (CuentaCasa.responde(inv.hosts, inv.puerto) != null) PasoUnirse.DATOS else PasoUnirse.SIN_RESPUESTA
    }

    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(inv, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { revisar() } }

    UnirseContent(
        inv = inv,
        reemplaza = actual?.takeIf { a -> a.hosts.none { it in inv.hosts } }?.name,
        paso = paso,
        problema = problema,
        onTailscale = { CuentaCasa.abrirTailscale(ctx) },
        onReintentar = { scope.launch { revisar() } },
        onUnirse = { usuario, contrasena ->
            problema = null
            paso = PasoUnirse.ENVIANDO
            scope.launch {
                when (val r = CuentaCasa.unirse(inv, usuario, contrasena)) {
                    is ResultadoCuenta.Ok -> onListo(r.valor)
                    is ResultadoCuenta.Problema -> { problema = r.mensaje; paso = PasoUnirse.DATOS }
                    ResultadoCuenta.SinRespuesta -> { problema = "La Central dejó de responder. Probá de nuevo."; paso = PasoUnirse.SIN_RESPUESTA }
                }
            }
        },
        onCancelar = onCancelar,
        modifier = modifier,
    )
}

/** La pantalla de la invitación sin estado. */
@Composable
fun UnirseContent(
    inv: Invitacion,
    reemplaza: String?,
    paso: PasoUnirse,
    problema: String?,
    onTailscale: () -> Unit = {},
    onReintentar: () -> Unit = {},
    onUnirse: (String, String) -> Unit = { _, _ -> },
    onCancelar: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var usuario by remember { mutableStateOf("") }
    var contrasena by remember { mutableStateOf("") }
    var repetida by remember { mutableStateOf("") }
    val error = CuentaCasa.problemaCredenciales(usuario, contrasena, repetida)

    Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Outlined.Home, contentDescription = null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                "Te invitaron a una casa",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                "Su Central es «${inv.casa}». Vas a poder usar Umbral con lo que te habilitaron: encender equipos, ver cámaras y quién está en casa.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            reemplaza?.let {
                Aviso("Este celular ya está vinculado con «$it». Si te unís a esta casa, la reemplaza.")
            }

            PasoItem("Instalá Tailscale", hecho = paso != PasoUnirse.TAILSCALE)
            PasoItem("Aceptá la invitación de Tailscale y prendelo", hecho = paso == PasoUnirse.DATOS || paso == PasoUnirse.ENVIANDO)
            PasoItem("Elegí tu usuario y contraseña", hecho = false)

            when (paso) {
                PasoUnirse.TAILSCALE -> {
                    Text(
                        "Tailscale conecta este celular con la Central de la casa desde cualquier lado. Instalalo y entrá con tu cuenta.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onTailscale, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Instalar Tailscale") }
                    OutlinedButton(onClick = onReintentar, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Ya lo instalé") }
                }
                PasoUnirse.BUSCANDO -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Buscando la Central…")
                }
                PasoUnirse.SIN_RESPUESTA -> {
                    Text(
                        "La Central no responde. Aceptá la invitación de Tailscale que te mandaron (el primer link del mensaje) y fijate que Tailscale esté prendido.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onTailscale, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Abrir Tailscale") }
                    OutlinedButton(onClick = onReintentar, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Probar de nuevo") }
                }
                PasoUnirse.DATOS, PasoUnirse.ENVIANDO -> {
                    val enviando = paso == PasoUnirse.ENVIANDO
                    OutlinedTextField(
                        usuario, { usuario = it.take(32) }, label = { Text("Usuario") }, singleLine = true, enabled = !enviando,
                        supportingText = { Text("Con el que vas a entrar si cambiás de celular") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        contrasena, { contrasena = it.take(200) }, label = { Text("Contraseña") }, singleLine = true, enabled = !enviando,
                        visualTransformation = PasswordVisualTransformation(), supportingText = { Text("Al menos 10 caracteres") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        repetida, { repetida = it.take(200) }, label = { Text("Repetí la contraseña") }, singleLine = true, enabled = !enviando,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
                    )
                    if (usuario.isNotEmpty() && contrasena.isNotEmpty() && repetida.isNotEmpty() && error != null) {
                        Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = { onUnirse(usuario, contrasena) }, enabled = error == null && !enviando,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    ) { Text(if (enviando) "Uniéndote…" else "Unirme a la casa") }
                }
            }
            problema?.let { Aviso(it) }
            TextButton(onClick = onCancelar, Modifier.align(Alignment.CenterHorizontally)) { Text("Ahora no") }
        }
    }
}

@Composable
private fun PasoItem(texto: String, hecho: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (hecho) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = if (hecho) "Hecho" else "Pendiente",
            tint = if (hecho) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Text(texto, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun Aviso(texto: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp)) {
        Text(texto, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}
