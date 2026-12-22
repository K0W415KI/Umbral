package com.jfedele.wol

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.style.TextAlign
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

/** Qué decir en Casa cuando la Central contesta que no al pedir el grupo. Sólo un 403 es «todavía no es miembro». */
fun problemaCasa(codigo: Int, error: String, detalle: String): String = when {
    codigo == 403 -> "Este celular todavía no es miembro de la casa. Pedile una invitación a quien administra la Central."
    error == "grupo_ilegible" -> "La Central no puede leer los datos de la casa. Revisala en su pantalla o en el panel."
    codigo >= 500 -> "La Central tuvo un problema" + (detalle.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ".")
    else -> detalle.replaceFirstChar { it.uppercase() }.ifBlank { "La Central no lo permitió (error $codigo)." }
}

/**
 * La línea de estado debajo del nombre de cada miembro. Sin el permiso de ver quién está en casa, la Central no manda
 * ni el lugar ni cuándo se conectó (`ultimo` llega en 0): no se inventa una fecha.
 */
fun estadoMiembro(m: Miembro, ahora: Long = System.currentTimeMillis()): String = if (m.ultimo <= 0L && m.lugar == null) {
    "No sabés dónde está"
} else when (donde(m, ahora)) {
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
    /** Se fue de la casa: este celular deja de estar vinculado. */
    onDesvinculado: () -> Unit = {},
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
            CentralResult.Bloqueada -> ui.copy(cargando = false, problema = "Desbloqueá Umbral con la huella para seguir.")
            is CentralResult.Rejected -> CasaUi(problema = problemaCasa(r.code, r.error, r.detail))
        }
    }

    fun avisar(r: CentralResult<*>, ok: String) = scope.launch {
        val msg = when (r) {
            is CentralResult.Ok -> ok
            is CentralResult.Rejected -> r.detail.ifBlank { "La Central no lo permitió" }
            CentralResult.Unreachable -> "La Central no responde"
            CentralResult.Unauthorized -> "La Central ya no reconoce este celular"
            CentralResult.Bloqueada -> "Desbloqueá Umbral con la huella para seguir."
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

    val pedirHuella = LocalPedirHuella.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var huella by remember { mutableStateOf(Bloqueo.activo(ctx)) }
    val hayHuella = remember { Bloqueo.disponible(ctx) }
    var elegibles by remember { mutableStateOf<Pair<List<Elegible>, List<Elegible>>?>(null) }
    var recuperacion by remember { mutableStateOf<Pair<String, String>?>(null) }
    recuperacion?.let { (nombre, codigo) -> RecuperacionDialog(nombre, codigo) { recuperacion = null } }
    var misDispositivos by remember { mutableStateOf(false) }
    if (misDispositivos && link != null) MisDispositivosDialog(link) { misDispositivos = false }

    var entrando by remember { mutableStateOf(false) }
    if (entrando) EntrarDialog(onListo = { entrando = false; onVinculado(it) }, onCancelar = { entrando = false })

    // Crear usuario (quien viene de antes de la 1.7) o cambiar la contraseña.
    var cuenta by remember { mutableStateOf<Boolean?>(null) }
    var problemaCuenta by remember { mutableStateOf<String?>(null) }
    cuenta?.let { crear ->
        ContrasenaDialog(
            crearUsuario = crear, problema = problemaCuenta,
            onGuardar = { usuario, actual, nueva ->
                pedirHuella(if (crear) "Crear tu usuario" else "Cambiar tu contraseña") { scope.launch {
                    val r = if (crear) Central.crearUsuario(link!!, usuario, nueva) else Central.cambiarContrasena(link!!, actual, nueva)
                    when (r) {
                        is CentralResult.Ok -> { cuenta = null; problemaCuenta = null; avisar(r, if (crear) "Listo: tu usuario es «${usuario.trim().lowercase()}»" else "Cambiaste tu contraseña") }
                        is CentralResult.Rejected -> problemaCuenta = CuentaCasa.mensaje(r.code, r.error, r.detail)
                        else -> problemaCuenta = "La Central no responde"
                    }
                } }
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
        elegibles = elegibles,
        onEditar = { if (elegibles == null && link != null) scope.launch { elegibles = Central.elegibles(link) } },
        onCambiar = { m, nombre, admin, permisos ->
            pedirHuella("Guardar los cambios de ${m.nombre}") { scope.launch {
                var r: CentralResult<*> = Central.cambiarMiembro(link!!, m.id, nombre.takeIf { it != m.nombre }, admin.takeIf { it != m.admin })
                if (r is CentralResult.Ok && permisos != null && permisos != m.permisos && !admin) r = Central.permisos(link, m.id, permisos)
                avisar(r, "Se guardaron los cambios de ${nombre.trim()}")
            } }
        },
        onSacarDispositivo = { m, d ->
            val listo = when {
                m.dispositivos.size > 1 -> "Se sacó ${d.modelo} de ${m.nombre}"
                m.usuario == null -> "Se sacó ${d.modelo}: ${m.nombre} salió de la casa"
                else -> "Se sacó ${d.modelo}: ${m.nombre} se quedó sin dispositivos"
            }
            pedirHuella("Sacar un dispositivo de ${m.nombre}") { scope.launch { avisar(Central.sacarDispositivo(link!!, m.id, d.id), listo) } }
        },
        onRecuperacion = { m ->
            pedirHuella("Código de recuperación para ${m.nombre}") { scope.launch {
                when (val r = Central.codigoRecuperacion(link!!, m.id)) {
                    is CentralResult.Ok -> recuperacion = m.nombre to r.value
                    else -> avisar(r, "")
                }
            } }
        },
        onMisDispositivos = { misDispositivos = true },
        onSalir = {
            scope.launch {
                when (val r = Central.salirDeLaCasa(link!!)) {
                    is CentralResult.Ok -> onDesvinculado()
                    else -> avisar(r, "")
                }
            }
        },
        onSacar = { m -> pedirHuella("Sacar a ${m.nombre} de la casa") { scope.launch { avisar(Central.sacarMiembro(link!!, m.id), "${m.nombre} ya no es parte de la casa") } } },
        onAdministrar = onAdministrar,
        onInvitar = { pedirHuella("Invitar a alguien") { invitando = true } },
        huellaAlAbrir = huella.takeIf { hayHuella },
        onHuellaAlAbrir = { si -> pedirHuella(if (si) "Pedir huella al abrir" else "Dejar de pedir huella al abrir") { huella = si; Bloqueo.activar(ctx, si); PcRepository(ctx).reproteger() } },
        onEntrar = { entrando = true },
        onCrearUsuario = { cuenta = true },
        onCambiarContrasena = { cuenta = false },
        onRevocarInvitacion = { i -> pedirHuella("Revocar la invitación de ${i.nombre}") { scope.launch { avisar(Central.revocarInvitacion(link!!, i.id), "Se revocó la invitación de ${i.nombre}") } } },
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
    elegibles: Pair<List<Elegible>, List<Elegible>>? = null,
    onEditar: () -> Unit = {},
    onCambiar: (Miembro, String, Boolean, PermisosCasa?) -> Unit = { _, _, _, _ -> },
    onSacar: (Miembro) -> Unit = {},
    onSacarDispositivo: (Miembro, DispositivoCasa) -> Unit = { _, _ -> },
    onRecuperacion: (Miembro) -> Unit = {},
    onMisDispositivos: () -> Unit = {},
    /** Null si el celular no tiene huella ni bloqueo de pantalla (no se ofrece). */
    huellaAlAbrir: Boolean? = null,
    onHuellaAlAbrir: (Boolean) -> Unit = {},
    onSalir: () -> Unit = {},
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
    var saliendo by remember { mutableStateOf(false) }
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
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        if (grupo.tieneUsuario) {
                            OutlinedButton(onClick = onCambiarContrasena, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Contraseña") }
                        }
                        OutlinedButton(onClick = onMisDispositivos, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Mis dispositivos") }
                    }
                }
                huellaAlAbrir?.let { si ->
                    item { Interruptor("Pedir huella al abrir", "También al volver después de ${Bloqueo.MINUTOS} minutos. Para administrar se pide siempre.", si, onHuellaAlAbrir) }
                }
                if (grupo.permisos != PermisosCasa.TODOS) {
                    item {
                        Text(
                            "Lo que podés ver: ${grupo.permisos.resumen().replaceFirstChar { it.lowercase() }}.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
            if (otros.isNotEmpty()) {
                item { Seccion("Los demás") }
                items(otros, key = { it.id }) { m ->
                    TarjetaMiembro(m, ahora, esYo = false, onClick = if (grupo.administro) ({ editando = m; onEditar() }) else null)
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
                        "Como administrador podés tocar a cualquiera para cambiarle el nombre, los permisos, nombrarlo administrador o sacarlo de la casa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
            if (yo != null) {
                item {
                    TextButton(
                        onClick = { saliendo = true },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Salir de la casa") }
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
            elegibles = elegibles,
            onGuardar = { nombre, admin, permisos -> editando = null; onCambiar(m, nombre, admin, permisos) },
            onSacar = { editando = null; onSacar(m) },
            onSacarDispositivo = { d -> editando = null; onSacarDispositivo(m, d) },
            onRecuperacion = { editando = null; onRecuperacion(m) },
            onCancelar = { editando = null },
        )
    }

    if (saliendo) {
        AlertDialog(
            onDismissRequest = { saliendo = false },
            title = { Text("¿Salir de la casa?") },
            text = { Text("Este celular deja de poder encender equipos, ver las cámaras y ver a los demás. Para volver vas a necesitar una invitación nueva.") },
            confirmButton = {
                TextButton(onClick = { saliendo = false; onSalir() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text("Salir")
                }
            },
            dismissButton = { TextButton(onClick = { saliendo = false }) { Text("Cancelar") } },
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

/**
 * Ficha de una persona para un administrador: nombre, rol, permisos, sus dispositivos, código de recuperación de
 * contraseña y sacarla de la casa.
 */
@Composable
private fun MiembroDialog(
    m: Miembro,
    elegibles: Pair<List<Elegible>, List<Elegible>>?,
    onGuardar: (String, Boolean, PermisosCasa?) -> Unit,
    onSacar: () -> Unit,
    onSacarDispositivo: (DispositivoCasa) -> Unit,
    onRecuperacion: () -> Unit,
    onCancelar: () -> Unit,
) {
    var nombre by remember { mutableStateOf(m.nombre) }
    var admin by remember { mutableStateOf(m.admin) }
    var permisos by remember { mutableStateOf(m.permisos) }
    var confirmarSacar by remember { mutableStateOf(false) }
    var aSacar by remember { mutableStateOf<DispositivoCasa?>(null) }
    aSacar?.let { d ->
        ConfirmarSacarDispositivo(m, d, onSoloDispositivo = { onSacarDispositivo(d) }, onSacarPersona = onSacar, onCancelar = { aSacar = null })
        return
    }
    if (confirmarSacar) {
        AlertDialog(
            onDismissRequest = { confirmarSacar = false },
            title = { Text("¿Sacar a ${m.nombre} de la casa?") },
            text = {
                Text(
                    "Sus celulares dejan de poder encender equipos, ver las cámaras y ver a los demás. Para volver va a necesitar una invitación nueva.\n\n" +
                        "Acordate de dejar de compartirle la Central en Tailscale (consola de Tailscale › Machines › la Central › Share).",
                )
            },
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                m.usuario?.let { Text("Usuario: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                OutlinedTextField(nombre, { nombre = it.take(40) }, singleLine = true, label = { Text("Nombre") })
                Interruptor("Administra la casa", "Puede invitar, sacar gente y cambiar la Central. Ve todo.", admin) { admin = it }
                val p = permisos
                if (!admin && p != null) {
                    Text("Qué puede ver y usar", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    PermisosEditor(p, elegibles?.first, elegibles?.second) { permisos = it }
                }
                if (m.dispositivos.isNotEmpty()) {
                    Text("Sus dispositivos", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    m.dispositivos.forEach { d ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.modelo)
                                Text("Usado ${haceCuanto(d.ultimo)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { aSacar = d }) { Text("Sacar") }
                        }
                    }
                }
                if (m.usuario != null) {
                    TextButton(onClick = onRecuperacion) { Text("Generar código de recuperación") }
                }
                TextButton(
                    onClick = { confirmarSacar = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Sacar de la casa") }
            }
        },
        confirmButton = {
            TextButton(onClick = { onGuardar(nombre, admin, permisos) }, enabled = nombre.isNotBlank()) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

/**
 * Confirmación para sacar un dispositivo de otra persona, con el modelo y el último uso. Si es su último dispositivo lo
 * dice: sin usuario, la persona sale de la casa con él (no podría volver a entrar); con usuario, queda sin dispositivos
 * y se ofrece sacarla. Si administra, lo advierte de forma explícita: sin dispositivos sigue administrando y cuenta
 * como administradora (Central issue #10).
 */
@Composable
internal fun ConfirmarSacarDispositivo(
    m: Miembro,
    d: DispositivoCasa,
    onSoloDispositivo: () -> Unit,
    onSacarPersona: () -> Unit,
    onCancelar: () -> Unit,
    ahora: Long = System.currentTimeMillis(),
) {
    val cs = MaterialTheme.colorScheme
    val unico = m.dispositivos.size <= 1
    val sinUsuario = m.usuario == null
    @Composable fun Advertencia(texto: String) {
        Surface(color = cs.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Text(texto, Modifier.padding(12.dp), color = cs.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
        }
    }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("¿Sacar ${d.modelo} de ${m.nombre}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Usado ${haceCuanto(d.ultimo, ahora)}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                when {
                    unico && sinUsuario -> Advertencia("Es el único dispositivo de ${m.nombre} y no tiene usuario: al sacarlo, ${m.nombre} sale de la casa.")
                    unico -> Advertencia("${m.nombre} se queda sin dispositivos. Con su usuario puede volver a entrar; si ya no usa la casa, sacala.")
                    else -> Text("Ese dispositivo deja de llegar a la Central. Con su usuario puede volver a sumarlo.")
                }
                if (unico && m.admin) {
                    Advertencia(
                        if (sinUsuario) "${m.nombre} administra la casa: deja de hacerlo. Si es la única que administra, la Central no lo permite: nombrá a otra persona antes."
                        else "${m.nombre} administra la casa: sin dispositivos sigue administrando y cuenta como administradora aunque nadie la use. Si es un registro viejo, sacala (si es la única que administra, nombrá a otra persona antes).",
                    )
                }
            }
        },
        // Una sola columna con los tres botones: con un nombre largo, «Cancelar» aparte quedaba encimado.
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                TextButton(onClick = onSoloDispositivo, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) {
                    Text(
                        if (unico && sinUsuario) "Sacarlo y que ${m.nombre} salga" else if (unico) "Sacar sólo el dispositivo" else "Sacar",
                        textAlign = TextAlign.End,
                    )
                }
                if (unico && !sinUsuario) {
                    TextButton(onClick = onSacarPersona, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) {
                        Text("Sacar a ${m.nombre} de la casa", textAlign = TextAlign.End)
                    }
                }
                TextButton(onClick = onCancelar) { Text("Cancelar") }
            }
        },
    )
}

/** El código de recuperación recién generado: se muestra una vez y se puede compartir. */
@Composable
private fun RecuperacionDialog(nombre: String, codigo: String, onListo: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val texto = "Tu código para elegir una contraseña nueva en Umbral es:\n$codigo\n\n" +
        "En Umbral: Casa › ¿Ya sos miembro? Entrá con tu usuario › Olvidé mi contraseña. Vence en 48 horas y sirve una sola vez."
    AlertDialog(
        onDismissRequest = onListo,
        title = { Text("Código para $nombre") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Con este código $nombre elige una contraseña nueva. Vence en 48 horas y sirve una sola vez.")
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(codigo, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val enviar = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, texto)
                ctx.startActivity(android.content.Intent.createChooser(enviar, "Mandar el código").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Compartir") }
        },
        dismissButton = { TextButton(onClick = onListo) { Text("Listo") } },
    )
}

/** Mis dispositivos: los celulares y tablets con los que entré; puedo sacar cualquiera menos este. */
@Composable
private fun MisDispositivosDialog(link: CentralLink, onCerrar: () -> Unit) {
    val pedirHuella = LocalPedirHuella.current
    val scope = rememberCoroutineScope()
    var lista by remember { mutableStateOf<List<DispositivoCasa>?>(null) }
    var problema by remember { mutableStateOf<String?>(null) }
    suspend fun cargar() {
        when (val r = Central.misDispositivos(link)) {
            is CentralResult.Ok -> lista = r.value
            is CentralResult.Rejected -> problema = r.detail.ifBlank { "La Central no lo permitió" }
            else -> problema = "La Central no responde"
        }
    }
    LaunchedEffect(link) { cargar() }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Mis dispositivos") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val l = lista
                when {
                    problema != null -> Text(problema!!, color = MaterialTheme.colorScheme.error)
                    l == null -> CircularProgressIndicator()
                    else -> l.forEach { d ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(d.modelo + if (d.este) " (este)" else "")
                                Text("Usado ${haceCuanto(d.ultimo)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            // Sacar dispositivos pide la huella siempre (como el resto de lo que administra).
                            if (!d.este) TextButton(onClick = {
                                pedirHuella("Sacar ${d.modelo}") { scope.launch { Central.sacarMiDispositivo(link, d.id); cargar() } }
                            }) { Text("Sacar") }
                        }
                    }
                }
                Text(
                    "Si no reconocés alguno, sacalo y cambiá tu contraseña.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text("Listo") } },
    )
}
