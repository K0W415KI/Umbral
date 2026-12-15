package com.jfedele.camaras.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.jfedele.camaras.Preferencias
import com.jfedele.camaras.Calidad
import com.jfedele.camaras.Camara
import com.jfedele.camaras.AccesoCentral
import com.jfedele.camaras.Conexion
import com.jfedele.camaras.Ruta
import com.jfedele.camaras.EstadoVideo
import com.jfedele.camaras.InfoVideo
import com.jfedele.camaras.Onvif
import com.jfedele.camaras.Preset
import com.jfedele.camaras.VideoEnVivo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Los pedidos PTZ van de a uno y en orden: así un "frenar" nunca se adelanta al "mover" que lo precede. */
private class ColaPtz(private val onvif: Onvif, private val alcance: CoroutineScope, private val falla: (Throwable) -> Unit) {
    private val turno = Mutex()
    fun enviar(accion: suspend Onvif.() -> Unit) {
        alcance.launch { turno.withLock { runCatching { onvif.accion() }.onFailure(falla) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaCamara(
    camara: Camara,
    central: AccesoCentral?,
    ajustes: Preferencias,
    onVolver: (() -> Unit)?,
    onPantallaCompleta: (Boolean) -> Unit = {},
) {
    var calidad by remember { mutableStateOf(ajustes.calidad) }
    var completa by rememberSaveable { mutableStateOf(false) }
    var estado by remember { mutableStateOf<EstadoVideo>(EstadoVideo.Conectando) }
    var huboImagen by remember(camara) { mutableStateOf(false) }
    var reintento by remember { mutableIntStateOf(0) }
    var info by remember { mutableStateOf<InfoVideo?>(null) }
    val mbps = medirMbps()
    val avisos = remember { SnackbarHostState() }
    val alcance = rememberCoroutineScope()
    val conexion = remember(camara, central) { Conexion(camara, central) }
    var ruta by remember { mutableStateOf<Ruta?>(null) }
    val onvif = remember(conexion) { Onvif(conexion) }
    val ptz = remember(onvif) {
        ColaPtz(onvif, alcance) { e -> alcance.launch { avisos.currentSnackbarData?.dismiss(); avisos.showSnackbar(e.message ?: "No se pudo mover la cámara") } }
    }
    val alEstado: (EstadoVideo) -> Unit = { estado = it; if (it == EstadoVideo.EnVivo) huboImagen = true }
    // PTZ sólo si la cámara atiende ONVIF. Mientras se pregunta, una Thingino muestra el pad (siempre lo tiene) y una
    // Dahua no (suele venir con ONVIF apagado): así no aparece y desaparece.
    var atiendeOnvif by remember(onvif) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(onvif) { atiendeOnvif = onvif.disponible() }
    val conPtz = atiendeOnvif ?: (camara.tipo != Camara.DAHUA)

    PantallaCompleta(completa)
    // Avisa a la app (por ejemplo, para esconder su barra de pestañas) al entrar y al salir de pantalla completa,
    // también si se deja la cámara estando en pantalla completa.
    val avisarCompleta by rememberUpdatedState(onPantallaCompleta)
    DisposableEffect(completa) {
        avisarCompleta(completa)
        onDispose { if (completa) avisarCompleta(false) }
    }
    BackHandler(enabled = completa) { completa = false }
    BackHandler(enabled = !completa && onVolver != null) { onVolver?.invoke() }

    // En pantalla completa se ve en alta; en la vista normal, la calidad elegida.
    val calidadVista = if (completa) Calidad.ALTA else calidad

    if (completa) {
        VistaCompleta(conexion, calidadVista, reintento, estado, huboImagen, ptz.takeIf { conPtz }, alEstado,
            onReintentar = { reintento++ }, onSalir = { completa = false })
        return
    }

    Scaffold(
        // Las barras del sistema las maneja la app que contiene el módulo (su Scaffold): acá no se suman de nuevo.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    Column {
                        Text(camara.nombre, style = MaterialTheme.typography.titleLarge)
                        Text(
                            camara.host + when (ruta) {
                                Ruta.Directa -> " · directo"
                                is Ruta.PorCentral -> " · por la Central"
                                is Ruta.SinCamino -> " · sin conexión"
                                null -> ""
                            },
                            style = MaterialTheme.typography.bodySmall.merge(Tabular),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    if (onVolver != null) IconButton(onClick = onVolver) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Volver a todas las cámaras")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(avisos) },
    ) { relleno ->
        Column(
            Modifier.padding(relleno).fillMaxSize().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(Color.Black),
            ) {
                VideoEnVivo(conexion, calidadVista, reintento, Modifier.fillMaxSize(), onInfo = { info = it }, onRuta = { ruta = it }, onEstado = alEstado)
                CapaDeEstado(estado, huboImagen, onReintentar = { reintento++ })
                // Arriba a la derecha: arriba a la izquierda está la fecha que imprime la cámara.
                if (estado == EstadoVideo.EnVivo || estado == EstadoVideo.Recuperando) InsigniaEnVivo(Modifier.align(Alignment.TopEnd).padding(12.dp))
                IconButton(
                    onClick = { completa = true },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                    colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White),
                ) { Icon(Icons.Outlined.Fullscreen, contentDescription = "Ver en pantalla completa") }
            }

            Spacer(Modifier.height(16.dp))
            SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                Calidad.entries.forEachIndexed { i, c ->
                    SegmentedButton(
                        selected = calidad == c,
                        onClick = { calidad = c; ajustes.calidad = c },
                        shape = SegmentedButtonDefaults.itemShape(i, Calidad.entries.size),
                    ) { Text(if (c == Calidad.LIVIANA) "Liviana" else if (camara.tipo == Camara.DAHUA) "Alta" else "Alta · 1080p") }
                }
            }

            // Datos técnicos del stream: códec, resolución y lo que realmente se está recibiendo.
            info?.let { i ->
                Spacer(Modifier.height(8.dp))
                Text(
                    buildString {
                        append(i.codec).append(" · ").append(i.ancho).append('×').append(i.alto)
                        if (i.fps > 0) append(" · ").append(i.fps.toInt()).append(" fps")
                        if (estado == EstadoVideo.EnVivo && mbps != null) append(" · ").append(String.format(java.util.Locale("es", "AR"), "%.1f Mbps", mbps))
                    },
                    style = MaterialTheme.typography.bodySmall.merge(Tabular),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(24.dp))
            if (conPtz) {
                PadPtz(
                    onMover = { p, t -> ptz.enviar { mover(p, t) } },
                    onSoltar = { ptz.enviar { detener() } },
                    onInicio = { ptz.enviar { irAInicio() } },
                    translucido = false,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Mantené apretada una flecha para mover",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Spacer(Modifier.height(24.dp))
                Presets(onvif) { p -> ptz.enviar { irAPreset(p) } }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * Mbps que recibe esta app (promedio de los últimos 3 s), contando los bytes de su propio UID. Incluye el poco tráfico
 * ONVIF, pero el video es casi todo.
 */
@Composable
private fun medirMbps(): Double? {
    var valor by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(Unit) {
        val uid = android.os.Process.myUid()
        var antes = android.net.TrafficStats.getUidRxBytes(uid)
        var t0 = System.nanoTime()
        while (true) {
            delay(3000)
            val ahora = android.net.TrafficStats.getUidRxBytes(uid)
            val t1 = System.nanoTime()
            if (antes >= 0 && ahora >= antes) {
                valor = (ahora - antes) * 8.0 / ((t1 - t0) / 1e9) / 1e6
                android.util.Log.i("Camaras", String.format(java.util.Locale.US, "mbps=%.2f", valor))
            }
            antes = ahora; t0 = t1
        }
    }
    return valor
}

/** Lo que se ve encima del video según el estado: brillo al conectar, o el error con cómo salir de él. */
@Composable
private fun CapaDeEstado(estado: EstadoVideo, huboImagen: Boolean, onReintentar: () -> Unit) {
    when (estado) {
        EstadoVideo.EnVivo -> Unit
        // Bache de señal: queda la última imagen y un aviso chico abajo; no tapa el video.
        EstadoVideo.Recuperando -> AvisoChico("Señal débil, esperando video…")
        is EstadoVideo.Error -> if (huboImagen && !estado.autenticacion) AvisoChico(estado.mensaje) else ErrorCompleto(estado, onReintentar)
        EstadoVideo.Conectando -> if (huboImagen) AvisoChico("Reconectando…") else {
            BrilloDeCarga()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Conectando con la cámara…",
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clip(MaterialTheme.shapes.small).background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun AvisoChico(texto: String) {
    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.BottomStart) {
        Row(
            Modifier.clip(MaterialTheme.shapes.small).background(Color.Black.copy(alpha = 0.6f))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(texto, color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun ErrorCompleto(estado: EstadoVideo.Error, onReintentar: () -> Unit) {
    run {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)).padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    if (estado.autenticacion) Icons.Outlined.Lock else Icons.Outlined.WifiOff,
                    contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp),
                )
                Text(estado.mensaje, color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                if (estado.autenticacion) {
                    // Las credenciales se cargan en un solo lugar: el panel de la Central.
                    Text(
                        "Corregí el usuario o la contraseña de esta cámara en el panel de la Central.",
                        color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    OutlinedButton(onClick = onReintentar) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("  Reintentar ahora", color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun Presets(onvif: Onvif, onElegir: (Preset) -> Unit) {
    var lista by remember(onvif) { mutableStateOf<List<Preset>>(emptyList()) }
    LaunchedEffect(onvif) { lista = runCatching { onvif.presets() }.getOrDefault(emptyList()) }
    if (lista.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Posiciones guardadas",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            lista.forEach { p ->
                AssistChip(
                    onClick = { onElegir(p) },
                    label = { Text(p.nombre) },
                    leadingIcon = { Icon(Icons.Outlined.Bookmark, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
                )
            }
        }
    }
}

/** Pantalla completa: video de borde a borde; un toque muestra u oculta los controles, que se esconden solos. */
@Composable
private fun VistaCompleta(
    conexion: Conexion,
    calidad: Calidad,
    reintento: Int,
    estado: EstadoVideo,
    huboImagen: Boolean,
    /** Null: la cámara no tiene PTZ por ONVIF y no se muestra el pad. */
    ptz: ColaPtz?,
    alEstado: (EstadoVideo) -> Unit,
    onReintentar: () -> Unit,
    onSalir: () -> Unit,
) {
    var visibles by remember { mutableStateOf(true) }
    var toque by remember { mutableIntStateOf(0) } // cada interacción reinicia la cuenta para ocultar
    LaunchedEffect(visibles, toque) {
        if (visibles) { delay(4000); visibles = false }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { visibles = !visibles },
    ) {
        VideoEnVivo(conexion, calidad, reintento, Modifier.fillMaxSize(), onEstado = alEstado)
        CapaDeEstado(estado, huboImagen, onReintentar)

        AnimatedVisibility(visibles, enter = fadeIn(tween(200)), exit = fadeOut(tween(140)), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize()) {
                // Degradé arriba para que la insignia y el botón se lean sobre cualquier imagen.
                Box(Modifier.fillMaxWidth().height(96.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))))
                Row(
                    Modifier.fillMaxWidth().displayCutoutPadding().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.weight(1f))
                    if (estado == EstadoVideo.EnVivo || estado == EstadoVideo.Recuperando) InsigniaEnVivo()
                    IconButton(onClick = onSalir) {
                        Icon(Icons.Outlined.FullscreenExit, contentDescription = "Salir de pantalla completa", tint = Color.White)
                    }
                }
                if (ptz != null) PadPtz(
                    onMover = { p, t -> toque++; ptz.enviar { mover(p, t) } },
                    onSoltar = { toque++; ptz.enviar { detener() } },
                    onInicio = { toque++; ptz.enviar { irAInicio() } },
                    translucido = true,
                    tamano = 184.dp,
                    modifier = Modifier.align(Alignment.BottomEnd).displayCutoutPadding().padding(24.dp),
                )
            }
        }
    }
}

/** Horizontal y sin barras del sistema; al salir, todo vuelve como estaba. */
@Composable
private fun PantallaCompleta(activa: Boolean) {
    val actividad = LocalContext.current as Activity
    DisposableEffect(activa) {
        val ventana = actividad.window
        val barras = WindowCompat.getInsetsController(ventana, ventana.decorView)
        if (activa) {
            actividad.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            barras.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            barras.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            actividad.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            barras.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { }
    }
}
