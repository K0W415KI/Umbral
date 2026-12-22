package com.jfedele.wol

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.jfedele.wol.ui.LocalStatusColors
import com.jfedele.wol.ui.Tabular
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val MaxWidth = 640.dp

/** Lo que muestra el módulo de administración (sin red, así se puede dibujar en las pruebas). */
data class AdminUi(
    val sesion: Boolean,
    val hayUsuario: Boolean = true,
    val cargando: Boolean = false,
    val info: AdminInfo? = null,
    val equipos: List<AdminEquipo> = emptyList(),
    val usuario: String? = null,
    val sinConexion: Boolean = false,
    val actualizacion: AdminActualizacion? = null,
    /** Null si la Central no tiene cámaras / vínculo automático (versión anterior). */
    val camaras: List<AdminCamara>? = null,
    val dispositivos: List<AdminDispositivo>? = null,
    /** Cámaras encontradas en la red sin dar de alta (null si la Central no busca: anterior a la 1.4.0). */
    val busqueda: AdminBusqueda? = null,
    /** Router de casa (null si la Central no lo soporta: anterior a la 1.6.0). */
    val router: AdminRouter? = null,
    /** Equipos que conoce el router (null mientras no se pidieron o si no respondió). */
    val red: List<AdminEquipoRed>? = null,
    /** Por qué no se pudo leer el router, si pasó. */
    val errorRed: String? = null,
)

/**
 * Módulo nativo para administrar la Central desde WOL: entra con usuario y contraseña y usa la API de administración.
 * La clave del vínculo de WOL no alcanza para administrar; si se cambia la clave de los celulares desde acá,
 * WOL toma la nueva para seguir vinculado ([onLinkChanged]).
 */
@Composable
fun CentralAdminScreen(
    link: CentralLink,
    repo: PcRepository,
    onLinkChanged: (CentralLink) -> Unit,
    onClose: () -> Unit,
    /** Clave de este celular si es administrador de la casa: entra sin usuario ni contraseña. */
    claveMiembro: String? = null,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var actual by remember { mutableStateOf(link) }
    val cliente = remember {
        CentralAdmin({ actual }, repo.loadCentralSession() ?: claveMiembro) { host ->
            if (host != actual.hosts.first()) {
                actual = actual.copy(hosts = listOf(host) + (actual.hosts - host))
                onLinkChanged(actual)
            }
        }
    }
    var ui by remember { mutableStateOf(AdminUi(sesion = cliente.token != null, cargando = true)) }
    var editando by remember { mutableStateOf<AdminEquipo?>(null) }
    var nuevo by remember { mutableStateOf(false) }
    var errorEquipo by remember { mutableStateOf<String?>(null) }
    var aQuitar by remember { mutableStateOf<AdminEquipo?>(null) }
    var cambiandoContrasena by remember { mutableStateOf(false) }
    var errorContrasena by remember { mutableStateOf<String?>(null) }
    var errorEntrar by remember { mutableStateOf<String?>(null) }
    var camaraEditando by remember { mutableStateOf<AdminCamara?>(null) }
    var camaraNueva by remember { mutableStateOf(false) }
    var errorCamara by remember { mutableStateOf<String?>(null) }
    var camaraAQuitar by remember { mutableStateOf<AdminCamara?>(null) }
    /** Cámara encontrada en la red que se está agregando (rellena IP y puerto ONVIF). */
    var camaraEncontrada by remember { mutableStateOf<AdminEncontrada?>(null) }
    var configurandoRouter by remember { mutableStateOf(false) }
    var errorRouter by remember { mutableStateOf<String?>(null) }
    var olvidarRouter by remember { mutableStateOf(false) }
    var aRevocar by remember { mutableStateOf<AdminDispositivo?>(null) }

    BackHandler(onBack = onClose)

    fun aviso(t: String) = scope.launch { snackbar.showSnackbar(t) }

    fun sinSesion(motivo: String?) {
        cliente.token = null
        repo.saveCentralSession(null)
        ui = ui.copy(sesion = false, cargando = false)
        errorEntrar = motivo
    }

    /** Resuelve un resultado: null si hubo que mostrar un error (ya avisado). */
    fun <T> resolver(r: AdminResult<T>): T? = when (r) {
        is AdminResult.Ok -> r.value
        is AdminResult.Error -> { aviso(r.detalle); null }
        AdminResult.SinSesion -> { sinSesion("La sesión venció o la contraseña cambió. Entrá de nuevo."); null }
        AdminResult.Unreachable -> { ui = ui.copy(sinConexion = true, cargando = false); aviso("La Central no responde. ¿Tenés Tailscale prendido?"); null }
    }

    fun cargarRed() = scope.launch {
        ui = when (val r = cliente.red()) {
            is AdminResult.Ok -> ui.copy(red = r.value, errorRed = null)
            is AdminResult.Error -> ui.copy(red = null, errorRed = r.detalle)
            AdminResult.Unreachable -> ui.copy(errorRed = "La Central no responde")
            AdminResult.SinSesion -> ui
        }
    }

    fun cargar() = scope.launch {
        ui = ui.copy(cargando = true)
        val info = resolver(cliente.info()) ?: return@launch
        val equipos = resolver(cliente.equipos()) ?: return@launch
        val usuario = resolver(cliente.usuario())
        val act = (cliente.actualizacion() as? AdminResult.Ok)?.value
        val cams = (cliente.camaras() as? AdminResult.Ok)?.value
        val disp = (cliente.dispositivos() as? AdminResult.Ok)?.value?.let { lista ->
            // Cuál es este celular y cuál es la persona de la sesión, para avisar antes de revocarse a uno mismo.
            val mio = (Central.misDispositivos(actual) as? CentralResult.Ok)?.value?.firstOrNull { it.este }?.id
            val personaSesion = (cliente.personaDeLaSesion() as? AdminResult.Ok)?.value
            CentralAdmin.marcar(lista, mio, personaSesion, conClaveDelCelular = claveMiembro != null && cliente.token == claveMiembro)
        }
        val busq = (cliente.encontradas() as? AdminResult.Ok)?.value
        val rt = (cliente.router() as? AdminResult.Ok)?.value
        ui = ui.copy(
            sesion = true, info = info, equipos = equipos, usuario = usuario, actualizacion = act,
            camaras = cams, dispositivos = disp, busqueda = busq, router = rt, cargando = false, sinConexion = false,
        )
        if (rt?.configurado == true) cargarRed()
    }

    /** Pide una búsqueda y mira cada 2 s hasta que termine (tarda unos 10 s). */
    fun buscarCamaras() = scope.launch {
        resolver(cliente.buscarCamaras()) ?: return@launch
        ui = ui.copy(busqueda = (ui.busqueda ?: AdminBusqueda(true, null, emptyList())).copy(buscando = true))
        repeat(15) {
            kotlinx.coroutines.delay(2_000)
            val b = (cliente.encontradas() as? AdminResult.Ok)?.value ?: return@launch
            ui = ui.copy(busqueda = b)
            if (!b.buscando) {
                aviso(if (b.camaras.isEmpty()) "No encontré cámaras nuevas" else "Encontré ${b.camaras.size} " + if (b.camaras.size == 1) "cámara" else "cámaras")
                return@launch
            }
        }
    }

    fun conActualizacion(r: AdminResult<AdminActualizacion>) { resolver(r)?.let { ui = ui.copy(actualizacion = it) } }

    LaunchedEffect(Unit) {
        if (cliente.token != null) cargar()
        else ui = when (val r = cliente.hayUsuario()) {
            is AdminResult.Ok -> ui.copy(hayUsuario = r.value, cargando = false)
            AdminResult.Unreachable -> ui.copy(sinConexion = true, cargando = false)
            else -> ui.copy(cargando = false)
        }
    }

    fun entrar(usuario: String, contrasena: String, recordar: Boolean) = scope.launch {
        ui = ui.copy(cargando = true)
        when (val r = cliente.entrar(usuario, contrasena, recordar)) {
            is AdminResult.Ok -> {
                errorEntrar = null
                if (recordar) repo.saveCentralSession(r.value.first, r.value.second) else repo.saveCentralSession(null)
                cargar()
            }
            is AdminResult.Error -> { errorEntrar = r.detalle; ui = ui.copy(cargando = false) }
            AdminResult.Unreachable -> { errorEntrar = "La Central no responde. ¿Tenés Tailscale prendido?"; ui = ui.copy(cargando = false) }
            AdminResult.SinSesion -> { errorEntrar = "Usuario o contraseña incorrectos."; ui = ui.copy(cargando = false) }
        }
    }

    fun escanearMonitor() {
        val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(ctx, opts).startScan()
            .addOnSuccessListener { code ->
                val raw = code.rawValue ?: return@addOnSuccessListener
                if (Monitor.parseVinculo(raw) == null) { aviso("Ese código no es del Monitor del sistema"); return@addOnSuccessListener }
                scope.launch {
                    resolver(cliente.agregarDesdeMonitor(raw))?.let { aviso("${it.nombre} quedó guardada en la Central"); cargar() }
                }
            }
            .addOnFailureListener { aviso("No se pudo abrir el escáner") }
    }

    CentralAdminContent(
        ui = ui,
        snackbar = snackbar,
        errorEntrar = errorEntrar,
        onClose = onClose,
        onRefresh = { cargar() },
        onEntrar = ::entrar,
        onAgregar = { errorEquipo = null; nuevo = true },
        onEscanear = ::escanearMonitor,
        onEditar = { errorEquipo = null; editando = it },
        onQuitar = { aQuitar = it },
        onCambiarContrasena = { errorContrasena = null; cambiandoContrasena = true },
        onBuscarActualizacion = { scope.launch { conActualizacion(cliente.buscarActualizacion()) } },
        onInstalarActualizacion = {
            scope.launch {
                conActualizacion(cliente.instalarActualizacion())
                aviso("Actualizando: la Central se reinicia sola en un momento.")
                kotlinx.coroutines.delay(30_000)
                cargar()
            }
        },
        onActualizarSola = { si -> scope.launch { conActualizacion(cliente.actualizarSola(si)) } },
        onAgregarCamara = { errorCamara = null; camaraNueva = true },
        onEditarCamara = { errorCamara = null; camaraEditando = it },
        onQuitarCamara = { camaraAQuitar = it },
        onRevocar = { aRevocar = it },
        onBuscarCamaras = { buscarCamaras() },
        onConfigurarRouter = { errorRouter = null; configurandoRouter = true },
        onOlvidarRouter = { olvidarRouter = true },
        onActualizarRed = { cargarRed() },
        onAgregarEncontrada = { errorCamara = null; camaraEncontrada = it; camaraNueva = true },
        onIgnorarEncontrada = { e ->
            scope.launch { resolver(cliente.ignorarCamara(e.id))?.let { aviso("No la voy a mostrar más"); cargar() } }
        },
        onSalir = {
            scope.launch { cliente.salir(); sinSesion(null) }
        },
    )

    if (nuevo || editando != null) {
        EquipoAdminDialog(
            inicial = editando,
            error = errorEquipo,
            onCancelar = { nuevo = false; editando = null },
            onGuardar = { nombre, mac, ip, puerto ->
                scope.launch {
                    when (val r = cliente.guardar(editando?.id, nombre, mac, ip, puerto)) {
                        is AdminResult.Ok -> { nuevo = false; editando = null; aviso("${r.value.nombre} quedó guardada"); cargar() }
                        is AdminResult.Error -> errorEquipo = r.detalle
                        else -> resolver(r)
                    }
                }
            },
        )
    }

    if (camaraNueva || camaraEditando != null) {
        val hallada = camaraEncontrada
        CamaraDialog(
            inicial = camaraEditando ?: hallada?.let {
                val tipo = it.tipo ?: if (it.descripcion.contains("thingino", ignoreCase = true)) TipoCamara.THINGINO else null
                AdminCamara("", "", it.host, 554, it.puertoOnvif, tipo?.usuario ?: "", false, tipo ?: TipoCamara.THINGINO)
            },
            nueva = camaraEditando == null,
            error = errorCamara,
            onCancelar = { camaraNueva = false; camaraEditando = null; camaraEncontrada = null },
            onGuardar = { nombre, host, usuario, contrasena, rtsp, onvif, tipo ->
                val id = camaraEditando?.id ?: CentralAdmin.idCamara(nombre)
                scope.launch {
                    when (val r = cliente.guardarCamara(id, nombre, host, usuario, contrasena, rtsp, onvif, tipo)) {
                        is AdminResult.Ok -> {
                            camaraNueva = false; camaraEditando = null; camaraEncontrada = null
                            aviso(
                                when (r.value) {
                                    true -> "$nombre quedó guardada: usuario y contraseña comprobados"
                                    false -> "$nombre quedó guardada, pero no contestó: ¿está prendida?"
                                    null -> "$nombre quedó guardada"
                                },
                            )
                            cargar()
                        }
                        is AdminResult.Error -> errorCamara = r.detalle
                        else -> resolver(r)
                    }
                }
            },
        )
    }

    if (configurandoRouter) {
        RouterDialog(
            inicial = ui.router,
            error = errorRouter,
            onCancelar = { configurandoRouter = false },
            onGuardar = { url, usuario, contrasena ->
                errorRouter = null
                scope.launch {
                    when (val r = cliente.configurarRouter(url, usuario, contrasena)) {
                        is AdminResult.Ok -> { configurandoRouter = false; aviso("Router conectado: la Central ya ve los equipos"); ui = ui.copy(router = r.value); cargarRed() }
                        is AdminResult.Error -> errorRouter = r.detalle
                        else -> resolver(r)
                    }
                }
            },
        )
    }

    if (olvidarRouter) {
        AlertDialog(
            onDismissRequest = { olvidarRouter = false },
            title = { Text("¿Desconectar el router?") },
            text = { Text("La Central borra el usuario y la contraseña del router y deja de avisar equipos nuevos.") },
            confirmButton = {
                TextButton(onClick = {
                    olvidarRouter = false
                    scope.launch { resolver(cliente.olvidarRouter())?.let { ui = ui.copy(router = AdminRouter(false), red = null, errorRed = null) } }
                }) { Text("Desconectar") }
            },
            dismissButton = { TextButton(onClick = { olvidarRouter = false }) { Text("Cancelar") } },
        )
    }

    camaraAQuitar?.let { c ->
        AlertDialog(
            onDismissRequest = { camaraAQuitar = null },
            title = { Text("¿Quitar ${c.nombre}?") },
            text = { Text("Los celulares dejan de verla.") },
            confirmButton = {
                TextButton(onClick = {
                    camaraAQuitar = null
                    scope.launch { resolver(cliente.quitarCamara(c.id))?.let { aviso("Se quitó ${c.nombre}"); cargar() } }
                }) { Text("Quitar") }
            },
            dismissButton = { TextButton(onClick = { camaraAQuitar = null }) { Text("Cancelar") } },
        )
    }

    aRevocar?.let { d ->
        ConfirmarRevocar(
            d,
            onRevocar = {
                aRevocar = null
                scope.launch {
                    resolver(cliente.revocar(d.id))?.let {
                        aviso(if (d.unico && d.tieneUsuario) "Revocado: ${d.nombre} se quedó sin dispositivos" else "Revocado")
                        cargar()
                    }
                }
            },
            onSacarPersona = d.persona?.let { id ->
                {
                    aRevocar = null
                    scope.launch {
                        resolver(cliente.sacarPersona(id))?.let {
                            aviso(if (d.deLaSesion) "Sacaste a la persona con la que habías entrado: volvé a entrar con otra" else "${d.nombre} ya no es parte de la casa")
                            cargar()
                        }
                    }
                }
            },
            onCancelar = { aRevocar = null },
        )
    }

    aQuitar?.let { e ->
        AlertDialog(
            onDismissRequest = { aQuitar = null },
            title = { Text("¿Quitar ${e.nombre} de la Central?") },
            text = { Text("No vas a poder encenderla desde afuera hasta que la vuelvas a cargar.") },
            confirmButton = {
                TextButton(onClick = {
                    aQuitar = null
                    scope.launch { resolver(cliente.quitar(e.id))?.let { aviso("Se quitó ${e.nombre}"); cargar() } }
                }) { Text("Quitar") }
            },
            dismissButton = { TextButton(onClick = { aQuitar = null }) { Text("Cancelar") } },
        )
    }


    if (cambiandoContrasena) {
        ContrasenaDialog(
            error = errorContrasena,
            onCancelar = { cambiandoContrasena = false },
            onCambiar = { actualPass, nueva ->
                val usuario = ui.usuario ?: return@ContrasenaDialog
                scope.launch {
                    when (val r = cliente.cambiarContrasena(usuario, nueva, actualPass)) {
                        is AdminResult.Ok -> {
                            // Cambiarla cierra todas las sesiones: se vuelve a entrar con la nueva.
                            val recordar = repo.loadCentralSession() != null
                            (cliente.entrar(usuario, nueva, recordar) as? AdminResult.Ok)?.let {
                                if (recordar) repo.saveCentralSession(it.value.first, it.value.second)
                            }
                            cambiandoContrasena = false
                            aviso("Contraseña cambiada. Se cerraron las sesiones de otros equipos.")
                        }
                        is AdminResult.Error -> errorContrasena = r.detalle
                        else -> { cambiandoContrasena = false; resolver(r) }
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CentralAdminContent(
    ui: AdminUi,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    errorEntrar: String? = null,
    onClose: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onEntrar: (String, String, Boolean) -> Unit = { _, _, _ -> },
    onAgregar: () -> Unit = {},
    onEscanear: () -> Unit = {},
    onEditar: (AdminEquipo) -> Unit = {},
    onQuitar: (AdminEquipo) -> Unit = {},
    onCambiarContrasena: () -> Unit = {},
    onBuscarActualizacion: () -> Unit = {},
    onInstalarActualizacion: () -> Unit = {},
    onActualizarSola: (Boolean) -> Unit = {},
    onAgregarCamara: () -> Unit = {},
    onEditarCamara: (AdminCamara) -> Unit = {},
    onQuitarCamara: (AdminCamara) -> Unit = {},
    onRevocar: (AdminDispositivo) -> Unit = {},
    onBuscarCamaras: () -> Unit = {},
    onConfigurarRouter: () -> Unit = {},
    onOlvidarRouter: () -> Unit = {},
    onActualizarRed: () -> Unit = {},
    onAgregarEncontrada: (AdminEncontrada) -> Unit = {},
    onIgnorarEncontrada: (AdminEncontrada) -> Unit = {},
    onSalir: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = cs.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Central", modifier = Modifier.semantics { heading() })
                        ui.info?.let { Text(it.nombre, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant) }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver") }
                },
                actions = {
                    if (ui.sesion) {
                        IconButton(onClick = onRefresh, enabled = !ui.cargando) { Icon(Icons.Rounded.Refresh, "Actualizar") }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "Más opciones") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text("Cambiar contraseña") },
                                    leadingIcon = { Icon(Icons.Rounded.Password, null) },
                                    onClick = { menu = false; onCambiarContrasena() },
                                )
                                DropdownMenuItem(
                                    text = { Text("Cerrar sesión") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Logout, null) },
                                    onClick = { menu = false; onSalir() },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.background),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (!ui.sesion) EntrarCentral(ui, errorEntrar, onEntrar)
            else LazyColumn(
                Modifier.fillMaxSize().widthIn(max = MaxWidth),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (ui.cargando && ui.info == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                ui.info?.let { info -> item(key = "salud") { Salud(info) } }
                item(key = "t-equipos") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        Text("Equipos", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                        IconButton(onClick = onEscanear) { Icon(Icons.Rounded.QrCodeScanner, "Agregar con el código del Monitor") }
                        FilledTonalButton(onClick = onAgregar) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Agregar")
                        }
                    }
                }
                if (ui.equipos.isEmpty() && !ui.cargando) item {
                    Text(
                        "No hay equipos en la Central. Agregalos a mano o con el código del Monitor de cada PC.",
                        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                    )
                }
                items(ui.equipos, key = { it.id }) { e -> EquipoAdmin(e, { onEditar(e) }, { onQuitar(e) }) }
                ui.camaras?.let { cams ->
                    item(key = "t-camaras") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                            Text("Cámaras", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
                            FilledTonalButton(onClick = onAgregarCamara) {
                                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Agregar")
                            }
                        }
                    }
                    if (cams.isEmpty()) item {
                        Text(
                            "Se cargan una sola vez acá y todos los de la casa las ven en Cámaras.",
                            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
                        )
                    }
                    items(cams, key = { "cam-" + it.id }) { c -> CamaraAdmin(c, { onEditarCamara(c) }, { onQuitarCamara(c) }) }
                    ui.busqueda?.let { b -> item(key = "encontradas") { Encontradas(b, onBuscarCamaras, onAgregarEncontrada, onIgnorarEncontrada) } }
                }
                ui.router?.let { r -> item(key = "red") { RedDeCasa(r, ui.red, ui.errorRed, onConfigurarRouter, onOlvidarRouter, onActualizarRed) } }
                ui.info?.let { info ->
                    item(key = "celular") { EsteCelular(info) }
                    ui.actualizacion?.let { a ->
                        item(key = "actualizacion") { Actualizaciones(a, onBuscarActualizacion, onInstalarActualizacion, onActualizarSola) }
                    }
                    item(key = "vinculos") { Vinculos(ui.dispositivos, onRevocar) }
                    item(key = "accesos") { Accesos(info.accesos) }
                }
                ui.usuario?.let { u ->
                    item(key = "cuenta") {
                        Text(
                            "Sesión de $u", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EntrarCentral(ui: AdminUi, error: String?, onEntrar: (String, String, Boolean) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var usuario by rememberSaveable { mutableStateOf("") }
    var contrasena by remember { mutableStateOf("") }
    var recordar by rememberSaveable { mutableStateOf(true) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).widthIn(max = 440.dp).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(88.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Hub, null, Modifier.size(40.dp), tint = cs.onPrimaryContainer)
        }
        Spacer(Modifier.height(20.dp))
        Text("Administrar la Central", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "Entrá con el usuario y la contraseña que creaste para el panel de la Central.",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        if (ui.sinConexion) {
            Nota(Icons.Rounded.CloudOff, "La Central no responde. Revisá que esté encendida y que tengas Tailscale prendido.", grave = true)
            Spacer(Modifier.height(12.dp))
        } else if (!ui.hayUsuario) {
            Nota(Icons.Rounded.Info, "Todavía no hay usuario. En la Central tocá «Administrar desde otro equipo» y escaneá el código para crearlo.", grave = false)
            Spacer(Modifier.height(12.dp))
        }
        OutlinedTextField(
            usuario, { usuario = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next, autoCorrectEnabled = false),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            contrasena, { contrasena = it }, label = { Text("Contraseña") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        )
        Row(
            Modifier.fillMaxWidth()
                .toggleable(value = recordar, role = Role.Checkbox, onValueChange = { recordar = it })
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(recordar, onCheckedChange = null)
            Text("Recordar en este celular (30 días)")
        }
        error?.let {
            Spacer(Modifier.height(4.dp))
            Nota(Icons.Rounded.ErrorOutline, it, grave = true)
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { onEntrar(usuario, contrasena, recordar); contrasena = "" },
            enabled = !ui.cargando && usuario.isNotBlank() && contrasena.isNotEmpty() && ui.hayUsuario,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            if (ui.cargando) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            else Text("Entrar")
        }
    }
}

@Composable
private fun Nota(icono: ImageVector, texto: String, grave: Boolean) {
    val st = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = if (grave) cs.errorContainer else st.wakingContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Icon(icono, null, tint = if (grave) cs.onErrorContainer else st.waking)
            Spacer(Modifier.width(12.dp))
            Text(texto, style = MaterialTheme.typography.bodyMedium, color = if (grave) cs.onErrorContainer else cs.onSurface)
        }
    }
}

@Composable
private fun Salud(info: AdminInfo) {
    val st = LocalStatusColors.current
    val problemas = info.problemas()
    if (problemas.isEmpty()) {
        Surface(shape = MaterialTheme.shapes.medium, color = st.onlineContainer, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = st.online)
                Spacer(Modifier.width(12.dp))
                Text("Todo en orden: atiende pedidos", style = MaterialTheme.typography.titleSmall, color = st.online)
            }
        }
    } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        problemas.forEach { (grave, texto) -> Nota(if (grave) Icons.Rounded.ErrorOutline else Icons.Rounded.Warning, texto, grave) }
    }
}

@Composable
private fun EquipoAdmin(e: AdminEquipo, onEditar: () -> Unit, onQuitar: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(onClick = onEditar, shape = MaterialTheme.shapes.large, color = cs.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Computer, null, tint = cs.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(e.nombre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.mac, style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant)
                Text(
                    when {
                        e.conMonitor -> "Con Monitor del sistema"
                        e.ip.isNotBlank() -> "Estado por ${e.ip}:${e.puerto}"
                        else -> "Sin chequeo de estado"
                    },
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                )
            }
            IconButton(onClick = onQuitar) { Icon(Icons.Rounded.DeleteOutline, "Quitar ${e.nombre}", tint = cs.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Tarjeta(titulo: String, contenido: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(12.dp))
            contenido()
        }
    }
}

@Composable
private fun Dato(etiqueta: String, valor: String, malo: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(etiqueta, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, modifier = Modifier.width(128.dp))
        Text(valor, style = MaterialTheme.typography.bodyMedium.merge(Tabular), color = if (malo) cs.error else cs.onSurface)
    }
}

private fun fecha(ms: Long) = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(ms))
private fun hora(ms: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

@Composable
private fun EsteCelular(i: AdminInfo) = Tarjeta("Celular de la Central") {
    val ts = i.direcciones.firstOrNull { it.startsWith("100.") }
    val casa = i.direcciones.firstOrNull { !it.startsWith("100.") }
    Dato("Modelo", "${i.nombre} · Android ${i.android}")
    Dato("Versión", i.version)
    Dato("Tailscale", ts ?: "inactivo", ts == null)
    Dato("En casa", casa?.let { "$it · puerto ${i.puerto}" } ?: "sin Wi-Fi", casa == null)
    i.salud.senalWifi?.let { s ->
        Dato("Señal Wi-Fi", "$s dBm · " + when { s >= -60 -> "buena"; s >= -72 -> "regular"; else -> "débil" }, s < -72)
    }
    i.bateria?.let { b ->
        Dato("Batería", "${b.nivel ?: "?"} %" + if (b.enchufada) " · enchufada" else " · SIN CARGADOR", !b.enchufada)
        b.temperatura?.let { Dato("Temperatura", "%.1f °C".format(it), it >= 40) }
        Dato("Salud", b.salud, b.salud != "buena" && b.salud != "desconocida")
    }
    Dato("Activa desde", fecha(i.activaDesde))
    i.salud.encendidoDesde?.let { Dato("Encendido desde", fecha(it)) }
}

@Composable
private fun Actualizaciones(
    a: AdminActualizacion,
    onBuscar: () -> Unit,
    onInstalar: () -> Unit,
    onSola: (Boolean) -> Unit,
) = Tarjeta("Actualizaciones") {
    val cs = MaterialTheme.colorScheme
    var confirmar by remember { mutableStateOf(false) }
    Text(
        if (a.disponible != null) "Versión ${a.actual} · hay una nueva: ${a.disponible}"
        else "Versión ${a.actual} · al día" + (a.ultimaRevision?.let { " (revisado ${fecha(it)})" } ?: ""),
        style = MaterialTheme.typography.bodyMedium,
        color = if (a.disponible != null) cs.primary else cs.onSurface,
    )
    (if (a.enCurso) "Actualizando…" else a.estado)?.let {
        Spacer(Modifier.height(4.dp))
        Text(it, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    }
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = a.automatica, role = Role.Switch, onValueChange = onSola)
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Actualizar sola una vez por día (con Wi-Fi)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = a.automatica, onCheckedChange = null)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onBuscar, enabled = !a.enCurso) { Text("Buscar ahora") }
        if (a.disponible != null && !a.enCurso) Button(onClick = { confirmar = true }) { Text("Actualizar ahora") }
    }
    if (confirmar) {
        AlertDialog(
            onDismissRequest = { confirmar = false },
            title = { Text("¿Actualizar la Central a ${a.disponible}?") },
            text = { Text("Se reinicia sola y deja de atender unos segundos.") },
            confirmButton = { TextButton(onClick = { confirmar = false; onInstalar() }) { Text("Actualizar") } },
            dismissButton = { TextButton(onClick = { confirmar = false }) { Text("Cancelar") } },
        )
    }
}

/**
 * Confirmación para revocar un dispositivo. Si es el último de su persona lo dice: sin usuario, la persona sale de la
 * casa con él; con usuario, queda sin dispositivos y se ofrece sacarla. Si administra, lo advierte de forma explícita
 * (sin dispositivos sigue administrando y cuenta como administradora). [onSacarPersona] null: Central anterior a la
 * 1.7.2, que no dice de quién es.
 */
@Composable
internal fun ConfirmarRevocar(d: AdminDispositivo, onRevocar: () -> Unit, onSacarPersona: (() -> Unit)?, onCancelar: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val que = d.modelo.ifBlank { nombreApp(d.app) }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("¿Revocar $que de ${d.nombre}?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Vinculado ${fecha(d.creado)} · último uso ${fecha(d.ultimo)}",
                    style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant,
                )
                when {
                    d.unico && !d.tieneUsuario -> Advertencia("Es el único dispositivo de ${d.nombre} y no tiene usuario: al revocarlo, ${d.nombre} sale de la casa.")
                    d.unico -> Advertencia("${d.nombre} se queda sin dispositivos. Con su usuario puede volver a entrar; si ya no usa la casa, sacala.")
                    else -> Text("Ese dispositivo deja de llegar a la Central. Con su usuario puede volver a sumarlo.")
                }
                if (d.este) Advertencia("Es este celular: al revocarlo, Umbral deja de entrar a la casa desde acá.")
                if (d.deLaSesion && d.unico && !d.este) {
                    Advertencia("${d.nombre} es la persona con la que entraste a administrar: si la sacás, esta pantalla se cierra y hay que volver a entrar con otra.")
                }
                if (d.unico && d.admin) {
                    Advertencia(
                        if (d.tieneUsuario) "${d.nombre} administra la casa: sin dispositivos sigue administrando y cuenta como administradora aunque nadie la use. Si es un registro viejo, sacala (si es la única que administra, nombrá a otra persona antes)."
                        else "${d.nombre} administra la casa: deja de hacerlo. Si es la única que administra, la Central no lo permite: nombrá a otra persona antes.",
                    )
                }
            }
        },
        // Los tres botones van en una sola columna: con un nombre largo, «Sacar a … de la casa» ocupa dos renglones
        // y «Cancelar», puesto aparte como dismissButton, quedaba encimado (QA del 22/12/2026).
        confirmButton = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                TextButton(onClick = onRevocar, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) {
                    Text(
                        if (d.unico && !d.tieneUsuario) "Revocar y sacar a ${d.nombre}" else if (d.unico) "Revocar sólo el dispositivo" else "Revocar",
                        textAlign = TextAlign.End,
                    )
                }
                if (d.unico && d.tieneUsuario && onSacarPersona != null) {
                    TextButton(onClick = onSacarPersona, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) {
                        Text("Sacar a ${d.nombre} de la casa", textAlign = TextAlign.End)
                    }
                }
                TextButton(onClick = onCancelar) { Text("Cancelar") }
            }
        },
    )
}

/** Un aviso que no se puede pasar por alto (fondo de error). */
@Composable
internal fun Advertencia(texto: String) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
        Text(texto, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Vinculos(
    dispositivos: List<AdminDispositivo>?,
    onRevocar: (AdminDispositivo) -> Unit,
) = Tarjeta("Celulares vinculados") {
    val cs = MaterialTheme.colorScheme
    if (dispositivos != null) {
        Text(
            "El primer celular se une solo con Tailscale; los demás, con una invitación desde Umbral. Desde acá podés " +
                "revocar cualquiera; si es el último de una persona, te lo avisa.",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        if (dispositivos.isEmpty()) Text("Ninguno vinculado solo todavía.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        dispositivos.forEach { d ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (d.app == "camaras") Icons.Rounded.Videocam else Icons.Rounded.PowerSettingsNew, null, tint = cs.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "${d.nombre} · ${d.modelo.ifBlank { nombreApp(d.app) }}" + (if (d.admin) " · administra" else "") + if (d.este) " · este celular" else "",
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        (if (d.este) "Este celular · " else "") + "Vinculado ${fecha(d.creado)} · último uso ${fecha(d.ultimo)}" + if (d.unico) " · su único dispositivo" else "",
                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { onRevocar(d) }, colors = ButtonDefaults.textButtonColors(contentColor = cs.error)) { Text("Revocar") }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
    // Desde la Central 1.7 el código QR ya no vincula celulares: se entra sólo con una invitación.
    Text(
        "Para sumar a alguien, usá «Invitar a alguien» en la pestaña Casa.",
        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
    )
}

@Composable
private fun Accesos(accesos: List<AdminAcceso>) = Tarjeta("Últimos accesos") {
    val cs = MaterialTheme.colorScheme
    if (accesos.isEmpty()) Text("Todavía nadie se conectó.", color = cs.onSurfaceVariant)
    accesos.take(12).forEachIndexed { i, a ->
        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 6.dp), color = cs.outlineVariant)
        Row(verticalAlignment = Alignment.Top) {
            Text(hora(a.hora), style = MaterialTheme.typography.bodySmall.merge(Tabular), modifier = Modifier.width(52.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "${if (a.panel) "Administración" else "Celular"} · ${a.metodo} ${a.ruta.removePrefix("/api/v1")}",
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text("${if (a.tailscale) "Tailscale" else "en casa"} · ${a.ip}", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

private fun nombreApp(app: String) = when (app) { "wol" -> "Umbral"; "camaras" -> "Cámaras (app vieja)"; else -> app }

/** IPv4 privada (10/8, 172.16/12, 192.168/16), como valida la Central: las cámaras sólo pueden estar en casa. */
fun ipDeCasa(ip: String): Boolean {
    val p = ip.trim().split('.')
    if (p.size != 4) return false
    val n = p.map { it.toIntOrNull() ?: return false }
    if (n.any { it !in 0..255 }) return false
    return n[0] == 10 || (n[0] == 172 && n[1] in 16..31) || (n[0] == 192 && n[1] == 168)
}

@Composable
private fun CamaraAdmin(c: AdminCamara, onEditar: () -> Unit, onQuitar: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(onClick = onEditar, shape = MaterialTheme.shapes.large, color = cs.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Videocam, null, tint = cs.onSurfaceVariant)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(c.nombre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${c.tipo.nombre} · ${c.host} · RTSP ${c.puertoRtsp}", style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant)
                Text(
                    if (c.usuario.isBlank()) "Sin usuario" else "Usuario ${c.usuario}" + if (c.tieneContrasena) " · con contraseña" else " · sin contraseña",
                    style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                )
            }
            IconButton(onClick = onQuitar) { Icon(Icons.Rounded.DeleteOutline, "Quitar ${c.nombre}", tint = cs.onSurfaceVariant) }
        }
    }
}

/** Router de casa, sólo lectura: qué equipos están conectados. */
@Composable
private fun RedDeCasa(
    r: AdminRouter,
    red: List<AdminEquipoRed>?,
    error: String?,
    onConfigurar: () -> Unit,
    onOlvidar: () -> Unit,
    onActualizar: () -> Unit,
) = Tarjeta("Red de casa") {
    val cs = MaterialTheme.colorScheme
    var todos by remember { mutableStateOf(false) }
    if (!r.configurado) {
        Text(
            "Conectá el router para ver qué equipos están en el Wi-Fi y recibir un aviso cuando aparezca uno nuevo. " +
                "La Central sólo lee: no puede cambiar nada del router.",
            style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
        )
        FilledTonalButton(onClick = onConfigurar, modifier = Modifier.heightIn(min = 48.dp)) { Text("Conectar el router") }
        return@Tarjeta
    }
    when {
        error != null -> Nota(Icons.Rounded.ErrorOutline, error, grave = true)
        red == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> {
            val activos = red.filter { it.activo }
            Text(
                "${activos.size} conectados ahora · ${red.size} conocidos por el router",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
            (if (todos) red else activos).forEach { e ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (e.interfaz.contains("wifi", ignoreCase = true) || e.interfaz.contains("802", ignoreCase = true)) Icons.Rounded.Wifi else Icons.Rounded.SettingsEthernet,
                        contentDescription = if (e.interfaz.isBlank()) null else e.interfaz,
                        tint = if (e.activo) cs.primary else cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(e.nombre, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(e.ip, e.mac).filter { it.isNotBlank() }.joinToString(" · ") + if (e.activo) "" else " · desconectado",
                            style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
            if (red.size > activos.size) {
                TextButton(onClick = { todos = !todos }) { Text(if (todos) "Ver sólo los conectados" else "Ver también los desconectados") }
            }
        }
    }
    Text("${r.usuario} en ${r.url}", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onActualizar) { Text("Actualizar") }
        TextButton(onClick = onConfigurar) { Text("Cambiar") }
        TextButton(onClick = onOlvidar) { Text("Desconectar") }
    }
}

@Composable
private fun RouterDialog(
    inicial: AdminRouter?,
    error: String?,
    onCancelar: () -> Unit,
    onGuardar: (url: String, usuario: String, contrasena: String) -> Unit,
) {
    val yaEsta = inicial?.configurado == true
    var url by remember { mutableStateOf(if (yaEsta) inicial!!.url.removePrefix("https://") else "192.168.0.1") }
    var usuario by remember { mutableStateOf(if (yaEsta) inicial!!.usuario else "admin") }
    var contrasena by remember { mutableStateOf("") }
    var probando by remember { mutableStateOf(false) }
    LaunchedEffect(error) { probando = false }
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("Router de casa") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Los datos con los que entrás a la página del router. Quedan guardados sólo en la Central y nunca vuelven a los celulares.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    url, { url = it.trim() }, label = { Text("Dirección") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                OutlinedTextField(
                    usuario, { usuario = it.take(64) }, label = { Text("Usuario") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
                )
                OutlinedTextField(
                    contrasena, { contrasena = it.take(128) }, label = { Text("Contraseña") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = { if (yaEsta && inicial!!.tieneContrasena) Text("Vacía = no cambiarla") },
                )
                if (probando) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !probando && url.isNotBlank() && usuario.isNotBlank() && (contrasena.isNotEmpty() || (yaEsta && inicial!!.tieneContrasena)),
                onClick = { probando = true; onGuardar(url, usuario.trim(), contrasena) },
            ) { Text("Probar y guardar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

/** Cámaras que la Central encontró sola en la red: se agregan con su usuario y contraseña, o se ignoran. */
@Composable
private fun Encontradas(
    b: AdminBusqueda,
    onBuscar: () -> Unit,
    onAgregar: (AdminEncontrada) -> Unit,
    onIgnorar: (AdminEncontrada) -> Unit,
) = Tarjeta("Encontradas en la red") {
    val cs = MaterialTheme.colorScheme
    Text(
        when {
            b.buscando -> "Buscando cámaras en el Wi-Fi de casa…"
            b.camaras.isNotEmpty() -> "Están en tu red pero todavía nadie las ve. Agregalas con su usuario y contraseña."
            b.ultimaBusqueda != null -> "No hay cámaras nuevas. Última búsqueda: ${fecha(b.ultimaBusqueda)}. Busca sola una vez por día."
            else -> "La Central busca cámaras una vez por día. También podés buscar ahora."
        },
        style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
    )
    if (b.buscando) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
    b.camaras.forEach { e ->
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Videocam, null, tint = cs.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.descripcion, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(e.host, style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant)
            }
            TextButton(onClick = { onIgnorar(e) }) { Text("Ignorar") }
            FilledTonalButton(onClick = { onAgregar(e) }) { Text("Agregar") }
        }
    }
    OutlinedButton(onClick = onBuscar, enabled = !b.buscando, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(Icons.Rounded.Search, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Buscar ahora")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CamaraDialog(
    inicial: AdminCamara?,
    nueva: Boolean = inicial == null,
    error: String?,
    onCancelar: () -> Unit,
    onGuardar: (nombre: String, host: String, usuario: String, contrasena: String, rtsp: Int, onvif: Int, tipo: TipoCamara) -> Unit,
) {
    var tipo by remember { mutableStateOf(inicial?.tipo ?: TipoCamara.THINGINO) }
    var nombre by remember { mutableStateOf(inicial?.nombre ?: "") }
    var host by remember { mutableStateOf(inicial?.host ?: "") }
    var usuario by remember { mutableStateOf(inicial?.usuario ?: "") }
    var contrasena by remember { mutableStateOf("") }
    var rtsp by remember { mutableStateOf((inicial?.puertoRtsp ?: 554).toString()) }
    var onvif by remember { mutableStateOf((inicial?.puertoOnvif ?: 80).toString()) }
    val ipOk = ipDeCasa(host)
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(if (nueva) "Nueva cámara" else "Editar ${inicial?.nombre}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(nombre, { nombre = it.take(60) }, label = { Text("Nombre") }, singleLine = true)
                Text("Marca", style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    TipoCamara.entries.forEachIndexed { i, t ->
                        SegmentedButton(
                            selected = tipo == t,
                            onClick = {
                                // El usuario por defecto sigue a la marca mientras no se haya escrito otro.
                                if (usuario.isBlank() || usuario == tipo.usuario) usuario = t.usuario
                                tipo = t
                            },
                            shape = SegmentedButtonDefaults.itemShape(i, TipoCamara.entries.size),
                        ) { Text(t.nombre) }
                    }
                }
                OutlinedTextField(
                    host, { host = it }, label = { Text("IP en casa") }, singleLine = true, isError = host.isNotBlank() && !ipOk,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), supportingText = { Text("Por ejemplo 192.168.0.70") },
                )
                OutlinedTextField(
                    usuario, { usuario = it.take(64) }, label = { Text("Usuario de la cámara") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false),
                )
                OutlinedTextField(
                    contrasena, { contrasena = it.take(128) }, label = { Text("Contraseña de la cámara") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = { Text(if (inicial?.tieneContrasena == true) "Vacía = no cambiarla" else "Se guarda en la Central") },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        rtsp, { rtsp = it.filter(Char::isDigit).take(5) }, label = { Text("RTSP") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        onvif, { onvif = it.filter(Char::isDigit).take(5) }, label = { Text("ONVIF") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f),
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(enabled = nombre.isNotBlank() && ipOk, onClick = {
                onGuardar(
                    nombre.trim(), host.trim(), usuario.trim(), contrasena,
                    rtsp.toIntOrNull()?.takeIf { it in 1..65535 } ?: 554, onvif.toIntOrNull()?.takeIf { it in 1..65535 } ?: 80, tipo,
                )
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

@Composable
private fun EquipoAdminDialog(
    inicial: AdminEquipo?,
    error: String?,
    onCancelar: () -> Unit,
    onGuardar: (String, String, String, Int) -> Unit,
) {
    var nombre by remember { mutableStateOf(inicial?.nombre ?: "") }
    var mac by remember { mutableStateOf(inicial?.mac ?: "") }
    var ip by remember { mutableStateOf(inicial?.ip ?: "") }
    var puerto by remember { mutableStateOf((inicial?.puerto ?: 3389).toString()) }
    val macOk = WakeOnLan.isValidMac(mac)
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(if (inicial == null) "Nuevo equipo en la Central" else "Editar ${inicial.nombre}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre") }, singleLine = true)
                OutlinedTextField(
                    mac, { mac = it }, label = { Text("MAC") }, singleLine = true, isError = mac.isNotBlank() && !macOk,
                    supportingText = { Text("En la PC: ipconfig /all › Dirección física") },
                )
                OutlinedTextField(
                    ip, { ip = it }, label = { Text("IP en casa (opcional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
                if (inicial?.conMonitor != true) {
                    OutlinedTextField(
                        puerto, { puerto = it.filter(Char::isDigit).take(5) }, label = { Text("Puerto para ver si está prendida") },
                        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                } else {
                    Text("Con Monitor del sistema: el estado sale de ahí.", style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(enabled = nombre.isNotBlank() && macOk, onClick = {
                onGuardar(nombre.trim(), WakeOnLan.normalizeMac(mac), ip.trim(), puerto.toIntOrNull()?.takeIf { it in 1..65535 } ?: 3389)
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}

@Composable
private fun ContrasenaDialog(error: String?, onCancelar: () -> Unit, onCambiar: (String, String) -> Unit) {
    var actual by remember { mutableStateOf("") }
    var nueva by remember { mutableStateOf("") }
    var repetir by remember { mutableStateOf("") }
    val pw = PasswordVisualTransformation()
    val kb = KeyboardOptions(keyboardType = KeyboardType.Password)
    val distintas = repetir.isNotEmpty() && repetir != nueva
    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("Cambiar contraseña") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(actual, { actual = it }, label = { Text("Contraseña actual") }, singleLine = true, visualTransformation = pw, keyboardOptions = kb)
                OutlinedTextField(
                    nueva, { nueva = it }, label = { Text("Contraseña nueva") }, singleLine = true, visualTransformation = pw, keyboardOptions = kb,
                    supportingText = { Text("Al menos 10 caracteres") },
                )
                OutlinedTextField(
                    repetir, { repetir = it }, label = { Text("Repetila") }, singleLine = true, visualTransformation = pw, keyboardOptions = kb,
                    isError = distintas, supportingText = { if (distintas) Text("No coinciden") },
                )
                Text("Se cierran las sesiones de otros equipos.", style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = actual.isNotEmpty() && nueva.length >= 10 && nueva == repetir, onClick = { onCambiar(actual, nueva) }) { Text("Cambiar") }
        },
        dismissButton = { TextButton(onClick = onCancelar) { Text("Cancelar") } },
    )
}
