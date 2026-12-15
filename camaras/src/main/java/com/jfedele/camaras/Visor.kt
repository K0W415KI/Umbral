package com.jfedele.camaras

import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import android.util.Log
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/** Lo que de verdad manda la cámara: sirve para medir el efecto de cambiar códec o bitrate en Thingino. */
data class InfoVideo(val codec: String, val ancho: Int, val alto: Int, val fps: Float)

sealed interface EstadoVideo {
    data object Conectando : EstadoVideo
    /** Ya había imagen y se quedó esperando datos: se mantiene el último cuadro, sin reconectar. */
    data object Recuperando : EstadoVideo
    data object EnVivo : EstadoVideo
    data class Error(val mensaje: String, val autenticacion: Boolean) : EstadoVideo
}

/**
 * Video en vivo por RTSP, directo a la cámara. Va siempre por TCP: atraviesa mejor redes con NAT o VPN (Tailscale)
 * y no pierde paquetes por Wi-Fi. Si se corta, reintenta solo cada pocos segundos.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoEnVivo(
    conexion: Conexion,
    calidad: Calidad,
    reintento: Int,
    modifier: Modifier = Modifier,
    silencio: Boolean = false,
    onInfo: (InfoVideo) -> Unit = {},
    onRuta: (Ruta) -> Unit = {},
    onEstado: (EstadoVideo) -> Unit,
) {
    val avisarRuta by rememberUpdatedState(onRuta)
    val informar by rememberUpdatedState(onInfo)
    val context = LocalContext.current
    val avisar by rememberUpdatedState(onEstado)
    var intento by remember { mutableIntStateOf(0) }
    var error by remember { mutableIntStateOf(-1) }
    var huboImagen by remember { mutableStateOf(false) }
    var fallasSeguidas by remember { mutableIntStateOf(0) }

    val player = remember {
        ExoPlayer.Builder(context)
            // Búfer de 1,5 a 4 s: absorbe los baches del Wi-Fi sin sumar mucha demora. Arranca con 0,5 s
            // (se ve rápido) y, después de un bache, junta 1 s antes de seguir para no frenar de nuevo enseguida.
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(1500, 4000, 500, 1000).build())
            .build()
            .apply {
                playWhenReady = true
                if (silencio) volume = 0f // en el mosaico suenan todas a la vez: se silencian
            }
    }

    DisposableEffect(player) {
        val escucha = object : Player.Listener {
            override fun onPlaybackStateChanged(estado: Int) {
                Log.i(TAG, "estado=${nombreEstado(estado)} intento=$intento")
                when (estado) {
                    Player.STATE_READY -> { huboImagen = true; fallasSeguidas = 0; avisar(EstadoVideo.EnVivo) }
                    Player.STATE_BUFFERING -> avisar(if (huboImagen) EstadoVideo.Recuperando else EstadoVideo.Conectando)
                    Player.STATE_ENDED -> error = intento // el stream dejó de mandar datos: reconectar
                    else -> Unit
                }
            }

            override fun onTracksChanged(pistas: Tracks) {
                val f = pistas.groups.firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }?.getTrackFormat(0) ?: return
                val codec = when (f.sampleMimeType) {
                    MimeTypes.VIDEO_H265 -> "H.265"
                    MimeTypes.VIDEO_H264 -> "H.264"
                    else -> f.sampleMimeType ?: "?"
                }
                val info = InfoVideo(codec, f.width, f.height, f.frameRate)
                Log.i(TAG, "video=$info")
                informar(info)
            }

            override fun onPlayerError(e: PlaybackException) {
                // Sin la URL: lleva la contraseña.
                Log.w(TAG, "error=${e.errorCodeName} intento=$intento")
                fallasSeguidas++
                avisar(describir(e, huboImagen))
                error = intento
            }
        }
        player.addListener(escucha)
        onDispose {
            player.removeListener(escucha)
            player.release()
        }
    }

    // Arranca (o rearranca) cuando cambia la calidad o hay que reintentar. Antes elige la ruta: en casa directo a la
    // cámara; afuera, por la pasarela de la Central (la URL sigue siendo la de la cámara: el RTSP va de punta a punta).
    LaunchedEffect(conexion, calidad, intento, reintento) {
        avisar(EstadoVideo.Conectando)
        val ruta = conexion.ruta(forzar = intento > 0 || reintento > 0)
        avisarRuta(ruta)
        Log.i(TAG, "ruta=${ruta.javaClass.simpleName}")
        if (ruta is Ruta.SinCamino) {
            fallasSeguidas++
            avisar(EstadoVideo.Error(ruta.motivo, autenticacion = false))
            error = intento
            return@LaunchedEffect
        }
        player.setMediaSource(
            RtspMediaSource.Factory()
                .setForceUseRtpTcp(true)
                .setTimeoutMs(5000)
                .apply { conexion.fabrica(ruta)?.let { setSocketFactory(it) } }
                .createMediaSource(MediaItem.fromUri(conexion.camara.urlRtsp(calidad)))
        )
        player.prepare()
    }

    // Reintento automático después de un error.
    LaunchedEffect(error) {
        if (error >= 0 && error == intento) {
            // El primer reintento es casi inmediato; si sigue fallando, se espacia hasta 8 s.
            delay((500L shl fallasSeguidas.coerceIn(0, 4)).coerceAtMost(8000))
            intento++
        }
    }

    // En segundo plano no se gasta red ni batería: se corta y se retoma al volver.
    val ciclo = LocalLifecycleOwner.current
    DisposableEffect(ciclo, player) {
        val observador = LifecycleEventObserver { _, evento ->
            when (evento) {
                Lifecycle.Event.ON_STOP -> player.stop()
                Lifecycle.Event.ON_START -> if (player.playbackState == Player.STATE_IDLE) intento++
                else -> Unit
            }
        }
        ciclo.lifecycle.addObserver(observador)
        onDispose { ciclo.lifecycle.removeObserver(observador) }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setKeepContentOnPlayerReset(true) // al reconectar queda la última imagen, no un negro
                this.player = player
            }
        },
    )
}

private const val TAG = "Camaras"

private fun nombreEstado(e: Int) = when (e) {
    Player.STATE_IDLE -> "IDLE"; Player.STATE_BUFFERING -> "BUFFERING"; Player.STATE_READY -> "READY"; else -> "ENDED"
}

private fun describir(e: PlaybackException, huboImagen: Boolean): EstadoVideo.Error {
    val texto = generateSequence<Throwable>(e) { it.cause }.joinToString(" ") { it.message.orEmpty() }
    // Los errores de la pasarela de la Central vienen ya explicados ("Central: …").
    Regex("Central: [^\n]*").find(texto)?.let { return EstadoVideo.Error(it.value, autenticacion = false) }
    return when {
        "401" in texto || "Unauthorized" in texto ->
            EstadoVideo.Error("La cámara rechazó el usuario o la contraseña de RTSP", autenticacion = true)
        e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            e.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
            EstadoVideo.Error("No se llega a la cámara. ¿Estás en la red de casa o con Tailscale?", autenticacion = false)
        huboImagen -> EstadoVideo.Error("Se cortó la señal. Reconectando…", autenticacion = false)
        else -> EstadoVideo.Error("No llega video de la cámara (${e.errorCodeName}). Reintentando…", autenticacion = false)
    }
}
