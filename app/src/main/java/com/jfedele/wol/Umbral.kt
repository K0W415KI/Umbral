package com.jfedele.wol

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.jfedele.camaras.AccesoCentral
import com.jfedele.camaras.CamarasJson
import com.jfedele.camaras.CamarasPantalla
import com.jfedele.camaras.FuenteCamaras
import com.jfedele.camaras.ResultadoCamaras

/**
 * Lo que comparten las pestañas mientras la app está abierta: el vínculo con la Central (uno solo para todo),
 * si este celular administra la casa y lo que se hace una sola vez por apertura.
 */
class EstadoUmbral(central: CentralLink?) {
    val central = mutableStateOf(central)
    val administrar = mutableStateOf(false)
    val update = mutableStateOf<UpdateUi?>(null)
    var soyAdmin by mutableStateOf(false)
    /** Lo que este celular puede ver y usar según la Central (sin pestañas de lo que no tiene permiso). */
    var permisos by mutableStateOf(PermisosCasa.TODOS)
    var revisoActualizacion = false
    var buscoCentral = false
    /** Vínculo recién conseguido con una invitación o con usuario y contraseña: Equipos lo toma y suma las PC. */
    var vinculoNuevo by mutableStateOf<CentralLink?>(null)
}

enum class Pestana(val titulo: String, val icono: ImageVector, val iconoElegido: ImageVector) {
    EQUIPOS("Equipos", Icons.Outlined.Computer, Icons.Filled.Computer),
    CAMARAS("Cámaras", Icons.Outlined.Videocam, Icons.Filled.Videocam),
    CASA("Casa", Icons.Outlined.Home, Icons.Filled.Home),
}

/** Las pestañas que se ven con estos permisos: Casa siempre. */
fun pestanasVisibles(p: PermisosCasa): List<Pestana> = Pestana.entries.filter {
    when (it) {
        Pestana.EQUIPOS -> p.veEquipos
        Pestana.CAMARAS -> p.veCamaras
        Pestana.CASA -> true
    }
}

/** Las cámaras salen de la Central con la clave de miembro de este celular. */
class FuenteCentral(private val link: CentralLink) : FuenteCamaras {
    override val acceso = AccesoCentral(
        hosts = link.hosts.sortedBy { if (BuscarCentral.esTailscale(it)) 0 else 1 },
        puerto = link.port,
        pasarela = link.pasarela,
        clave = link.key,
    )

    override suspend fun camaras(): ResultadoCamaras = when (val r = Central.camaras(link)) {
        is CentralResult.Ok -> CamarasJson.leer(r.value)?.let { ResultadoCamaras.Lista(it) }
            ?: ResultadoCamaras.Problema("Este celular todavía no es miembro de la casa: abrí la app en el Wi-Fi de casa con Tailscale.")
        CentralResult.Unreachable -> ResultadoCamaras.Problema("La Central no responde")
        CentralResult.Unauthorized -> ResultadoCamaras.Problema("La Central ya no reconoce este celular")
        CentralResult.Bloqueada -> ResultadoCamaras.Problema("Desbloqueá Umbral con la huella para seguir.")
        is CentralResult.Rejected -> ResultadoCamaras.Problema(r.detail.ifBlank { "La Central no deja ver las cámaras" })
    }
}

private object SinCentral : FuenteCamaras {
    override val acceso: AccesoCentral? = null
    override suspend fun camaras() =
        ResultadoCamaras.Problema("Las cámaras se dan de alta en la Central. Cuando este celular se vincule con ella, aparecen acá.")
}

/** La app: equipos, cámaras y la casa, con un solo vínculo a la Central. */
@Composable
fun UmbralApp(repo: PcRepository, incomingLink: String? = null, onLinkHandled: () -> Unit = {}) {
    val ctx = LocalContext.current
    val estado = remember { EstadoUmbral(repo.loadCentral()) }
    var pestana by rememberSaveable { mutableStateOf(Pestana.EQUIPOS) }
    val central by estado.central

    // Una invitación (umbral://unirse) abre su propia pantalla; un QR de la Central o del Monitor, Equipos.
    var invitacion by rememberSaveable { mutableStateOf<String?>(null) }
    val esInvitacion = CuentaCasa.parseInvitacion(incomingLink) != null
    // Con forma de invitación pero sin ninguna dirección de casa o de Tailscale: no se abre (m9).
    val invitacionRechazada = !esInvitacion && CuentaCasa.pareceInvitacion(incomingLink)
    LaunchedEffect(incomingLink) {
        when {
            incomingLink == null -> Unit
            esInvitacion -> { invitacion = incomingLink; onLinkHandled() }
            invitacionRechazada -> {
                android.widget.Toast.makeText(
                    ctx, "Ese enlace de invitación no es de una Central de casa: no se abrió.", android.widget.Toast.LENGTH_LONG,
                ).show()
                onLinkHandled()
            }
            else -> pestana = Pestana.EQUIPOS
        }
    }
    val enlaceEquipos = incomingLink.takeIf { !esInvitacion && !invitacionRechazada }

    // Al volver a la app: si está en un Wi-Fi (para probar primero la red de casa) y quién es en el grupo.
    // Si el vínculo es con la clave del QR (no es de un miembro), pide su propia clave por Tailscale.
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(central?.key, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            Central.enWifi = WakeOnLan.currentBroadcast(ctx) != null
            val link = central ?: return@repeatOnLifecycle
            when (val r = Central.grupo(link)) {
                is CentralResult.Ok -> {
                    estado.soyAdmin = r.value.administro && r.value.yo != null
                    repo.marcarSinUsuario(r.value.yo != null && !r.value.tieneUsuario)
                    estado.permisos = r.value.permisos
                    // Vínculos anteriores a la Central 1.7: piden su clave de avisos (una Central vieja contesta 404).
                    var actual = link
                    if (link.claveAvisos == null && r.value.yo != null) {
                        (Central.pedirClaveAvisos(link) as? CentralResult.Ok)?.let { ok ->
                            actual = link.copy(claveAvisos = ok.value)
                            estado.central.value = actual
                            repo.saveCentral(actual)
                        }
                    }
                    Avisos.revisar(ctx, actual, r.value.yo)
                }
                is CentralResult.Rejected -> if (r.code == 403) hacerseMiembro(link)?.let { nuevo ->
                    estado.central.value = nuevo
                    repo.saveCentral(nuevo)
                }
                else -> Unit
            }
        }
    }

    // Una vez, con la Central vinculada: pedir permiso para los avisos (Android 13+).
    val pedirAvisos = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(central != null) {
        if (central == null || Avisos.puedeNotificar(ctx) || android.os.Build.VERSION.SDK_INT < 33) return@LaunchedEffect
        val prefs = ctx.getSharedPreferences("avisos", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean("permisoPedido", false)) return@LaunchedEffect
        prefs.edit().putBoolean("permisoPedido", true).apply()
        Avisos.crearCanales(ctx)
        pedirAvisos.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    CuentaCasa.parseInvitacion(invitacion)?.let { inv ->
        UnirsePantalla(
            inv, central,
            onListo = { link ->
                invitacion = null
                estado.central.value = link
                repo.saveCentral(link)
                estado.vinculoNuevo = link
                pestana = Pestana.EQUIPOS
            },
            onCancelar = { invitacion = null },
        )
        return
    }

    if (estado.administrar.value && central != null) {
        // La administración ocupa toda la pantalla (tiene su propia barra y vuelve con «atrás»).
        WolApp(repo, estado, enlaceEquipos, onLinkHandled)
        return
    }

    // Sin permiso para equipos o cámaras, esas pestañas no se muestran (Casa siempre está).
    val pestanas = pestanasVisibles(estado.permisos)
    if (pestana !in pestanas) pestana = Pestana.CASA

    // Con una cámara en pantalla completa la barra de pestañas se esconde (el módulo avisa al entrar y al salir).
    var pantallaCompleta by remember { mutableStateOf(false) }
    if (pestana != Pestana.CAMARAS) pantallaCompleta = false

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (!pantallaCompleta) NavigationBar {
                pestanas.forEach { p ->
                    NavigationBarItem(
                        selected = pestana == p,
                        onClick = { pestana = p },
                        icon = { Icon(if (pestana == p) p.iconoElegido else p.icono, contentDescription = null) },
                        label = { Text(p.titulo) },
                    )
                }
            }
        },
    ) { padding ->
        val m = Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)
        when (pestana) {
            Pestana.EQUIPOS -> WolApp(repo, estado, enlaceEquipos, onLinkHandled, modifier = m)
            Pestana.CAMARAS -> {
                val fuente = remember(central) { central?.let { FuenteCentral(it) } ?: SinCentral }
                // El módulo no pone márgenes propios (su barra usa WindowInsets(0)): el de la barra de estado va acá.
                // En pantalla completa Android esconde la barra y este margen queda en cero solo.
                CamarasPantalla(
                    fuente,
                    modifier = m.windowInsetsPadding(WindowInsets.statusBars),
                    onPantallaCompleta = { pantallaCompleta = it },
                )
            }
            Pestana.CASA -> CasaPantalla(
                central,
                onAdministrar = { estado.administrar.value = true },
                onVinculado = { link ->
                    estado.central.value = link
                    repo.saveCentral(link)
                    estado.vinculoNuevo = link
                    pestana = Pestana.EQUIPOS
                },
                onDesvinculado = {
                    estado.central.value = null
                    repo.saveCentral(null)
                    estado.permisos = PermisosCasa.TODOS
                    estado.soyAdmin = false
                },
                modifier = m,
            )
        }
    }
}

/**
 * Pasa de la clave del QR (compartida, no es de nadie) a una clave propia de miembro, pidiéndola por Tailscale.
 * Null si no se pudo (Tailscale apagado, Central vieja): se sigue con la clave de antes.
 */
private suspend fun hacerseMiembro(link: CentralLink): CentralLink? {
    for (host in link.hosts.filter { BuscarCentral.esTailscale(it) }) {
        val r = BuscarCentral.vincular(host, link.port)
        if (r is ResultadoVinculo.Ok) {
            val nuevo = r.link
            return link.copy(key = nuevo.key, pasarela = nuevo.pasarela, hosts = (nuevo.hosts + link.hosts).distinct(), claveAvisos = nuevo.claveAvisos)
        }
        if (r == ResultadoVinculo.CentralVieja || r == ResultadoVinculo.NecesitaInvitacion) return null
    }
    return null
}
