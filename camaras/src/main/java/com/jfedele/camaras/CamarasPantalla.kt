package com.jfedele.camaras

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jfedele.camaras.ui.PantallaCamara
import com.jfedele.camaras.ui.PantallaMosaico

/**
 * Pantalla completa del módulo de cámaras, para poner en una pestaña de la app que lo contiene.
 *
 *  - Pide las cámaras a [fuente] al entrar y con *Actualizar*; mientras, muestra la última copia guardada.
 *  - Mosaico con todas (stream liviano, sin sonido) y vista de una con PTZ. Con una sola cámara abre directo en ella.
 *  - Los reproductores viven en esta composición: al salir de la pestaña se liberan y no siguen bajando video.
 *  - Mientras está en pantalla, no deja que se apague la pantalla.
 *
 * Requisitos de la Activity que lo contiene: `configChanges="orientation|screenSize|screenLayout|smallestScreenSize"`
 * (la pantalla completa gira sin recrear la Activity) y `usesCleartextTraffic` (RTSP/ONVIF/API son HTTP en la red de
 * casa o por Tailscale).
 */
@Composable
fun CamarasPantalla(
    fuente: FuenteCamaras,
    modifier: Modifier = Modifier,
    /** true al entrar en pantalla completa y false al salir (para que la app esconda su barra de pestañas). */
    onPantallaCompleta: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { Preferencias(context) }
    var camaras by remember { mutableStateOf(prefs.copia()) }
    var aviso by remember { mutableStateOf<String?>(null) }
    var problema by remember { mutableStateOf<String?>(null) }
    var cargando by remember { mutableStateOf(true) }
    var pedido by remember { mutableIntStateOf(0) }
    var abierta by rememberSaveable { mutableStateOf<String?>(null) }
    var primera by rememberSaveable { mutableStateOf(true) }

    MantenerPantalla()

    LaunchedEffect(pedido) {
        cargando = true
        when (val r = runCatching { fuente.camaras() }.getOrElse { ResultadoCamaras.Problema(it.message ?: "No se pudieron pedir las cámaras") }) {
            is ResultadoCamaras.Lista -> {
                camaras = r.camaras
                aviso = r.aviso
                problema = null
                prefs.guardarCopia(r.camaras)
                if (primera) {
                    abierta = r.camaras.singleOrNull()?.id
                    primera = false
                }
            }
            is ResultadoCamaras.Problema -> {
                // Sin lista nueva: si hay copia se sigue mostrando, con el motivo como aviso.
                if (camaras.isNotEmpty()) aviso = r.mensaje else problema = r.mensaje
            }
        }
        cargando = false
    }

    val acceso = fuente.acceso
    val elegida = abierta?.let { id -> camaras.firstOrNull { it.id == id } }
    // El modifier de la app (márgenes de sus barras y de la del sistema) vale para todas las vistas del módulo.
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize()) {
        when {
            elegida != null -> key(elegida.id) {
                PantallaCamara(elegida, acceso, prefs, onVolver = { abierta = null }, onPantallaCompleta = onPantallaCompleta)
            }
            camaras.isEmpty() && (cargando || problema != null) -> SinCamaras(Modifier, cargando, problema) { pedido++ }
            else -> PantallaMosaico(
                camaras = camaras,
                central = acceso,
                aviso = aviso,
                actualizando = cargando,
                onAbrir = { abierta = it.id },
                onActualizar = { pedido++ },
            )
        }
    }
}

@Composable
private fun SinCamaras(modifier: Modifier, cargando: Boolean, problema: String?, onReintentar: () -> Unit) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Outlined.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(16.dp))
        if (cargando) {
            Text("Buscando las cámaras…", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            CircularProgressIndicator()
        } else {
            Text(
                problema.orEmpty(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onReintentar) {
                Icon(Icons.Outlined.Refresh, contentDescription = null)
                Spacer(Modifier.size(8.dp))
                Text("Reintentar")
            }
        }
    }
}

/** Mientras se miran las cámaras, la pantalla no se apaga (sin tocar la Activity: se suelta al salir). */
@Composable
private fun MantenerPantalla() {
    val vista = LocalView.current
    DisposableEffect(vista) {
        val antes = vista.keepScreenOn
        vista.keepScreenOn = true
        onDispose { vista.keepScreenOn = antes }
    }
}
