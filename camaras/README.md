# Módulo `:camaras`

Cámaras con firmware **Thingino** en vivo (RTSP) y con PTZ (ONVIF). En casa va directo a la cámara; desde afuera, por la **Central**: el video pasa por su pasarela y el PTZ por su API, todo por Tailscale.

## Cómo se usa

```kotlin
CamarasPantalla(fuente = object : FuenteCamaras {
    override val acceso: AccesoCentral? = /* hosts (Tailscale primero), puerto API, puerto pasarela, clave de dispositivo */
    override suspend fun camaras(): ResultadoCamaras =
        /* GET /api/v1/camaras de la Central → CamarasJson.leer(texto) → ResultadoCamaras.Lista(...) */
})
```

- El módulo **no se vincula ni busca la Central**: eso lo hace la app (un solo vínculo para todo).
- Guarda la calidad elegida y una copia de las últimas cámaras, **cifrada** con el Android Keystore. Así, si la Central no responde, en casa se siguen viendo.
- Los reproductores viven en la composición: al salir de la pantalla se liberan y no queda video bajando de fondo.

`CamarasPantalla(fuente, modifier, onPantallaCompleta = { completa -> … })` avisa al entrar y al salir de pantalla completa, para esconder la barra de pestañas.

**Requisitos de la Activity** que lo contiene:
- `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize"`, porque la pantalla completa gira sin recrear la Activity.
- `android:usesCleartextTraffic="true"`, porque RTSP, ONVIF y la API son HTTP dentro de casa o por Tailscale.

## Detalles

- **Media3 1.8.0**, la última que compila con SDK 35. RTSP siempre por TCP.
- **Firma ONVIF (WS-Security)** con la hora que informa la cámara: sin NTP, su reloj suele estar desfasado.
- **Pasarela de la Central**: Media3 abre el RTSP con `FabricaPasarela`, que se presenta con `CAMARA/1 <id> <clave>` y después entrega el socket.
- **Tests**: `./gradlew :camaras:testDebugUnitTest`. Usan direcciones de documentación (192.0.2.x, 100.64.0.10).
