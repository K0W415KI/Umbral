package com.jfedele.camaras.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jfedele.camaras.Calidad
import com.jfedele.camaras.Camara
import com.jfedele.camaras.AccesoCentral
import com.jfedele.camaras.Conexion
import com.jfedele.camaras.Ruta
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.outlined.CloudOff
import com.jfedele.camaras.EstadoVideo
import com.jfedele.camaras.VideoEnVivo

/**
 * Todas las cámaras a la vez, cada una en vivo con el stream liviano (ch1) y sin sonido. Un toque abre la cámara
 * con su control. En un celular va una por fila; en pantallas anchas (tablet, horizontal) se arman columnas solas.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PantallaMosaico(camaras: List<Camara>, central: AccesoCentral?, aviso: String?, actualizando: Boolean, onAbrir: (Camara) -> Unit, onActualizar: () -> Unit) {
    Scaffold(
        // Las barras del sistema las maneja la app que contiene el módulo (su Scaffold): acá no se suman de nuevo.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                windowInsets = WindowInsets(0, 0, 0, 0),
                title = {
                    androidx.compose.foundation.layout.Column {
                        Text("Cámaras", style = MaterialTheme.typography.titleLarge)
                        Text(
                            (if (camaras.size == 1) "1 cámara" else "${camaras.size} cámaras") + if (central != null) " · con la Central" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    // Vuelve a pedirle las cámaras a la Central (por si se agregó o cambió alguna en su panel).
                    if (actualizando) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = onActualizar) { Icon(Icons.Outlined.Refresh, contentDescription = "Actualizar desde la Central") }
                },
            )
        },
    ) { relleno ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 320.dp),
            modifier = Modifier.padding(relleno).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            aviso?.let { texto ->
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.CloudOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(texto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (camaras.isEmpty()) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Text(
                        "La Central todavía no tiene cámaras. Agregalas en la pestaña Central (o en su panel web) y tocá Actualizar.",
                        style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 32.dp),
                    )
                }
            }
            items(camaras, key = { it.id }) { c -> Mosaico(c, central, onAbrir = { onAbrir(c) }) }
        }
    }
}

@Composable
private fun Mosaico(camara: Camara, central: AccesoCentral?, onAbrir: () -> Unit) {
    val conexion = remember(camara, central) { Conexion(camara, central) }
    var ruta by remember(camara.id) { mutableStateOf<Ruta?>(null) }
    var estado by remember(camara.id) { mutableStateOf<EstadoVideo>(EstadoVideo.Conectando) }
    var huboImagen by remember(camara.id) { mutableStateOf(false) }
    Card(
        onClick = onAbrir,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Abrir ${camara.nombre}"; role = Role.Button },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            VideoEnVivo(conexion, Calidad.LIVIANA, reintento = 0, modifier = Modifier.fillMaxSize(), silencio = true, onRuta = { ruta = it }) {
                estado = it
                if (it == EstadoVideo.EnVivo) huboImagen = true
            }
            if (!huboImagen && estado == EstadoVideo.Conectando) BrilloDeCarga()
            when (val e = estado) {
                is EstadoVideo.Error -> if (!huboImagen) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        if (e.autenticacion) Icons.Outlined.Lock else Icons.Outlined.WifiOff,
                        contentDescription = e.mensaje, tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(32.dp),
                    )
                }
                EstadoVideo.Conectando, EstadoVideo.Recuperando -> if (huboImagen) {
                    CircularProgressIndicator(
                        Modifier.align(Alignment.BottomEnd).padding(12.dp).size(16.dp), color = Color.White, strokeWidth = 2.dp,
                    )
                }
                EstadoVideo.EnVivo -> Unit
            }
            if (estado == EstadoVideo.EnVivo || estado == EstadoVideo.Recuperando) {
                InsigniaEnVivo(Modifier.align(Alignment.TopEnd).padding(10.dp))
            }
        }
        // Nombre abajo del video (no encima): se lee siempre, aunque la imagen sea clara.
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
                Text(camara.nombre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when (val e = estado) {
                        // El motivo completo (por ejemplo, que falta vincular la Central): sin él no hay cómo arreglarlo.
                        is EstadoVideo.Error -> if (e.autenticacion) "Revisá la contraseña en el panel de la Central" else e.mensaje
                        EstadoVideo.Recuperando -> "Señal débil"
                        EstadoVideo.Conectando -> if (huboImagen) "Reconectando…" else "Conectando…"
                        EstadoVideo.EnVivo -> if (ruta is Ruta.PorCentral) "por la Central" else camara.host
                    },
                    style = MaterialTheme.typography.bodySmall.merge(Tabular),
                    color = if (estado is EstadoVideo.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
