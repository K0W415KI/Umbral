package com.jfedele.wol

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.jfedele.wol.ui.WolTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    /** Enlace `wolmon://vincular?...` que abrió la app (la cámara del celular reconoce el QR del Monitor). */
    private var incoming by mutableStateOf<String?>(null)

    /** Con la huella pedida y sin identificarse todavía: no se muestra nada de la casa (ver [Bloqueo]). */
    private var bloqueada by mutableStateOf(false)
    private var motivo by mutableStateOf<String?>(null)

    /** La llave del Keystore ya no existe (se sacó el bloqueo de pantalla): hay que volver a entrar con la contraseña. */
    private var llavePerdida by mutableStateOf(false)

    /** PIN del celular, cuando la huella no liberó la llave (un rostro «débil» en Android 9 y 10). */
    private val pedirPin = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) abrir(conPin = true) else motivo = "No se pudo confirmar que sos vos."
    }

    /** La clave completa, vista sin pedir identificarse (ver [PcRepository.estadoClave]). */
    private fun estadoClave(): EstadoClave = PcRepository(this).estadoClave(Bloqueo.dispositivoSeguro(this))

    /**
     * Hay algo que proteger: la clave completa está protegida y sin desbloquear (o se perdió), o este celular está en
     * una casa, la persona no apagó el bloqueo y tiene con qué identificarse.
     */
    private fun hayQueBloquear(estado: EstadoClave = estadoClave()): Boolean = when (estado) {
        EstadoClave.BLOQUEADA, EstadoClave.PERDIDA -> true
        EstadoClave.SIN_VINCULO -> false
        EstadoClave.LISTA -> Bloqueo.activo(this) && Bloqueo.disponible(this)
    }

    /** La llave ya no existe: se ofrece entrar de nuevo con el usuario, sin pedir una huella que no puede servir. */
    private fun marcarLlavePerdida() {
        llavePerdida = true
        motivo = if (PcRepository(this).sinUsuario()) {
            "La clave de Umbral en este celular ya no se puede leer (se sacó el bloqueo de pantalla o se restauró un respaldo). " +
                "Todavía no habías creado tu usuario: pedile una invitación nueva a un administrador de la casa."
        } else {
            "La clave de Umbral en este celular ya no se puede leer (se sacó el bloqueo de pantalla o se restauró un respaldo). " +
                "Volvé a entrar con tu usuario y contraseña."
        }
    }

    private fun cambiarBloqueo(si: Boolean) {
        bloqueada = si
        desbloqueadaEnEsteProceso = !si
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) incoming = intent?.dataString
        // El «bloqueada» guardado sólo vale si el proceso es el mismo (rotar la pantalla): si Android lo mató en segundo
        // plano, la clave ya no está en memoria y hay que volver a identificarse.
        val estado = estadoClave()
        val seguir = savedInstanceState?.getBoolean("bloqueada") == false && desbloqueadaEnEsteProceso && estado != EstadoClave.PERDIDA
        cambiarBloqueo(if (seguir) false else hayQueBloquear(estado))
        if (estado == EstadoClave.PERDIDA) marcarLlavePerdida()
        // Una clave que quedó en claro (versión anterior) o con otra llave se vuelve a guardar como corresponde.
        if (!bloqueada) PcRepository(this).reproteger()
        Presencia.programar(this)
        setContent {
            WolTheme {
                // Mientras está bloqueada, tampoco se ve en la lista de apps recientes.
                LaunchedEffect(bloqueada) {
                    if (bloqueada) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                if (bloqueada) {
                    PantallaBloqueo(
                        PcRepository(this).loadCentral()?.name, motivo, onDesbloquear = ::desbloquear,
                        onVolverAEntrar = if (llavePerdida) ::volverAEntrar else null,
                    )
                } else {
                    CompositionLocalProvider(LocalPedirHuella provides ::conHuella) {
                        UmbralApp(PcRepository(this), incomingLink = incoming, onLinkHandled = { incoming = null })
                    }
                }
            }
        }
    }

    private fun desbloquear() {
        Bloqueo.pedir(this, "Desbloquear Umbral", null, onOk = { abrir(conPin = false) }, onNo = { motivo = it })
    }

    /** Después de identificarse: lee la clave completa del cofre y muestra la app. */
    private fun abrir(conPin: Boolean) {
        val repo = PcRepository(this)
        try {
            repo.desbloquear()
            repo.reproteger()
            cambiarBloqueo(false)
            motivo = null
        } catch (e: NecesitaIdentificarse) {
            // La identificación no liberó la llave: con el PIN del celular sí. Si ya fue con PIN, no insistir.
            val intento = if (conPin) null else Bloqueo.intentoPin(this, "Desbloquear Umbral")
            if (intento != null) pedirPin.launch(intento) else motivo = "No se pudo leer la clave de este celular. Probá de nuevo."
        } catch (e: LlavePerdida) {
            marcarLlavePerdida()
        } catch (e: Exception) {
            motivo = "No se pudo leer la clave de este celular: ${e.message}"
        }
    }

    /** Sin la llave no hay clave: se olvida el vínculo y se entra de nuevo con usuario y contraseña desde Casa. */
    private fun volverAEntrar() {
        PcRepository(this).olvidarClavePerdida()
        llavePerdida = false
        motivo = null
        cambiarBloqueo(false)
    }

    /** Acción de administración: siempre con huella, aunque el bloqueo al abrir esté apagado. */
    private fun conHuella(motivo: String, accion: () -> Unit) {
        if (!Bloqueo.disponible(this)) return accion()
        Bloqueo.pedir(this, motivo, "Confirmá que sos vos", onOk = accion)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("bloqueada", bloqueada)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) enSegundoPlanoDesde = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        val estado = estadoClave()
        if (Bloqueo.vencido(enSegundoPlanoDesde, System.currentTimeMillis()) && hayQueBloquear(estado)) {
            cambiarBloqueo(true)
            PcRepository(this).olvidarDeMemoria()
        }
        // Bloqueada, y mientras tanto se sacó el bloqueo de pantalla: la huella ya no puede servir.
        if (bloqueada && !llavePerdida && estadoClave() == EstadoClave.PERDIDA) marcarLlavePerdida()
        enSegundoPlanoDesde = 0L
    }

    companion object {
        /** Se desbloqueó en este proceso: si Android lo mata, vuelve a false y hay que identificarse de nuevo. */
        @Volatile private var desbloqueadaEnEsteProceso = false

        /**
         * Desde cuándo está en segundo plano. Es del proceso y no de la Activity: si Android destruye la Activity sin
         * matar el proceso («No conservar actividades», poca memoria), la nueva tiene que saber cuánto pasó.
         */
        @Volatile private var enSegundoPlanoDesde = 0L
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let { incoming = it }
    }
}

enum class Phase { UNKNOWN, CHECKING, ONLINE, OFFLINE, SENDING, WAKING, SENT, ERROR }

enum class MonitorIssue { KEY, UNREACHABLE }

/** @param estado Última respuesta del Monitor del sistema (null si la PC no tiene vínculo o no respondió). */
data class PcUi(
    val phase: Phase = Phase.UNKNOWN,
    val since: Long = 0L,
    val estado: Estado? = null,
    val monitorIssue: MonitorIssue? = null,
)

data class EditorTarget(val pc: Pc, val isNew: Boolean)

/** Contenedor con estado: lógica de red y persistencia. La UI vive en [WolScreen]. */
@Composable
fun WolApp(
    repo: PcRepository,
    estado: EstadoUmbral,
    incomingLink: String? = null,
    onLinkHandled: () -> Unit = {},
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    var pcs by remember { mutableStateOf(repo.load()) }
    var central by estado.central
    var adminCentral by estado.administrar
    val ui = remember { mutableStateMapOf<String, PcUi>() }
    val jobs = remember { mutableMapOf<String, Job>() }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }
    var discovering by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    var onWifi by remember { mutableStateOf(WakeOnLan.currentBroadcast(ctx) != null) }
    var update by estado.update

    fun persist(list: List<Pc>) { pcs = list; repo.save(list) }
    fun toast(msg: String) = scope.launch { snackbar.showSnackbar(msg, withDismissAction = false) }

    /** La Central respondió desde [host]: se prueba primero la próxima vez. */
    fun rememberCentralHost(link: CentralLink, host: String) {
        if (host == link.hosts.first()) return
        val moved = link.copy(hosts = listOf(host) + (link.hosts - host))
        central = moved
        repo.saveCentral(moved)
    }

    /** Estado según la Central (para cuando no se llega directo a la PC). Null si la Central no sirvió. */
    suspend fun probeViaCentral(pc: Pc): PcUi? {
        val link = central ?: return null
        val id = pc.centralId ?: return null
        return when (val r = Central.detail(link, id)) {
            is CentralResult.Ok -> {
                rememberCentralHost(link, r.host)
                val d = r.value
                when (d.on) {
                    true -> PcUi(Phase.ONLINE, estado = d.estado, monitorIssue = if (d.keyIssue) MonitorIssue.KEY else null)
                    false -> PcUi(Phase.OFFLINE)
                    null -> null
                }
            }
            else -> null
        }
    }

    /** Directo: Monitor (si está vinculado) y, si no responde, el puerto TCP. Guarda primero la IP que respondió. */
    suspend fun probeDirect(pc: Pc): PcUi {
        val link = pc.monitor
        var issue: MonitorIssue? = null
        if (link != null) {
            when (val r = Monitor.fetch(link)) {
                is MonitorResult.Ok -> {
                    if (r.host != link.hosts.first()) {
                        val moved = link.copy(hosts = listOf(r.host) + (link.hosts - r.host))
                        persist(pcs.map { if (it.id == pc.id) it.copy(monitor = moved) else it })
                    }
                    return PcUi(Phase.ONLINE, estado = r.estado)
                }
                MonitorResult.Unauthorized -> return PcUi(Phase.ONLINE, monitorIssue = MonitorIssue.KEY)
                MonitorResult.Unreachable -> issue = MonitorIssue.UNREACHABLE
            }
        }
        if (pc.checkHost.isBlank()) return PcUi(if (link != null) Phase.OFFLINE else Phase.UNKNOWN)
        return PcUi(if (WakeOnLan.isOnline(pc)) Phase.ONLINE else Phase.OFFLINE, monitorIssue = issue)
    }

    /** Directo primero; si así no se confirma que está prendida, le pregunta a la Central (desde afuera es la única que llega). */
    suspend fun probe(pc: Pc): PcUi {
        val direct = probeDirect(pc)
        if (direct.phase == Phase.ONLINE || pc.centralId == null) return direct
        return probeViaCentral(pc) ?: direct
    }

    suspend fun check(pc: Pc, quiet: Boolean = false) {
        val cur = ui[pc.id]?.phase
        if (cur == Phase.SENDING || cur == Phase.WAKING) return
        if (pc.checkHost.isBlank() && pc.monitor == null && pc.centralId == null) { if (cur == null) ui[pc.id] = PcUi(Phase.UNKNOWN); return }
        if (!quiet) ui[pc.id] = (ui[pc.id] ?: PcUi()).copy(phase = Phase.CHECKING)
        val result = probe(pc)
        val now = ui[pc.id]?.phase
        if (now != Phase.SENDING && now != Phase.WAKING) ui[pc.id] = result
    }

    suspend fun refreshAll() {
        refreshing = true
        onWifi = WakeOnLan.currentBroadcast(ctx) != null
        coroutineScope { pcs.forEach { launch { check(it) } } }
        refreshing = false
    }

    fun wake(pc: Pc) {
        jobs[pc.id]?.cancel()
        jobs[pc.id] = scope.launch {
            ui[pc.id] = PcUi(Phase.SENDING)
            try {
                // Directo (sirve en casa o con destino remoto) y, si está vinculada, también por la Central
                // (sirve desde cualquier lado). Mandarlo dos veces no hace daño; alcanza con que salga por uno.
                val local = runCatching { WakeOnLan.wake(ctx, pc) }
                val viaCentral = central?.let { link ->
                    pc.centralId?.let { id ->
                        (Central.wake(link, id) as? CentralResult.Ok)?.also { rememberCentralHost(link, it.host) } != null
                    }
                } ?: false
                if (!viaCentral) local.getOrThrow()
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                if (pc.checkHost.isBlank() && pc.monitor == null && pc.centralId == null) {
                    ui[pc.id] = PcUi(Phase.SENT)
                    toast("Señal enviada a ${pc.name}")
                    return@launch
                }
                ui[pc.id] = PcUi(Phase.WAKING, System.currentTimeMillis())
                repeat(24) {                       // ~2 minutos mientras arranca
                    val r = probe(pc)
                    if (r.phase == Phase.ONLINE) {
                        ui[pc.id] = r
                        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                        toast("${pc.name} está encendida")
                        return@launch
                    }
                    delay(5000)
                }
                ui[pc.id] = PcUi(Phase.OFFLINE)
                val r = snackbar.showSnackbar(
                    "${pc.name} no respondió. Revisá que tenga Wake on LAN activado.",
                    actionLabel = "Reintentar", duration = SnackbarDuration.Long,
                )
                if (r == SnackbarResult.ActionPerformed) wake(pc)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ui[pc.id] = PcUi(Phase.ERROR)
                haptic.performHapticFeedback(HapticFeedbackType.Reject)
                val r = snackbar.showSnackbar(
                    "No se pudo enviar la señal: ${e.message ?: "error de red"}",
                    actionLabel = "Reintentar", duration = SnackbarDuration.Long,
                )
                if (r == SnackbarResult.ActionPerformed) wake(pc)
            }
        }
    }

    // Al volver a la app se actualiza todo; mientras está a la vista, los equipos con Monitor cada 15 s
    // (el que está abierto en detalle, cada 5 s).
    val lifecycle = LocalLifecycleOwner.current
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            refreshAll()
            var tick = 0
            while (true) {
                delay(5_000)
                tick++
                coroutineScope {
                    pcs.filter { (it.monitor != null || it.centralId != null) && (it.id == detail || tick % 3 == 0) }
                        .forEach { launch { check(it, quiet = true) } }
                }
            }
        }
    }

    // Una vez por apertura de la app: si en GitHub hay una versión más nueva, aparece el aviso arriba.
    LaunchedEffect(Unit) {
        if (estado.revisoActualizacion) return@LaunchedEffect
        estado.revisoActualizacion = true
        Updates.check(ctx)?.let { update = UpdateUi(it) }
    }

    fun startUpdate() {
        val u = update ?: return
        if (u.progress != null) return
        update = u.copy(progress = 0f)
        scope.launch {
            try {
                val apk = Updates.download(ctx, u.release) { p -> update = update?.copy(progress = p) }
                update = u
                Updates.install(ctx, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update = u
                toast("No se pudo descargar la actualización: ${e.message ?: "error de red"}")
            }
        }
    }

    /** QR de la Central: se guarda el vínculo y se suman sus PC (las que ya están, por MAC, quedan asociadas). */
    fun linkCentral(link: CentralLink) {
        central = link
        repo.saveCentral(link)
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        scope.launch {
            when (val r = Central.pcs(link)) {
                is CentralResult.Ok -> {
                    rememberCentralHost(link, r.host)
                    var list = pcs
                    var added = 0
                    r.value.forEach { c ->
                        val mac = WakeOnLan.normalizeMac(c.mac)
                        val existing = list.firstOrNull { WakeOnLan.normalizeMac(it.mac) == mac }
                        list = if (existing != null) list.map { if (it.id == existing.id) it.copy(centralId = c.id) else it }
                        else { added++; list + Pc(name = c.name, mac = mac, centralId = c.id) }
                    }
                    persist(list)
                    toast(
                        "${link.name} quedó vinculada · ${r.value.size} " + (if (r.value.size == 1) "equipo" else "equipos") +
                            (if (added > 0) " ($added nuevos)" else "")
                    )
                    refreshAll()
                }
                CentralResult.Unauthorized -> toast("La Central no reconoce este celular: pedile una invitación a un administrador")
                CentralResult.Bloqueada -> Unit
                CentralResult.Unreachable -> toast("Se guardó la Central, pero no respondió. Revisá que esté activa y con Tailscale.")
                is CentralResult.Rejected -> toast("La Central no dejó ver los equipos: ${r.detail.ifBlank { r.error }}")
            }
        }
    }

    // Vínculo automático (Central 1.3.0+): sin Central todavía y en un Wi-Fi, la busca en la red y se vincula sola
    // por Tailscale. Sin QR. Una vez por apertura.
    LaunchedEffect(Unit) {
        if (estado.buscoCentral) return@LaunchedEffect
        estado.buscoCentral = true
        if (central != null || WakeOnLan.currentBroadcast(ctx) == null) return@LaunchedEffect
        when (val r = BuscarCentral.buscarYVincular(ctx)) {
            is ResultadoVinculo.Ok -> linkCentral(r.link)
            ResultadoVinculo.SinTailscale -> toast("Encontré la Central en tu Wi-Fi: prendé Tailscale para vincularla sola")
            ResultadoVinculo.NecesitaInvitacion -> toast("Encontré la Central de tu casa: pedile una invitación a un administrador")
            is ResultadoVinculo.Error -> toast("No se pudo vincular con la Central: ${r.detalle}")
            ResultadoVinculo.CentralVieja, null -> Unit
        }
    }

    fun handleLink(raw: String?) {
        if (raw.isNullOrBlank()) return
        // Desde la Central 1.7 la clave fija del QR no sirve para nada: se entra sólo con una invitación (ver B3 en
        // docs/autenticacion.md).
        if (Central.parseLink(raw) != null) {
            toast("El código de la Central ya no sirve para entrar: pedile una invitación a un administrador de la casa")
            return
        }
        val v = Monitor.parseVinculo(raw)
        if (v == null) { toast("Ese código no es del Monitor del sistema"); return }
        val lan = v.link.hosts.firstOrNull { !it.startsWith("100.") } ?: v.link.hosts.first()
        val existing = pcs.firstOrNull { v.mac != null && WakeOnLan.normalizeMac(it.mac) == v.mac }
            ?: pcs.firstOrNull { it.monitor != null && it.name.equals(v.name, ignoreCase = true) }
            ?: pcs.firstOrNull { it.checkHost.isNotBlank() && it.checkHost in v.link.hosts }
        if (existing != null) {
            val updated = existing.copy(monitor = v.link, checkHost = existing.checkHost.ifBlank { lan })
            persist(pcs.map { if (it.id == existing.id) updated else it })
            haptic.performHapticFeedback(HapticFeedbackType.Confirm)
            toast("${existing.name} quedó vinculada con el Monitor")
            scope.launch { check(updated) }
        } else {
            editor = EditorTarget(Pc(name = v.name, mac = v.mac ?: "", checkHost = lan, monitor = v.link), isNew = true)
        }
    }

    LaunchedEffect(incomingLink) {
        if (incomingLink != null) { handleLink(incomingLink); onLinkHandled() }
    }

    // Se unió con una invitación (o entró con su usuario): se vincula como con el QR, sumando las PC de la Central.
    LaunchedEffect(estado.vinculoNuevo) {
        estado.vinculoNuevo?.let { estado.vinculoNuevo = null; linkCentral(it) }
    }

    fun scan() {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(ctx, options).startScan()
            .addOnSuccessListener { handleLink(it.rawValue) }
            .addOnFailureListener {
                toast("No se pudo abrir el escáner. Probá con la cámara del celular apuntando al código.")
            }
    }

    // Módulo nativo para administrar la Central (con usuario y contraseña, aparte del vínculo).
    val linkCentral = central
    if (adminCentral && linkCentral != null) {
        CentralAdminScreen(
            link = linkCentral,
            repo = repo,
            claveMiembro = if (estado.soyAdmin) linkCentral.key else null,
            onLinkChanged = { central = it; repo.saveCentral(it) },
            onClose = { adminCentral = false; scope.launch { refreshAll() } },
        )
        return
    }

    WolScreen(
        modifier = modifier,
        pcs = pcs,
        states = ui,
        onWifi = onWifi,
        refreshing = refreshing,
        snackbar = snackbar,
        onRefresh = { scope.launch { refreshAll() } },
        onWake = ::wake,
        onEdit = { editor = EditorTarget(it, isNew = false) },
        onAdd = { discovering = true },
        onAddManual = { editor = EditorTarget(Pc(name = "", mac = ""), isNew = true) },
        onScan = ::scan,
        onOpen = { pc ->
            detail = pc.id
            scope.launch { check(pc, quiet = true) }
        },
        viaCentral = central != null,
        onCentral = if (central != null) ({ adminCentral = true }) else null,
        update = update,
        onUpdate = ::startUpdate,
        onDismissUpdate = { update = null },
    )

    detail?.let { id ->
        val pc = pcs.firstOrNull { it.id == id }
        if (pc == null) detail = null
        else MonitorSheet(pc, ui[id] ?: PcUi(), onDismiss = { detail = null })
    }

    if (discovering) {
        DiscoverySheet(
            knownMacs = pcs.map { WakeOnLan.normalizeMac(it.mac) }.toSet(),
            onDismiss = { discovering = false },
            onPick = { found ->
                discovering = false
                editor = EditorTarget(found, isNew = true)
            },
            onManual = {
                discovering = false
                editor = EditorTarget(Pc(name = "", mac = ""), isNew = true)
            },
        )
    }

    editor?.let { target ->
        PcEditorSheet(
            target = target,
            onDismiss = { editor = null },
            onSave = { pc ->
                persist(if (target.isNew) pcs + pc else pcs.map { if (it.id == pc.id) pc else it })
                editor = null
                ui.remove(pc.id)
                scope.launch { check(pc) }
            },
            onDelete = if (target.isNew) null else ({
                val idx = pcs.indexOfFirst { it.id == target.pc.id }
                persist(pcs.filterNot { it.id == target.pc.id })
                editor = null
                scope.launch {
                    val r = snackbar.showSnackbar(
                        "Se eliminó ${target.pc.name}", actionLabel = "Deshacer",
                        duration = SnackbarDuration.Long,
                    )
                    if (r == SnackbarResult.ActionPerformed) {
                        persist(pcs.toMutableList().apply { add(idx.coerceIn(0, size), target.pc) })
                    }
                }
            }),
        )
    }
}
