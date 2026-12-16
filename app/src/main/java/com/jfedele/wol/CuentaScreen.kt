package com.jfedele.wol

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Dónde buscar la Central para entrar desde un celular nuevo: lo que escribió la persona (IP o nombre de Tailscale)
 * o, si está vacío, lo que anunció la Central en el Wi-Fi.
 */
fun direccionesParaEntrar(escrita: String, anunciada: String?): List<String> =
    escrita.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOfNotNull(anunciada) }

/**
 * Entrar desde un celular nuevo (o después de borrar la app) con usuario y contraseña. Busca la Central en el Wi-Fi;
 * desde afuera hay que escribir su dirección de Tailscale. También deja definir una contraseña nueva con un código
 * de recuperación que genera un administrador.
 */
@Composable
fun EntrarDialog(onListo: (CentralLink) -> Unit, onCancelar: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var anunciada by remember { mutableStateOf<String?>(null) }
    var puerto by remember { mutableIntStateOf(Central.DEFAULT_PORT) }
    var buscando by remember { mutableStateOf(true) }
    var direccion by remember { mutableStateOf("") }
    var usuario by remember { mutableStateOf("") }
    var contrasena by remember { mutableStateOf("") }
    var conCodigo by remember { mutableStateOf(false) }
    var codigo by remember { mutableStateOf("") }
    var repetida by remember { mutableStateOf("") }
    var enviando by remember { mutableStateOf(false) }
    var problema by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        BuscarCentral.buscar(ctx)?.let { a -> anunciada = a.tailscale; puerto = a.puerto }
        buscando = false
    }
    val hosts = direccionesParaEntrar(direccion, anunciada)

    fun entrar() {
        enviando = true; problema = null
        scope.launch {
            var u = usuario
            if (conCodigo) {
                when (val r = CuentaCasa.recuperar(hosts, puerto, codigo.trim(), contrasena)) {
                    is ResultadoCuenta.Ok -> u = r.valor
                    is ResultadoCuenta.Problema -> { problema = r.mensaje; enviando = false; return@launch }
                    ResultadoCuenta.SinRespuesta -> { problema = "La Central no responde. Revisá que Tailscale esté prendido."; enviando = false; return@launch }
                }
            }
            when (val r = CuentaCasa.entrar(hosts, puerto, u, contrasena)) {
                is ResultadoCuenta.Ok -> onListo(r.valor)
                is ResultadoCuenta.Problema -> problema = r.mensaje
                ResultadoCuenta.SinRespuesta -> problema = "La Central no responde. Revisá que Tailscale esté prendido y la dirección."
            }
            enviando = false
        }
    }

    val listo = hosts.isNotEmpty() && !enviando && if (conCodigo) {
        codigo.length >= 16 && contrasena.length >= 10 && contrasena == repetida
    } else usuario.isNotBlank() && contrasena.isNotEmpty()

    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(if (conCodigo) "Contraseña nueva" else "Entrar con tu usuario") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when {
                        buscando -> "Buscando la Central en este Wi-Fi…"
                        anunciada != null -> "Encontré la Central en este Wi-Fi."
                        else -> "No encontré la Central en este Wi-Fi: escribí su dirección de Tailscale (la tiene quien administra la casa)."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!buscando && anunciada == null) {
                    OutlinedTextField(direccion, { direccion = it.take(120) }, label = { Text("Dirección de la Central") },
                        placeholder = { Text("100.x.y.z") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                }
                if (conCodigo) {
                    OutlinedTextField(codigo, { codigo = it.take(100) }, label = { Text("Código de recuperación") }, singleLine = true,
                        supportingText = { Text("Te lo da quien administra la casa") })
                } else {
                    OutlinedTextField(usuario, { usuario = it.take(32) }, label = { Text("Usuario") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                }
                OutlinedTextField(contrasena, { contrasena = it.take(200) }, label = { Text(if (conCodigo) "Contraseña nueva" else "Contraseña") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (conCodigo) {
                    OutlinedTextField(repetida, { repetida = it.take(200) }, label = { Text("Repetila") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
                problema?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { conCodigo = !conCodigo; problema = null }) {
                    Text(if (conCodigo) "Tengo mi contraseña" else "Olvidé mi contraseña")
                }
            }
        },
        confirmButton = { TextButton(onClick = ::entrar, enabled = listo) { Text(if (enviando) "Entrando…" else "Entrar") } },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

/** Usuario y contraseña nuevos (quien viene de antes de la Central 1.7) o cambio de contraseña. */
@Composable
fun ContrasenaDialog(
    crearUsuario: Boolean,
    problema: String?,
    onGuardar: (usuario: String, actual: String, nueva: String) -> Unit,
    onCancelar: () -> Unit,
) {
    var usuario by remember { mutableStateOf("") }
    var actual by remember { mutableStateOf("") }
    var nueva by remember { mutableStateOf("") }
    var repetida by remember { mutableStateOf("") }
    val error = if (crearUsuario) CuentaCasa.problemaCredenciales(usuario, nueva, repetida)
    else when {
        actual.isEmpty() -> "Falta la contraseña actual"
        nueva.length < 10 -> "La contraseña tiene que tener al menos 10 caracteres"
        nueva != repetida -> "Las contraseñas no coinciden"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(if (crearUsuario) "Creá tu usuario" else "Cambiar contraseña") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (crearUsuario) {
                    Text("Con tu usuario y contraseña podés entrar desde otro celular sin pedir una invitación.", style = MaterialTheme.typography.bodyMedium)
                    OutlinedTextField(usuario, { usuario = it.take(32) }, label = { Text("Usuario") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
                } else {
                    OutlinedTextField(actual, { actual = it.take(200) }, label = { Text("Contraseña actual") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                }
                OutlinedTextField(nueva, { nueva = it.take(200) }, label = { Text(if (crearUsuario) "Contraseña" else "Contraseña nueva") },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    supportingText = { Text("Al menos 10 caracteres") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                OutlinedTextField(repetida, { repetida = it.take(200) }, label = { Text("Repetila") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                problema?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = { onGuardar(usuario, actual, nueva) }, enabled = error == null) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}
