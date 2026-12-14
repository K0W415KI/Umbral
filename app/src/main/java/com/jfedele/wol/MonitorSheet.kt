package com.jfedele.wol

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jfedele.wol.ui.LocalChartColors
import com.jfedele.wol.ui.LocalStatusColors
import com.jfedele.wol.ui.Tabular
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitorSheet(pc: Pc, state: PcUi, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        MonitorContent(pc, state)
    }
}

@Composable
fun MonitorContent(pc: Pc, state: PcUi, zone: ZoneId = ZoneId.systemDefault()) {
    val cs = MaterialTheme.colorScheme
    val e = state.estado
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text(pc.name, style = MaterialTheme.typography.headlineSmall, color = cs.onSurface, modifier = Modifier.semantics { heading() })
            Text(
                when {
                    e != null -> "Monitor del sistema ${e.version} · actualizado ${clock(e.time, zone)}"
                    state.monitorIssue == MonitorIssue.KEY -> "La clave cambió en el equipo"
                    else -> "Sin conexión con el Monitor"
                },
                style = MaterialTheme.typography.bodyMedium.merge(Tabular),
                color = cs.onSurfaceVariant,
            )
        }

        if (e == null) {
            Notice(
                Icons.Rounded.WifiOff,
                if (state.monitorIssue == MonitorIssue.KEY)
                    "En la PC tocaron «Cambiar clave». Abrí Ajustes › Privacidad › Celular y volvé a escanear el código."
                else
                    "Revisá que la PC esté encendida, en la misma red (o en Tailscale) y con «Celular» activado en el Monitor.",
            )
            return@Column
        }

        e.learning?.let { (day, of) ->
            Notice(Icons.Rounded.School, "Aprendiendo lo normal del equipo · día $day de $of")
        }
        if (!e.hasReading) {
            Notice(Icons.Rounded.HourglassTop, "El Monitor está arrancando; los datos llegan en unos segundos.")
        }

        Tiles(e)
        if (e.series.cpu.any { it != null } || e.series.ram.any { it != null }) {
            Section("Última hora")
            UsageChart(e.series)
        }

        Section("Incidentes")
        if (e.incidents.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(18.dp), tint = LocalStatusColors.current.online)
                Spacer(Modifier.width(8.dp))
                Text("Todo normal", style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
            }
        } else {
            e.incidents.sortedByDescending { it.level }.forEach { IncidentRow(it, zone) }
        }

        if (e.disks.isNotEmpty()) {
            Section("Discos")
            e.disks.forEach { DiskRow(it) }
        }

        if (e.apps.isNotEmpty()) {
            Section("Lo que más consume")
            e.apps.forEach { a ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.name, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(
                        "${formatPct(a.cpu)} · ${formatBytes(a.memory)}",
                        style = MaterialTheme.typography.bodyMedium.merge(Tabular), color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp).semantics { heading() },
    )
}

@Composable
private fun Notice(icon: ImageVector, text: String) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = cs.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, color = cs.onSurface)
        }
    }
}

@Composable
private fun Tiles(e: Estado) {
    val gpu = e.mainGpu
    val ghzW = listOfNotNull(
        e.ghz?.let { "%.1f GHz".format(it).replace('.', ',') },
        e.power?.let { "%.0f W".format(it) },
    ).joinToString(" · ")
    val pressure = when (e.pressure) {
        "elevada" -> "Presión elevada"
        "frenando" -> "Frenando por calor"
        else -> "Normal"
    }
    val ram = if (e.ramUsed != null && e.ramTotal != null) "${formatBytes(e.ramUsed)} de ${formatBytes(e.ramTotal)}" else ""
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("CPU", formatPct(e.cpu), ghzW, Modifier.weight(1f))
            Tile("Memoria", formatPct(e.ramPercent), ram, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Temperatura", formatTemp(e.cpuTemp), pressure, Modifier.weight(1f),
                alert = e.pressure == "frenando")
            if (gpu != null) {
                Tile("GPU", formatPct(gpu.load), listOfNotNull(gpu.temp?.let(::formatTemp), gpu.name.ifBlank { null }).joinToString(" · "),
                    Modifier.weight(1f))
            } else if (e.battery != null) {
                Tile("Batería", "${e.battery.percent} %", if (e.battery.pluggedIn) "Enchufada" else "Con batería", Modifier.weight(1f))
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Tile(label: String, value: String, detail: String, modifier: Modifier, alert: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Surface(modifier, shape = MaterialTheme.shapes.medium, color = cs.surfaceContainerHigh) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).semantics(mergeDescendants = true) {}) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineSmall.merge(Tabular), color = cs.onSurface)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (alert) {
                    Icon(Icons.Rounded.Warning, null, Modifier.size(14.dp), tint = LocalStatusColors.current.waking)
                    Spacer(Modifier.width(4.dp))
                }
                Text(detail.ifBlank { " " }, style = MaterialTheme.typography.bodySmall.merge(Tabular),
                    color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/**
 * CPU y RAM de la última hora, en una sola escala de 0 a 100 %. Tocar o arrastrar muestra el valor de ese momento.
 */
@Composable
fun UsageChart(series: Series, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val colors = LocalChartColors.current
    val n = maxOf(series.cpu.size, series.ram.size)
    var selected by remember(series) { mutableStateOf<Int?>(null) }
    val idx = selected ?: (n - 1)
    val ago = (n - 1 - idx) * series.stepSec
    val whenText = if (selected == null || ago == 0) "Ahora" else if (ago < 60) "Hace $ago s" else "Hace ${ago / 60} min"

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Leyenda: identifica cada serie y muestra el valor del punto elegido (texto en tinta de texto, no del color).
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(whenText, style = MaterialTheme.typography.labelMedium.merge(Tabular), color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f))
            LegendItem(colors.cpu, "CPU", formatPct(series.cpu.getOrNull(idx)))
            Spacer(Modifier.width(16.dp))
            LegendItem(colors.ram, "RAM", formatPct(series.ram.getOrNull(idx)))
        }
        val grid = cs.outlineVariant
        val cursor = cs.onSurfaceVariant
        val dotRing = cs.surfaceContainerLow
        Row {
            Column(Modifier.height(140.dp).padding(end = 6.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text("100", style = MaterialTheme.typography.labelSmall.merge(Tabular), color = cs.onSurfaceVariant)
                Text("50", style = MaterialTheme.typography.labelSmall.merge(Tabular), color = cs.onSurfaceVariant)
                Text("0", style = MaterialTheme.typography.labelSmall.merge(Tabular), color = cs.onSurfaceVariant)
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .height(140.dp)
                    .semantics { contentDescription = chartDescription(series) }
                    .pointerInput(n) {
                        fun pick(x: Float) { if (n > 1) selected = ((x / size.width) * (n - 1)).toInt().coerceIn(0, n - 1) }
                        detectTapGestures(onPress = { pick(it.x); tryAwaitRelease(); selected = null })
                    }
                    .pointerInput(n) {
                        fun pick(x: Float) { if (n > 1) selected = ((x / size.width) * (n - 1)).toInt().coerceIn(0, n - 1) }
                        detectDragGestures(
                            onDragStart = { pick(it.x) },
                            onDragEnd = { selected = null },
                            onDragCancel = { selected = null },
                        ) { change, _ -> pick(change.position.x) }
                    },
            ) {
                val h = size.height
                val w = size.width
                val pad = 1.dp.toPx()
                fun y(v: Double) = pad + (h - 2 * pad) * (1f - (v / 100.0).toFloat().coerceIn(0f, 1f))
                fun x(i: Int) = if (n <= 1) w else w * i / (n - 1)
                // Grilla recesiva: 0, 50 y 100 %.
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                listOf(0.0, 50.0, 100.0).forEach { g ->
                    drawLine(grid, Offset(0f, y(g)), Offset(w, y(g)), 1.dp.toPx(), pathEffect = if (g == 0.0) null else dash)
                }
                fun line(values: List<Double?>, color: Color) {
                    val path = Path()
                    var open = false
                    values.forEachIndexed { i, v ->
                        if (v == null) { open = false; return@forEachIndexed }
                        if (open) path.lineTo(x(i), y(v)) else path.moveTo(x(i), y(v))
                        open = true
                    }
                    drawPath(path, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                line(series.ram, colors.ram)
                line(series.cpu, colors.cpu)
                selected?.let { i ->
                    drawLine(cursor, Offset(x(i), 0f), Offset(x(i), h), 1.dp.toPx())
                    listOf(series.ram to colors.ram, series.cpu to colors.cpu).forEach { (s, c) ->
                        s.getOrNull(i)?.let {
                            drawCircle(dotRing, 6.dp.toPx(), Offset(x(i), y(it)))
                            drawCircle(c, 4.dp.toPx(), Offset(x(i), y(it)))
                        }
                    }
                }
            }
        }
        Row(Modifier.padding(start = 26.dp)) {
            Text("Hace 1 h", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("Ahora", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun LegendItem(color: Color, name: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 12.dp, height = 3.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text("$name $value", style = MaterialTheme.typography.labelMedium.merge(Tabular), color = MaterialTheme.colorScheme.onSurface)
    }
}

private fun chartDescription(s: Series): String {
    fun d(name: String, v: List<Double?>): String {
        val xs = v.filterNotNull()
        if (xs.isEmpty()) return "$name sin datos"
        return "$name entre ${formatPct(xs.min())} y ${formatPct(xs.max())}, promedio ${formatPct(xs.average())}"
    }
    return "Última hora: ${d("CPU", s.cpu)}; ${d("RAM", s.ram)}"
}

@Composable
private fun IncidentRow(i: Incident, zone: ZoneId) {
    val cs = MaterialTheme.colorScheme
    val color = levelColor(i.level)
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            if (i.level == Level.CRITICAL) Icons.Rounded.Error else Icons.Rounded.Warning, null,
            Modifier.size(20.dp), tint = color,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(i.title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
            val sub = listOfNotNull(
                i.detail.ifBlank { null },
                i.cause?.let { "Causa: $it" },
                "Desde las ${clock(i.since, zone, seconds = false)}",
            ).joinToString(" · ")
            Text(sub, style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun DiskRow(d: Disk) {
    val cs = MaterialTheme.colorScheme
    val st = LocalStatusColors.current
    val used = d.usedFraction
    val barColor = when {
        d.failing || used >= 0.95f -> cs.error
        used >= 0.85f -> st.waking
        else -> cs.primary
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val drives = d.drives.joinToString(" ") { if (it.endsWith(":")) it else "$it:" }
            Text(
                listOf(drives, d.name).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = cs.onSurface, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            d.temp?.let { Text(formatTemp(it), style = MaterialTheme.typography.bodySmall.merge(Tabular), color = cs.onSurfaceVariant) }
        }
        LinearProgressIndicator(
            progress = { used }, modifier = Modifier.fillMaxWidth().height(6.dp),
            color = barColor, trackColor = cs.surfaceContainerHighest, gapSize = 2.dp, drawStopIndicator = {},
        )
        Text(
            (if (d.failing) "El disco informa fallas · " else "") + "${formatBytes(d.free)} libres de ${formatBytes(d.total)}",
            style = MaterialTheme.typography.bodySmall.merge(Tabular),
            color = if (d.failing) cs.error else cs.onSurfaceVariant,
        )
    }
}

/** «14:32:05» en la hora del celular, a partir del ISO-8601 en UTC que manda el Monitor. */
fun clock(iso: String, zone: ZoneId, seconds: Boolean = true): String = runCatching {
    DateTimeFormatter.ofPattern(if (seconds) "HH:mm:ss" else "HH:mm").withZone(zone).format(Instant.parse(iso))
}.getOrDefault("—")
