package com.jfedele.wol

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Cuánto vale un dato de presencia: la app avisa cada 15 minutos (ver [Presencia]). */
const val PRESENCIA_FRESCA_MS = 35 * 60_000L

/** Cómo se muestra dónde está un miembro. */
enum class Donde { CASA, AFUERA, NO_SE }

/** Dónde está [m] ahora, según su último aviso. Un aviso viejo no dice nada del presente. */
fun donde(m: Miembro, ahora: Long = System.currentTimeMillis()): Donde = when {
    ahora - m.ultimo > PRESENCIA_FRESCA_MS -> Donde.NO_SE
    m.lugar == "casa" -> Donde.CASA
    m.lugar == "afuera" -> Donde.AFUERA
    else -> Donde.NO_SE
}

/** "hace 5 min", "hace 2 h", "hace 3 días". */
fun haceCuanto(desde: Long, ahora: Long = System.currentTimeMillis()): String {
    val min = ((ahora - desde) / 60_000).coerceAtLeast(0)
    return when {
        min < 1 -> "recién"
        min < 60 -> "hace $min min"
        min < 48 * 60 -> "hace ${min / 60} h"
        else -> "hace ${min / (24 * 60)} días"
    }
}

/** La línea de estado debajo del nombre de cada miembro. */
fun estadoMiembro(m: Miembro, ahora: Long = System.currentTimeMillis()): String = when (donde(m, ahora)) {
    Donde.CASA -> "En casa · ${haceCuanto(m.ultimo, ahora)}"
    Donde.AFUERA -> "Afuera · ${haceCuanto(m.ultimo, ahora)}"
    Donde.NO_SE -> when (m.lugar) {
        "casa" -> "Estuvo en casa · ${haceCuanto(m.ultimo, ahora)}"
        "afuera" -> "Estuvo afuera · ${haceCuanto(m.ultimo, ahora)}"
        else -> "Se conectó ${haceCuanto(m.ultimo, ahora)}"
    }
}

data class CasaUi(
    val grupo: Grupo? = null,
    val cargando: Boolean = false,
    /** Por qué no se ve el grupo (sin Central, sin respuesta, clave que no es de un miembro…). */
    val problema: String? = null,
    /** Invitaciones sin usar (sólo las ve un administrador). */
    val invitaciones: List<InvitacionPendiente> = emptyList(),
)

/** Contenedor con estado de la pestaña Casa. */
@Composable
fun CasaPantalla(
    link: CentralLink?,
    onAdministrar: () -> Unit,
    /** Entró con su usuario desde este celular: hay vínculo nuevo con la Central. */
    onVinculado: (CentralLink) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var ui by remember { mutableStateOf(CasaUi(cargando = link != null)) }

    suspend fun cargar() {
        val l = link ?: run { ui = CasaUi(); return }
        ui = ui.copy(cargando = true)
        ui = when (val r = Central.grupo(l)) {
            is CentralResult.Ok -> CasaUi(
                r.value,
                invitaciones = if (r.value.administro) (Central.invitaciones(l) as? CentralResult.Ok)?.value.orEmpty() else emptyList(),
            )
            CentralResult.Unreachable -> ui.copy(cargando = false, problema = "La Central no responde. Revisá que esté prendida y con Tailscale.")
            CentralResult.Unauthorized -> CasaUi(problema = "La Central ya no reconoce este celular. Volvé a vincularlo.")
            is CentralResult.Rejected -> CasaUi(problema = "Este celular todavía no es miembro de la casa. Pedile una invitación a quien administra la Central.")
        }
    }

    fun avisar(r: CentralResult<*>, ok: String) = scope.launch {
        val msg = when (r) {
            is CentralResult.Ok -> ok
            is CentralResult.Rejected -> r.detail.ifBlank { "La Central no lo permitió" }
            CentralResult.Unreachable -> "La Central no responde"
            CentralResult.Unauthorized -> "La Central ya no reconoce este celular"
        }
        snackbar.showSnackbar(msg)
        if (r is CentralResult.Ok) cargar()
    }

    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(link, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { cargar(); delay(60_000) }
        }
    }

    var entrando by remember { mutableStateOf(false) }
    if (entrando) EntrarDialog(onListo = { entrando = false; onVinculado(it) }, onCancelar = { entrando = false })

    // Crear usuario (quien viene de antes de la 1.7) o cambiar la contraseña.
    var cuenta by remember { mutableStateOf<Boolean?>(null) }
    var problemaCuenta by remember { mutableStateOf<String?>(null) }
    cuenta?.let { crear ->
        ContrasenaDialog(
            crearUsuario = crear, problema = problemaCuenta,
            onGuardar = { usuario, actual, nueva ->
                scope.launch {
                    val r = if (crear) Central.crearUsuario(link!!, usuario, nueva) else Central.cambiarContrasena(link!!, actual, nueva)
                    when (r) {
                        is CentralResult.Ok -> { cuenta = null; problemaCuenta = null; avisar(r, if (crear) "Listo: tu usuario es «${usuario.trim().lowercase()}»" else "Cambiaste tu contraseña") }
                        is CentralResult.Rejected -> problemaCuenta = CuentaCasa.mensaje(r.code, r.error, r.detail)
                        else -> problemaCuenta = "La Central no responde"
                    }
                }
            },
            onCancelar = { cuenta = null; problemaCuenta = null },
        )
    }

    var invitando by remember { mutableStateOf(false) }
    if (invitando && link != null) {
        InvitarDialog(link) { creada -> invitando = false; if (creada) scope.launch { cargar() } }
    }

    CasaContent(
        ui = ui,
        hayCentral = link != null,
        snackbar = snackbar,
        onRefrescar = { scope.launch { cargar() } },
        onMiNombre = { n -> scope.launch { avisar(Central.miNombre(link!!, n), "Listo: ahora sos «${n.trim()}»") } },
        onCambiar = { m, nombre, admin ->
            scope.launch {
                val r = Central.cambiarMiembro(link!!, m.id, nombre.takeIf { it != m.nombre }, admin.takeIf { it != m.admin })
                avisar(r, "Se guardaron los cambios de ${nombre.trim()}")
            }
        },
        onSacar = { m -> scope.launch { avisar(Central.sacarMiembro(link!!, m.id), "${m.nombre} ya no es parte de la casa") } },
        onAdministrar = onAdministrar,
        onInvitar = { invitando = true },
        onEntrar = { entrando = true },
        onCrearUsuario = { cuenta = true },
        onCambiarContrasena = { cuenta = false },
        onRevocarInvitacion = { i -> scope.launch { avisar(Central.revocarInvitacion(link!!, i.id), "Se revocó la invitación de ${i.nombre}") } },
        modifier = modifier,
    )
}

/** La pestaña Casa sin estado: la lista de miembros, quién está en casa y lo que puede hacer un administrador. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CasaContent(
    ui: CasaUi,
    hayCentral: Boolean,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    onRefrescar: () -> Unit = {},
    onMiNombre: (String) -> Unit = {},
    onCambiar: (Miembro, String, Boolean) -> Unit = { _, _, _ -> },
    onSacar: (Miembro) -> Unit = {},
    onAdministrar: () -> Unit = {},
    onInvitar: () -> Unit = {},
    onEntrar: () -> Unit = {},
    onCrearUsuario: () -> Unit = {},
    onCambiarContrasena: () -> Unit = {},
    onRevocarInvitacion: (InvitacionPendiente) -> Unit = {},
    ahora: Long = System.currentTimeMillis(),
    modifier: Modifier = Modifier,
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    var editando by remember { mutableStateOf<Miembro?>(null) }
    var renombrandome by remember { mutableStateOf(false) }
    var revocando by remember { mutableStateOf<InvitacionPendiente?>(null) }
    val grupo = ui.grupo

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            LargeTopAppBar(
                title = { Text("Casa", modifier = Modifier.semantics { heading() }) },
                actions = {
                    if (hayCentral) {
                        IconButton(onClick = onRefrescar, enabled = !ui.cargando) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Actualizar")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (grupo == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                when {
                    ui.cargando -> CircularProgressIndicator()
                    else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CasaVacia(
                            if (!hayCentral) "Cuando este celular se una a la casa, acá vas a ver a todos los que forman parte y quién está en casa. Para unirte, abrí la invitación que te mandaron."
                            else ui.problema ?: "Todavía no hay nadie en el grupo.",
                        )
                        if (!hayCentral) {
                            OutlinedButton(onClick = onEntrar, modifier = Modifier.heightIn(min = 48.dp)) { Text("¿Ya sos miembro? Entrá con tu usuario") }
                        }
                    }
                }
            }
            return@Scaffold
        }

        val yo = grupo.miembros.firstOrNull { it.id == grupo.yo }
        val otros = grupo.miembros.filter { it.id != grupo.yo }
            .sortedWith(compareBy<Miembro> { donde(it, ahora).ordinal }.thenBy { it.nombre.lowercase() })
        val enCasa = grupo.miembros.count { donde(it, ahora) == Donde.CASA }

        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp, top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    when (enCasa) {
                        0 -> "Nadie en casa ahora"
                        1 -> "1 persona en casa"
                        else -> "$enCasa personas en casa"
                    } + " · ${grupo.miembros.size} en el grupo",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
                )
            }
            ui.problema?.let { p -> item { Aviso(p) } }
            if (grupo.yo != null && !grupo.tieneUsuario) {
                item {
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Creá tu usuario y contraseña", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(
                                "Te sirven para entrar desde otro celular sin pedir una invitación.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Button(onClick = onCrearUsuario) { Text("Crear usuario") }
                        }
                    }
                }
            }
            if (yo != null) {
                item { Seccion("Vos") }
                item {
                    TarjetaMiembro(yo, ahora, esYo = true, onClick = { renombrandome = true }, accion = {
                        Icon(Icons.Outlined.Edit, contentDescription = "Cambiar mi nombre", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    })
                }
            }
            if (otros.isNotEmpty()) {
                item { Seccion("Los demás") }
                items(otros, key = { it.id }) { m ->
                    TarjetaMiembro(m, ahora, esYo = false, onClick = if (grupo.administro) ({ editando = m }) else null)
                }
            } else if (!grupo.administro) {
                item {
                    Text(
                        "Para sumar a alguien, pedile a quien administra la casa que le mande una invitación.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(4.dp),
                    )
                }
            }
            if (grupo.administro) {
                if (ui.invitaciones.isNotEmpty()) {
                    item { Seccion("Invitaciones sin usar") }
                    items(ui.invitaciones, key = { "inv-" + it.id }) { i ->
                        TarjetaInvitacion(i, ahora, onRevocar = { revocando = i })
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
                item {
                    Button(onClick = onInvitar, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Icon(Icons.Outlined.PersonAdd, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Invitar a alguien")
                    }
                }
                item {
                    FilledTonalButton(onClick = onAdministrar, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Icon(Icons.Outlined.Settings, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Administrar la Central")
                    }
                }
                item {
                    Text(
                        "Como administrador podés tocar a cualquiera para cambiarle el nombre, nombrarlo administrador o sacarlo de la casa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }

    if (renombrandome) {
        val yo = grupo?.miembros?.firstOrNull { it.id == grupo.yo }
        if (yo != null) {
            NombreDialog(
                titulo = "Tu nombre en la casa",
                inicial = yo.nombre,
                onListo = { renombrandome = false; onMiNombre(it) },
                onCancelar = { renombrandome = false },
            )
        } else renombrandome = false
    }

    revocando?.let { i ->
        AlertDialog(
            onDismissRequest = { revocando = null },
            title = { Text("¿Revocar la invitación de ${i.nombre}?") },
            text = { Text("El enlace deja de servir. Si hace falta, podés crear otra.") },
            confirmButton = {
                TextButton(
                    onClick = { revocando = null; onRevocarInvitacion(i) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Revocar") }
            },
            dismissButton = { TextButton(onClick = { revocando = null }) { Text("Cancelar") } },
        )
    }

    editando?.let { m ->
        MiembroDialog(
            m = m,
            onGuardar = { nombre, admin -> editando = null; onCambiar(m, nombre, admin) },
            onSacar = { editando = null; onSacar(m) },
            onCancelar = { editando = null },
        )
    }
}

@Composable
private fun Seccion(texto: String) {
    Text(
        texto,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp).semantics { heading() },
    )
}

@Composable
private fun Aviso(texto: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(16.dp)) {
        Text(texto, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CasaVacia(texto: String) {
    Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.Home, contentDescription = null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(texto, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Ámbar de la luz de la casa (el del ícono): se usa para «en casa». En el tema claro va más oscuro para que el texto
 * se lea (#FFB04A sobre blanco da 1,8:1; #B45309 da 5:1).
 */
@Composable
private fun luzDeCasa(): Color =
    if (MaterialTheme.colorScheme.background.luminance() < 0.5f) Color(0xFFFFB04A) else Color(0xFFB45309)

@Composable
private fun TarjetaMiembro(
    m: Miembro,
    ahora: Long,
    esYo: Boolean,
    onClick: (() -> Unit)?,
    accion: (@Composable () -> Unit)? = null,
) {
    val d = donde(m, ahora)
    val cs = MaterialTheme.colorScheme
    val LuzDeCasa = luzDeCasa()
    val estado = estadoMiembro(m, ahora)
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        modifier = Modifier.fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(onClickLabel = if (esYo) "Cambiar mi nombre" else "Editar", role = Role.Button, onClick = onClick)
                else Modifier,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = "${m.nombre}${if (esYo) ", vos" else ""}${if (m.admin) ", administra" else ""}. $estado"
            },
    ) {
        Row(Modifier.padding(16.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Box(
                    Modifier.size(48.dp).clip(CircleShape)
                        .background(if (d == Donde.CASA) LuzDeCasa.copy(alpha = 0.22f) else cs.surfaceContainerHighest),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        m.nombre.trim().firstOrNull()?.uppercase() ?: "?",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (d == Donde.CASA) LuzDeCasa else cs.onSurfaceVariant,
                    )
                }
                Box(
                    Modifier.size(14.dp).clip(CircleShape)
                        .background(
                            when (d) {
                                Donde.CASA -> LuzDeCasa
                                Donde.AFUERA -> cs.onSurfaceVariant
                                Donde.NO_SE -> cs.surfaceContainer
                            },
                        )
                        .border(2.dp, cs.surfaceContainer, CircleShape),
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        m.nombre, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    if (m.admin) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, Modifier.size(18.dp), tint = cs.primary)
                    }
                }
                Text(estado, style = MaterialTheme.typography.bodyMedium, color = if (d == Donde.CASA) LuzDeCasa else cs.onSurfaceVariant)
                Text(
                    (if (m.admin) "Administra · " else "") + m.modelo,
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            accion?.let { Spacer(Modifier.width(8.dp)); it() }
        }
    }
}

@Composable
private fun TarjetaInvitacion(i: InvitacionPendiente, ahora: Long, onRevocar: () -> Unit) {
    val horas = ((i.vence - ahora) / 3_600_000L).coerceAtLeast(0)
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(16.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(i.nombre, style = MaterialTheme.typography.titleMedium)
                Text(
                    (if (i.admin) "Administra · " else "") + (if (horas < 1) "Vence en menos de una hora" else "Vence en $horas h"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onRevocar) { Text("Revocar") }
        }
    }
}

@Composable
private fun NombreDialog(titulo: String, inicial: String, onListo: (String) -> Unit, onCancelar: () -> Unit) {
    var nombre by remember { mutableStateOf(inicial) }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(titulo) },
        text = {
            OutlinedTextField(
                nombre, { nombre = it.take(40) }, singleLine = true,
                label = { Text("Nombre") }, supportingText = { Text("Así te ven los demás en la casa") },
            )
        },
        confirmButton = { TextButton(onClick = { onListo(nombre) }, enabled = nombre.isNotBlank()) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

@Composable
private fun MiembroDialog(m: Miembro, onGuardar: (String, Boolean) -> Unit, onSacar: () -> Unit, onCancelar: () -> Unit) {
    var nombre by remember { mutableStateOf(m.nombre) }
    var admin by remember { mutableStateOf(m.admin) }
    var confirmarSacar by remember { mutableStateOf(false) }
    if (confirmarSacar) {
        AlertDialog(
            onDismissRequest = { confirmarSacar = false },
            title = { Text("¿Sacar a ${m.nombre} de la casa?") },
            text = { Text("Su celular deja de poder encender equipos, ver las cámaras y ver a los demás. Puede volver a unirse desde el Wi-Fi de casa.") },
            confirmButton = {
                TextButton(onClick = onSacar, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text("Sacar")
                }
            },
            dismissButton = { TextButton(onClick = { confirmarSacar = false }) { Text("Cancelar") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(m.nombre) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(nombre, { nombre = it.take(40) }, singleLine = true, label = { Text("Nombre") })
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(value = admin, role = Role.Switch, onValueChange = { admin = it }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Administra la casa", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "Puede sumar y sacar gente y cambiar la Central",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = admin, onCheckedChange = null)
                }
                TextButton(
                    onClick = { confirmarSacar = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Sacar de la casa") }
            }
        },
        confirmButton = {
            TextButton(onClick = { onGuardar(nombre, admin) }, enabled = nombre.isNotBlank()) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}
