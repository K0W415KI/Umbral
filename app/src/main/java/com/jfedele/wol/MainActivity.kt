package com.jfedele.wol

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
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

class MainActivity : ComponentActivity() {
    /** Enlace `wolmon://vincular?...` que abrió la app (la cámara del celular reconoce el QR del Monitor). */
    private var incoming by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) incoming = intent?.dataString
        setContent {
            WolTheme {
                WolApp(PcRepository(this), incomingLink = incoming, onLinkHandled = { incoming = null })
            }
        }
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
fun WolApp(repo: PcRepository, incomingLink: String? = null, onLinkHandled: () -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    var pcs by remember { mutableStateOf(repo.load()) }
    val ui = remember { mutableStateMapOf<String, PcUi>() }
    val jobs = remember { mutableMapOf<String, Job>() }
    var editor by remember { mutableStateOf<EditorTarget?>(null) }
    var discovering by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var detail by remember { mutableStateOf<String?>(null) }
    var onWifi by remember { mutableStateOf(WakeOnLan.currentBroadcast(ctx) != null) }
    var update by remember { mutableStateOf<UpdateUi?>(null) }

    fun persist(list: List<Pc>) { pcs = list; repo.save(list) }
    fun toast(msg: String) = scope.launch { snackbar.showSnackbar(msg, withDismissAction = false) }

    /** Consulta al Monitor (si está vinculado) y, si no responde, el puerto TCP. Guarda primero la IP que respondió. */
    suspend fun probe(pc: Pc): PcUi {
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

    suspend fun check(pc: Pc, quiet: Boolean = false) {
        val cur = ui[pc.id]?.phase
        if (cur == Phase.SENDING || cur == Phase.WAKING) return
        if (pc.checkHost.isBlank() && pc.monitor == null) { if (cur == null) ui[pc.id] = PcUi(Phase.UNKNOWN); return }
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
                WakeOnLan.wake(ctx, pc)
                haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                if (pc.checkHost.isBlank() && pc.monitor == null) {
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
                    pcs.filter { it.monitor != null && (it.id == detail || tick % 3 == 0) }
                        .forEach { launch { check(it, quiet = true) } }
                }
            }
        }
    }

    // Una vez por apertura de la app: si en GitHub hay una versión más nueva, aparece el aviso arriba.
    LaunchedEffect(Unit) {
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

    fun handleLink(raw: String?) {
        if (raw.isNullOrBlank()) return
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

    fun scan() {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(ctx, options).startScan()
            .addOnSuccessListener { handleLink(it.rawValue) }
            .addOnFailureListener {
                toast("No se pudo abrir el escáner. Probá con la cámara del celular apuntando al código.")
            }
    }

    WolScreen(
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
