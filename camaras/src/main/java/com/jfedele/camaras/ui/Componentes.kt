package com.jfedele.camaras.ui

import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "Quitar animaciones" de Accesibilidad deja la escala de animación en 0: ahí no se anima nada decorativo. */
@Composable
fun animacionesReducidas(): Boolean {
    val cr = LocalContext.current.contentResolver
    return remember { Settings.Global.getFloat(cr, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/**
 * Insignia "EN VIVO": punto rojo fijo + texto (no depende sólo del color). Sin latido a propósito: una animación
 * infinita obliga a redibujar la pantalla a 60 fps todo el tiempo, y en el celular central eso es batería.
 */
@Composable
fun InsigniaEnVivo(modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(Color(0xFFEF4444), CircleShape))
        Spacer(Modifier.width(6.dp))
        Text("EN VIVO", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
    }
}

/** Mientras conecta: un brillo que recorre el cuadro (o un tono fijo, con animaciones reducidas). */
@Composable
fun BrilloDeCarga(modifier: Modifier = Modifier) {
    val reducidas = animacionesReducidas()
    val base = Color(0xFF111723)
    if (reducidas) {
        Box(modifier.fillMaxSize().background(base))
        return
    }
    val t = rememberInfiniteTransition(label = "brillo")
    val x by t.animateFloat(
        initialValue = -1f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "x",
    )
    Box(
        modifier.fillMaxSize().background(base).background(
            Brush.linearGradient(
                0f to Color.Transparent, 0.5f to Color.White.copy(alpha = 0.06f), 1f to Color.Transparent,
                start = androidx.compose.ui.geometry.Offset(x * 1000f, 0f),
                end = androidx.compose.ui.geometry.Offset(x * 1000f + 600f, 600f),
            )
        )
    )
}

/**
 * Pad de movimiento tipo control remoto: un aro con cuatro flechas y "inicio" en el centro.
 * Cada flecha mueve mientras se mantiene apretada (con vibración al apretar y al soltar) y frena al soltar.
 */
@Composable
fun PadPtz(
    onMover: (pan: Float, tilt: Float) -> Unit,
    onSoltar: () -> Unit,
    onInicio: () -> Unit,
    translucido: Boolean,
    modifier: Modifier = Modifier,
    tamano: Dp = 208.dp,
) {
    val esquema = MaterialTheme.colorScheme
    val fondoAro = if (translucido) Color.Black.copy(alpha = 0.45f) else esquema.surfaceContainerHigh
    val borde = if (translucido) Color.White.copy(alpha = 0.15f) else esquema.outlineVariant
    val tinta = if (translucido) Color.White else esquema.onSurface

    Box(
        modifier
            .size(tamano)
            .clip(CircleShape)
            .background(fondoAro)
            .border(1.dp, borde, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        val v = 0.5f
        Flecha(Icons.Filled.KeyboardArrowUp, "Mover arriba", tinta, Modifier.align(Alignment.TopCenter), onSoltar) { onMover(0f, v) }
        Flecha(Icons.Filled.KeyboardArrowDown, "Mover abajo", tinta, Modifier.align(Alignment.BottomCenter), onSoltar) { onMover(0f, -v) }
        Flecha(Icons.Filled.KeyboardArrowLeft, "Mover a la izquierda", tinta, Modifier.align(Alignment.CenterStart), onSoltar) { onMover(-v, 0f) }
        Flecha(Icons.Filled.KeyboardArrowRight, "Mover a la derecha", tinta, Modifier.align(Alignment.CenterEnd), onSoltar) { onMover(v, 0f) }
        BotonCentral(onInicio, translucido)
    }

}

@Composable
private fun Flecha(icono: ImageVector, nombre: String, tinta: Color, modifier: Modifier, onSoltar: () -> Unit, onApretar: () -> Unit) {
    val vista = LocalView.current
    val alcance = rememberCoroutineScope()
    var apretada by remember { mutableStateOf(false) }
    val escala by animateFloatAsState(if (apretada) 0.88f else 1f, tween(120), label = "escala")
    val primario = MaterialTheme.colorScheme.primary
    Box(
        modifier
            .padding(6.dp)
            .size(64.dp) // objetivo táctil holgado (>= 48dp)
            .graphicsLayer { scaleX = escala; scaleY = escala }
            .clip(CircleShape)
            .background(if (apretada) primario.copy(alpha = 0.28f) else Color.Transparent)
            // Con TalkBack no se puede «mantener apretado»: el doble toque mueve un tramo corto y frena.
            .semantics {
                contentDescription = "$nombre (mantener apretado)"
                role = Role.Button
                onClick(label = "$nombre un poco") {
                    onApretar()
                    alcance.launch { delay(400); onSoltar() }
                    true
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    apretada = true
                    vista.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    onApretar()
                    tryAwaitRelease()
                    apretada = false
                    vista.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onSoltar()
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icono, contentDescription = null, tint = if (apretada) primario else tinta, modifier = Modifier.size(40.dp))
    }
}

@Composable
private fun BotonCentral(onInicio: () -> Unit, translucido: Boolean) {
    val vista = LocalView.current
    var apretado by remember { mutableStateOf(false) }
    val escala by animateFloatAsState(if (apretado) 0.92f else 1f, tween(120), label = "escala")
    val esquema = MaterialTheme.colorScheme
    Column(
        Modifier
            .size(76.dp)
            .graphicsLayer { scaleX = escala; scaleY = escala }
            .clip(CircleShape)
            .background(if (translucido) Color.White.copy(alpha = 0.16f) else esquema.primaryContainer)
            .semantics {
                contentDescription = "Volver a la posición inicial"
                role = Role.Button
                onClick { onInicio(); true }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { apretado = true; tryAwaitRelease(); apretado = false },
                    onTap = { vista.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY); onInicio() },
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val tinta = if (translucido) Color.White else esquema.onPrimaryContainer
        Icon(Icons.Outlined.Home, contentDescription = null, tint = tinta, modifier = Modifier.size(26.dp))
        Spacer(Modifier.height(2.dp))
        Text("Inicio", color = tinta, style = MaterialTheme.typography.labelSmall)
    }
}
