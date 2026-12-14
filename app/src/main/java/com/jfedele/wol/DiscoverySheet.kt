package com.jfedele.wol

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jfedele.wol.ui.LocalStatusColors
import com.jfedele.wol.ui.Tabular
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscoverySheet(
    knownMacs: Set<String>,
    onDismiss: () -> Unit,
    onPick: (Pc) -> Unit,
    onManual: () -> Unit,
) {
    val ctx = LocalContext.current
    val devices = remember { mutableStateMapOf<String, FoundDevice>() }
    var progress by remember { mutableFloatStateOf(0f) }
    var running by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var runId by remember { mutableIntStateOf(0) }

    LaunchedEffect(runId) {
        devices.clear(); progress = 0f; error = null; running = true
        try {
            Discovery.scan(ctx).collect { ev ->
                when (ev) {
                    is ScanEvent.Progress -> progress = ev.value
                    is ScanEvent.Found -> {
                        val d = ev.device
                        devices[d.ip] = devices[d.ip]?.mergedWith(d) ?: d
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "No se pudo buscar en la red"
        }
        running = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        DiscoveryContent(
            devices = sortDevices(devices.values),
            knownMacs = knownMacs,
            running = running,
            progress = progress,
            error = error,
            onRetry = { runId++ },
            onPick = { d ->
                onPick(
                    Pc(
                        name = d.name ?: "Equipo ${d.ip.substringAfterLast('.')}",
                        mac = d.mac ?: "",
                        checkHost = d.ip,
                        checkPort = d.openPort ?: 3389,
                    )
                )
            },
            onManual = onManual,
        )
    }
}

/** Primero los que tienen MAC (se pueden encender), después por IP. */
fun sortDevices(list: Collection<FoundDevice>): List<FoundDevice> =
    list.sortedWith(compareBy<FoundDevice> { it.mac == null }.thenBy { it.ip.substringAfterLast('.').toIntOrNull() ?: 0 })

@Composable
fun DiscoveryContent(
    devices: List<FoundDevice>,
    knownMacs: Set<String>,
    running: Boolean,
    progress: Float,
    error: String?,
    onRetry: () -> Unit,
    onPick: (FoundDevice) -> Unit,
    onManual: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Buscar en la red", style = MaterialTheme.typography.headlineSmall, color = cs.onSurface, modifier = Modifier.semantics { heading() })
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Info, null, Modifier.size(18.dp).padding(top = 2.dp), tint = cs.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(
                "Solo aparecen los equipos encendidos. Agregala ahora y después la vas a poder prender aunque esté apagada.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
        }

        if (error != null) {
            Surface(shape = MaterialTheme.shapes.medium, color = cs.errorContainer) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.WifiOff, null, tint = cs.onErrorContainer)
                    Spacer(Modifier.width(12.dp))
                    Text(error, style = MaterialTheme.typography.bodyMedium, color = cs.onErrorContainer)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running) {
                    LinearProgressIndicator(
                        progress = { progress }, modifier = Modifier.fillMaxWidth(),
                        trackColor = cs.surfaceContainerHighest,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val n = devices.size
                    Text(
                        if (running) "Buscando… ${if (n == 1) "1 equipo" else "$n equipos"}"
                        else "Búsqueda terminada · ${if (n == 1) "1 equipo" else "$n equipos"}",
                        style = MaterialTheme.typography.labelLarge.merge(Tabular),
                        color = cs.onSurfaceVariant, modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        devices.forEach { d ->
            DeviceRow(d, added = d.mac != null && d.mac in knownMacs, onAdd = { onPick(d) })
        }

        if (!running && error == null && devices.isEmpty()) {
            Text(
                "No encontramos equipos. Verificá que la PC esté encendida y conectada al mismo router.",
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant,
            )
        }
        if (devices.any { it.mac == null }) {
            Text(
                "Los equipos sin MAC no respondieron por NetBIOS; si agregás uno vas a tener que escribirla a mano.",
                style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onManual, modifier = Modifier.weight(1f).height(52.dp)) { Text("Cargar a mano") }
            Button(onClick = onRetry, enabled = !running, modifier = Modifier.weight(1f).height(52.dp)) {
                Icon(Icons.Rounded.Refresh, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Buscar")
            }
        }
    }
}

@Composable
private fun DeviceRow(d: FoundDevice, added: Boolean, onAdd: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val st = LocalStatusColors.current
    Surface(shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (d.mac != null) cs.primaryContainer else cs.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (d.mac != null) Icons.Rounded.Computer else Icons.Rounded.DevicesOther, null,
                    Modifier.size(22.dp),
                    tint = if (d.mac != null) cs.onPrimaryContainer else cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(d.name ?: d.ip, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                if (d.name != null) {
                    Text(d.ip, style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant)
                }
                Text(
                    d.mac ?: "MAC no disponible",
                    style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (added) {
                Row(
                    Modifier.clip(CircleShape).background(st.onlineContainer).padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = st.online)
                    Spacer(Modifier.width(4.dp))
                    Text("Agregado", style = MaterialTheme.typography.labelMedium, color = st.online)
                }
            } else {
                FilledTonalButton(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp)) { Text("Agregar") }
            }
        }
    }
}
