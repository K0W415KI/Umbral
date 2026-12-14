package com.jfedele.wol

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
import com.jfedele.wol.ui.WolTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { WolTheme { WolApp(PcRepository(this)) } }
    }
}

enum class Phase { UNKNOWN, CHECKING, ONLINE, OFFLINE, SENDING, WAKING, SENT, ERROR }

data class PcUi(val phase: Phase = Phase.UNKNOWN, val since: Long = 0L)

data class EditorTarget(val pc: Pc, val isNew: Boolean)

/** Contenedor con estado: lógica de red y persistencia. La UI vive en [WolScreen]. */
@Composable
fun WolApp(repo: PcRepository) {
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
    var onWifi by remember { mutableStateOf(WakeOnLan.currentBroadcast(ctx) != null) }

    fun persist(list: List<Pc>) { pcs = list; repo.save(list) }
    fun toast(msg: String) = scope.launch { snackbar.showSnackbar(msg, withDismissAction = false) }

    suspend fun check(pc: Pc) {
        val cur = ui[pc.id]?.phase
        if (cur == Phase.SENDING || cur == Phase.WAKING) return
        if (pc.checkHost.isBlank()) { if (cur == null) ui[pc.id] = PcUi(Phase.UNKNOWN); return }
        ui[pc.id] = PcUi(Phase.CHECKING)
        ui[pc.id] = PcUi(if (WakeOnLan.isOnline(pc)) Phase.ONLINE else Phase.OFFLINE)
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
                if (pc.checkHost.isBlank()) {
                    ui[pc.id] = PcUi(Phase.SENT)
                    toast("Señal enviada a ${pc.name}")
                    return@launch
                }
                ui[pc.id] = PcUi(Phase.WAKING, System.currentTimeMillis())
                repeat(24) {                       // ~2 minutos mientras arranca
                    if (WakeOnLan.isOnline(pc)) {
                        ui[pc.id] = PcUi(Phase.ONLINE)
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

    LaunchedEffect(Unit) { refreshAll() }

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
    )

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
