package com.jfedele.wol

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jfedele.wol.ui.LocalStatusColors
import com.jfedele.wol.ui.Tabular
import kotlinx.coroutines.delay

private val MaxContentWidth = 640.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WolScreen(
    pcs: List<Pc>,
    states: Map<String, PcUi>,
    onWifi: Boolean,
    refreshing: Boolean,
    snackbar: SnackbarHostState,
    onRefresh: () -> Unit,
    onWake: (Pc) -> Unit,
    onEdit: (Pc) -> Unit,
    onAdd: () -> Unit,
    onAddManual: () -> Unit,
    onScan: () -> Unit = {},
    onOpen: (Pc) -> Unit = {},
    viaCentral: Boolean = false,
    update: UpdateUi? = null,
    onUpdate: () -> Unit = {},
    onDismissUpdate: () -> Unit = {},
    onCentral: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val listState = rememberLazyListState()

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = cs.background,
        topBar = {
            LargeTopAppBar(
                title = { Text("Mis equipos", modifier = Modifier.semantics { heading() }) },
                actions = {
                    if (onCentral != null) {
                        IconButton(onClick = onCentral) {
                            Icon(Icons.Rounded.Hub, contentDescription = "Administrar la Central")
                        }
                    }
                    IconButton(onClick = onScan) {
                        Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Vincular con Monitor del sistema")
                    }
                    if (pcs.isNotEmpty()) {
                        IconButton(onClick = onRefresh, enabled = !refreshing) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Actualizar estado")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = cs.background,
                    scrolledContainerColor = cs.surfaceContainer,
                ),
            )
        },
        floatingActionButton = {
            if (pcs.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onAdd,
                    expanded = !listState.canScrollBackward,
                    icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                    text = { Text("Agregar") },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
            if (update != null) {
                UpdateBanner(
                    update, onUpdate, onDismissUpdate,
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp)
                        .widthIn(max = MaxContentWidth).fillMaxWidth(),
                )
            }
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = onRefresh,
                modifier = Modifier.fillMaxWidth().weight(1f),
            ) {
                if (pcs.isEmpty()) {
                    EmptyState(onWifi = onWifi, onSearch = onAdd, onManual = onAddManual, onScan = onScan)
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        item(key = "summary") {
                            Summary(pcs, states, onWifi, viaCentral, Modifier.widthIn(max = MaxContentWidth).fillMaxWidth())
                        }
                        if (!onWifi && pcs.any { it.host.isBlank() && it.centralId == null }) {
                            item(key = "banner") {
                                NetworkBanner(Modifier.widthIn(max = MaxContentWidth).fillMaxWidth())
                            }
                        }
                        items(pcs, key = { it.id }) { pc ->
                            PcCard(
                                pc = pc,
                                state = states[pc.id] ?: PcUi(),
                                onWake = { onWake(pc) },
                                onEdit = { onEdit(pc) },
                                onOpen = { onOpen(pc) },
                                modifier = Modifier.widthIn(max = MaxContentWidth).fillMaxWidth().animateItem(),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Versión nueva en GitHub. [progress] es null hasta que se toca «Actualizar». */
data class UpdateUi(val release: Release, val progress: Float? = null)

@Composable
private fun UpdateBanner(update: UpdateUi, onUpdate: () -> Unit, onDismiss: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = cs.primaryContainer) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SystemUpdate, null, tint = cs.onPrimaryContainer)
                Spacer(Modifier.width(12.dp))
                Text(
                    "Hay una versión nueva: ${update.release.version}",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
            }
            val p = update.progress
            if (p != null) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { p }, modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                )
                Text(
                    "Descargando… %d %%".format((p * 100).toInt()),
                    style = MaterialTheme.typography.bodySmall.merge(Tabular),
                    color = cs.onPrimaryContainer,
                    modifier = Modifier.padding(vertical = 10.dp),
                )
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Ahora no") }
                    TextButton(onClick = onUpdate) { Text("Actualizar") }
                }
            }
        }
    }
}

@Composable
private fun Summary(pcs: List<Pc>, states: Map<String, PcUi>, onWifi: Boolean, viaCentral: Boolean, modifier: Modifier) {
    val online = pcs.count { states[it.id]?.phase == Phase.ONLINE }
    Row(modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (online == 0) "${pcs.size} ${if (pcs.size == 1) "equipo" else "equipos"}"
            else "$online de ${pcs.size} encendidos",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            if (onWifi) Icons.Rounded.Wifi else Icons.Rounded.WifiOff, null,
            Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            when {
                onWifi -> "En tu red Wi-Fi"
                viaCentral -> "Afuera · vía Central"
                else -> "Fuera de la red local"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NetworkBanner(modifier: Modifier) {
    val st = LocalStatusColors.current
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = st.wakingContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.Info, null, tint = st.waking)
            Spacer(Modifier.width(12.dp))
            Text(
                "No estás conectado a Wi-Fi. Los equipos sin destino remoto solo se pueden encender desde tu red de casa.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun PcCard(
    pc: Pc,
    state: PcUi,
    onWake: () -> Unit,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onOpen,
        enabled = pc.monitor != null || state.estado != null,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = cs.surfaceContainer,
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Computer, null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        pc.name, style = MaterialTheme.typography.titleMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onEdit) {
                        Icon(Icons.Rounded.Edit, "Editar ${pc.name}", Modifier.size(20.dp), tint = cs.onSurfaceVariant)
                    }
                }
                Text(
                    WakeOnLan.normalizeMac(pc.mac),
                    style = MaterialTheme.typography.bodySmall.merge(Tabular),
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 28.dp),
                )
                Spacer(Modifier.height(12.dp))
                StatusPill(state, hasCheck = pc.checkHost.isNotBlank() || pc.monitor != null || pc.centralId != null)
                if ((pc.monitor != null || state.estado != null || state.monitorIssue == MonitorIssue.KEY) && state.phase == Phase.ONLINE) {
                    MonitorSummary(state)
                }
            }
            Spacer(Modifier.width(12.dp))
            PowerButton(state.phase, pc.name, onWake)
        }
    }
}

@Composable
fun PowerButton(phase: Phase, name: String, onClick: () -> Unit) {
    val st = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    val busy = phase == Phase.SENDING || phase == Phase.WAKING
    val online = phase == Phase.ONLINE
    val container by animateColorAsState(
        when { online -> st.onlineContainer; busy -> st.wakingContainer; else -> cs.primary },
        tween(250), label = "power-bg",
    )
    val content by animateColorAsState(
        when { online -> st.online; busy -> st.waking; else -> cs.onPrimary },
        tween(250), label = "power-fg",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.92f else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "power-scale",
    )
    Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
        if (busy) {
            CircularProgressIndicator(
                Modifier.fillMaxSize(), color = st.waking, strokeWidth = 3.dp, trackColor = st.wakingContainer,
            )
        }
        Surface(
            onClick = onClick,
            enabled = !busy,
            shape = CircleShape,
            color = container,
            contentColor = content,
            interactionSource = interaction,
            modifier = Modifier
                .size(62.dp)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .semantics {
                    contentDescription = when {
                        busy -> "Encendiendo $name"
                        online -> "Volver a enviar señal a $name"
                        else -> "Encender $name"
                    }
                },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PowerSettingsNew, null, Modifier.size(30.dp))
            }
        }
    }
}

private data class PillSpec(
    val icon: ImageVector?, val text: String, val fg: Color, val bg: Color,
)

@Composable
fun StatusPill(state: PcUi, hasCheck: Boolean) {
    val st = LocalStatusColors.current
    val cs = MaterialTheme.colorScheme
    AnimatedContent(
        targetState = state,
        contentKey = { it.phase },
        transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(130)) },
        label = "status",
    ) { s ->
        val neutralFg = cs.onSurfaceVariant
        val neutralBg = cs.surfaceContainerHighest
        val spec = when (s.phase) {
            Phase.ONLINE -> PillSpec(Icons.Rounded.CheckCircle, "Encendida", st.online, st.onlineContainer)
            Phase.OFFLINE -> PillSpec(Icons.Rounded.PowerOff, "Apagada", neutralFg, neutralBg)
            Phase.CHECKING -> PillSpec(null, "Verificando…", neutralFg, neutralBg)
            Phase.SENDING -> PillSpec(null, "Enviando señal…", st.waking, st.wakingContainer)
            Phase.WAKING -> PillSpec(null, "Arrancando", st.waking, st.wakingContainer)
            Phase.SENT -> PillSpec(Icons.Rounded.Check, "Señal enviada", cs.onPrimaryContainer, cs.primaryContainer)
            Phase.ERROR -> PillSpec(Icons.Rounded.ErrorOutline, "No se pudo enviar", cs.onErrorContainer, cs.errorContainer)
            Phase.UNKNOWN -> PillSpec(
                Icons.AutoMirrored.Rounded.HelpOutline,
                if (hasCheck) "Sin datos" else "Estado no configurado", neutralFg, neutralBg,
            )
        }
        val elapsed by produceState(0, s.since, s.phase) {
            if (s.phase != Phase.WAKING) return@produceState
            while (true) { value = ((System.currentTimeMillis() - s.since) / 1000).toInt(); delay(1000) }
        }
        Row(
            Modifier
                .clip(CircleShape)
                .background(spec.bg)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (spec.icon == null) {
                CircularProgressIndicator(Modifier.size(14.dp), color = spec.fg, strokeWidth = 2.dp)
            } else {
                Icon(spec.icon, null, Modifier.size(16.dp), tint = spec.fg)
            }
            Spacer(Modifier.width(6.dp))
            val text = if (s.phase == Phase.WAKING) "${spec.text} · %d:%02d".format(elapsed / 60, elapsed % 60) else spec.text
            Text(text, style = MaterialTheme.typography.labelMedium.merge(Tabular), color = spec.fg)
        }
    }
}

/** Debajo del estado: CPU, RAM, temperatura e incidentes que manda el Monitor del sistema. */
@Composable
private fun MonitorSummary(state: PcUi) {
    val cs = MaterialTheme.colorScheme
    val e = state.estado
    Spacer(Modifier.height(10.dp))
    when {
        state.monitorIssue == MonitorIssue.KEY -> MonitorNote(Icons.Rounded.Key, "La clave cambió · volvé a escanear el código", cs.error)
        e == null -> MonitorNote(Icons.Rounded.Insights, "El Monitor no responde", cs.onSurfaceVariant)
        !e.hasReading -> MonitorNote(Icons.Rounded.Insights, "El Monitor está arrancando…", cs.onSurfaceVariant)
        else -> {
            val parts = buildList {
                add("CPU ${formatPct(e.cpu)}")
                add("RAM ${formatPct(e.ramPercent)}")
                e.cpuTemp?.let { add(formatTemp(it)) }
            }
            Text(
                parts.joinToString("  ·  "),
                style = MaterialTheme.typography.labelLarge.merge(Tabular),
                color = cs.onSurface,
                modifier = Modifier.semantics { contentDescription = parts.joinToString(", ") },
            )
            val first = e.incidents.maxByOrNull { it.level }
            if (first != null) {
                Spacer(Modifier.height(6.dp))
                val n = e.incidents.size
                MonitorNote(
                    Icons.Rounded.Warning,
                    (if (n > 1) "$n incidentes · " else "") + first.title,
                    levelColor(first.level),
                )
            }
        }
    }
}

@Composable
private fun MonitorNote(icon: ImageVector, text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(16.dp), tint = color)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun levelColor(level: Level): Color = when (level) {
    Level.CRITICAL -> MaterialTheme.colorScheme.error
    Level.WARNING -> LocalStatusColors.current.waking
    Level.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun EmptyState(onWifi: Boolean, onSearch: () -> Unit, onManual: () -> Unit, onScan: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(112.dp).clip(CircleShape).background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.PowerSettingsNew, null, Modifier.size(48.dp), tint = cs.onPrimaryContainer)
        }
        Spacer(Modifier.height(28.dp))
        Text(
            "Encendé tu PC desde el celular", style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            "Con la PC encendida y en la misma red Wi-Fi, buscala y guardala. " +
                "Después vas a poder prenderla con un toque aunque esté apagada.",
            style = MaterialTheme.typography.bodyLarge, color = cs.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 420.dp),
        )
        Spacer(Modifier.height(32.dp))
        Button(onClick = onSearch, modifier = Modifier.widthIn(min = 240.dp).height(52.dp)) {
            Icon(Icons.Rounded.Search, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Buscar en mi red")
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onManual, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cargar a mano") }
        TextButton(onClick = onScan, modifier = Modifier.heightIn(min = 48.dp)) {
            Icon(Icons.Rounded.QrCodeScanner, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Escanear código del Monitor")
        }
        if (!onWifi) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WifiOff, null, Modifier.size(16.dp), tint = cs.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text("Conectate al Wi-Fi para buscar", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}
