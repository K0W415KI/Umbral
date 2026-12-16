package com.jfedele.wol

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.launch

/** El link para compartir la Central en Tailscale: lo pega el administrador una vez y se recuerda. */
object LinkTailscale {
    private const val PREFS = "casa"
    private const val CLAVE = "tailscaleCompartir"
    fun leer(ctx: Context): String? = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CLAVE, null)
    fun guardar(ctx: Context, link: String) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CLAVE, link.trim().ifBlank { null }).apply()
}

/** QR de [texto] en blanco y negro. */
fun qr(texto: String, lado: Int = 600): ImageBitmap {
    val m = QRCodeWriter().encode(texto, BarcodeFormat.QR_CODE, lado, lado, mapOf(EncodeHintType.MARGIN to 1))
    val pixeles = IntArray(lado * lado) { i -> if (m[i % lado, i / lado]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(pixeles, lado, lado, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/**
 * Invitar a alguien (administradores): nombre, rol, permisos y vigencia. Al crearla muestra el QR del enlace y el
 * mensaje para compartir con los dos links (el de Tailscale y el de Umbral).
 */
@Composable
fun InvitarDialog(link: CentralLink, onCerrar: (creada: Boolean) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var elegibles by remember { mutableStateOf<Pair<List<Elegible>, List<Elegible>>?>(null) }
    var creada by remember { mutableStateOf<Pair<InvitacionCreada, Int>?>(null) }
    var enviando by remember { mutableStateOf(false) }
    var problema by remember { mutableStateOf<String?>(null) }
    var tailscale by remember { mutableStateOf(LinkTailscale.leer(ctx).orEmpty()) }
    LaunchedEffect(link) { elegibles = Central.elegibles(link) }

    Dialog(onDismissRequest = { onCerrar(creada != null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val c = creada
            if (c == null) {
                InvitarForm(
                    equipos = elegibles?.first, camaras = elegibles?.second, enviando = enviando, problema = problema,
                    onCancelar = { onCerrar(false) },
                    onInvitar = { nombre, admin, permisos, horas ->
                        enviando = true; problema = null
                        scope.launch {
                            when (val r = Central.invitar(link, nombre, admin, permisos, horas)) {
                                is CentralResult.Ok -> creada = r.value to horas
                                is CentralResult.Rejected -> problema = r.detail.ifBlank { "La Central no lo permitió" }
                                CentralResult.Unreachable -> problema = "La Central no responde"
                                CentralResult.Unauthorized -> problema = "La Central ya no reconoce este celular"
                                CentralResult.Bloqueada -> problema = "Desbloqueá Umbral con la huella para seguir."
                            }
                            enviando = false
                        }
                    },
                )
            } else {
                InvitacionLista(
                    c.first, c.second, tailscale,
                    onTailscale = { tailscale = it; LinkTailscale.guardar(ctx, it) },
                    onCompartir = { texto ->
                        val enviar = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto)
                        ctx.startActivity(Intent.createChooser(enviar, "Mandar la invitación").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    onCopiar = { texto ->
                        ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Invitación", texto))
                    },
                    onListo = { onCerrar(true) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InvitarForm(
    equipos: List<Elegible>?,
    camaras: List<Elegible>?,
    enviando: Boolean,
    problema: String?,
    onCancelar: () -> Unit,
    onInvitar: (String, Boolean, PermisosCasa, Int) -> Unit,
) {
    var nombre by remember { mutableStateOf("") }
    var admin by remember { mutableStateOf(false) }
    var permisos by remember { mutableStateOf(PermisosCasa(monitor = false)) }
    var horas by remember { mutableIntStateOf(48) }
    Surface(color = MaterialTheme.colorScheme.background) {
    Column(Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancelar) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Volver") }
            Text("Invitar a alguien", style = MaterialTheme.typography.headlineSmall)
        }
        OutlinedTextField(
            nombre, { nombre = it.take(40) }, label = { Text("Nombre") }, singleLine = true,
            supportingText = { Text("Así lo van a ver los demás en la casa") }, modifier = Modifier.fillMaxWidth(),
        )
        Interruptor("Administra la casa", "Puede invitar, sacar gente y cambiar la Central. Ve todo.", admin) { admin = it }
        if (!admin) {
            Text("Qué puede ver y usar", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            PermisosEditor(permisos, equipos, camaras) { permisos = it }
        }
        Text("La invitación vence en", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Invitar.VIGENCIAS.forEach { h ->
                FilterChip(selected = horas == h, onClick = { horas = h }, label = { Text(Invitar.textoVigencia(h)) })
            }
        }
        problema?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = { onInvitar(nombre, admin, if (admin) PermisosCasa.TODOS else permisos, horas) },
            enabled = nombre.isNotBlank() && !enviando, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text(if (enviando) "Creando…" else "Crear invitación") }
    }
    }
}

/**
 * Permisos con interruptores: todos los equipos o algunos (se eligen de los que hay en la Central), lo mismo con las
 * cámaras, el Monitor y la presencia. Con [equipos] o [camaras] en null todavía se están cargando.
 */
@Composable
fun PermisosEditor(p: PermisosCasa, equipos: List<Elegible>?, camaras: List<Elegible>?, onCambio: (PermisosCasa) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Interruptor("Todos los equipos", "Incluidos los que se agreguen después", p.equipos == null) {
            onCambio(p.copy(equipos = if (it) null else emptySet()))
        }
        p.equipos?.let { elegidos ->
            Elegibles(equipos, elegidos, "No hay equipos en la Central") { onCambio(p.copy(equipos = it)) }
        }
        Interruptor("Ve el Monitor", "CPU, RAM, temperatura e incidentes de las PC", p.monitor) { onCambio(p.copy(monitor = it)) }
        Interruptor("Todas las cámaras", "Incluidas las que se agreguen después", p.camaras == null) {
            onCambio(p.copy(camaras = if (it) null else emptySet()))
        }
        p.camaras?.let { elegidas ->
            Elegibles(camaras, elegidas, "No hay cámaras en la Central") { onCambio(p.copy(camaras = it)) }
        }
        Interruptor("Ve quién está en casa", "Si no, ve a los demás pero no dónde están", p.presencia) { onCambio(p.copy(presencia = it)) }
    }
}

@Composable
private fun Elegibles(lista: List<Elegible>?, elegidos: Set<String>, vacio: String, onCambio: (Set<String>) -> Unit) {
    Column(Modifier.padding(start = 16.dp)) {
        when {
            lista == null -> Text("Cargando…", style = MaterialTheme.typography.bodySmall)
            lista.isEmpty() -> Text(vacio, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> lista.forEach { e ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(e.id in elegidos, role = Role.Checkbox) { si -> onCambio(if (si) elegidos + e.id else elegidos - e.id) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = e.id in elegidos, onCheckedChange = null)
                    Spacer(Modifier.width(12.dp))
                    Text(e.nombre)
                }
            }
        }
    }
}

@Composable
fun Interruptor(titulo: String, detalle: String?, valor: Boolean, onCambio: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(valor, role = Role.Switch, onValueChange = onCambio),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(titulo, style = MaterialTheme.typography.bodyLarge)
            detalle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = valor, onCheckedChange = null)
    }
}

/** La invitación creada: QR, link de Tailscale (se pega una vez) y el mensaje para compartir. */
@Composable
fun InvitacionLista(
    inv: InvitacionCreada,
    horas: Int,
    tailscale: String,
    onTailscale: (String) -> Unit,
    onCompartir: (String) -> Unit,
    onCopiar: (String) -> Unit,
    onListo: () -> Unit,
) {
    val texto = Invitar.mensaje(inv.nombre, tailscale, inv.enlace, horas)
    val codigoQr = remember(inv.enlace) { runCatching { qr(inv.enlace) }.getOrNull() }
    Surface(color = MaterialTheme.colorScheme.background) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Invitación para ${inv.nombre}", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Es de un solo uso y vence en ${Invitar.textoVigencia(horas)}. Mandásela por WhatsApp o, si está con vos, que escanee el QR con la cámara.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        codigoQr?.let {
            Box(
                Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(12.dp),
            ) { Image(it, contentDescription = "QR de la invitación", Modifier.size(220.dp)) }
        }
        OutlinedTextField(
            tailscale, onTailscale, label = { Text("Link para compartir la Central en Tailscale") }, singleLine = true,
            supportingText = {
                Text("En la consola de Tailscale: Machines › la Central › Share › Copy invite link. Se recuerda para la próxima.")
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { onCompartir(texto) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Icon(Icons.Outlined.Share, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Compartir invitación")
        }
        OutlinedButton(onClick = { onCopiar(texto) }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Copiar el mensaje") }
        TextButton(onClick = onListo, Modifier.align(Alignment.CenterHorizontally)) { Text("Listo") }
    }
    }
}
