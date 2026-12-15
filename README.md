# WOL-Android — Wake on LAN para Android

App Android nativa (Kotlin + Jetpack Compose, Material 3) para encender tu PC de escritorio desde el celular con **Wake on LAN**, con búsqueda automática de equipos en la red.

| Inicio (oscuro) | Inicio (claro) | Búsqueda en la red | Agregar equipo |
|---|---|---|---|
| ![](screenshots/1_inicio_oscuro.png) | ![](screenshots/2_inicio_claro.png) | ![](screenshots/4_busqueda.png) | ![](screenshots/5_editor.png) |

| Monitor del sistema (oscuro) | Monitor del sistema (claro) |
|---|---|
| ![](screenshots/6_monitor_oscuro.png) | ![](screenshots/7_monitor_claro.png) |

## Funciones

- **Encender con un toque:** envía el *magic packet* por UDP (puerto 9) a la dirección de broadcast de tu Wi-Fi o a un destino remoto (IP pública/DDNS).
- **Estado en vivo:** si cargás la IP y un puerto TCP abierto de la PC (3389, 445, 22…), muestra si está encendida y sigue el arranque durante ~2 minutos.
- **Búsqueda en la red:** detecta las PCs encendidas y obtiene **nombre y MAC** por NetBIOS (como `nbtstat -A`), porque desde Android 10 las apps no pueden leer la tabla ARP. También prueba puertos comunes para dejar configurado el chequeo de estado.
- **Ver cómo viene la PC** (con [Monitor del sistema](https://github.com/K0W415KI/monitor-sistema) 2.3.0 o posterior): CPU, RAM, temperatura e incidentes en la tarjeta; al tocarla, el detalle con la última hora, GPU, discos y lo que más consume. Se actualiza cada 15 s (cada 5 s con el detalle abierto). Sólo lectura.
- Modo oscuro (OLED) y claro, pull-to-refresh, deshacer al eliminar, vibración al confirmar.

## Instalación

Descargá el APK desde [Releases](../../releases) e instalalo (permití "instalar apps de origen desconocido"). Requiere Android 8.0+.

**Actualizaciones:** desde la 1.2, al abrir la app se fija si hay un release más nuevo en GitHub y muestra un aviso arriba. Con *Actualizar* baja el APK y abre el instalador de Android, que pide confirmación (la primera vez, también el permiso de instalar apps de esta fuente). Si venís de la 1.1 o anterior firmada con otra clave, desinstalala una vez antes de instalar la nueva.

## Preparar la PC

1. **BIOS/UEFI:** activá *Wake on LAN* / *Power On by PCI-E* y desactivá *ErP / Deep Sleep*.
2. **Windows → Administrador de dispositivos → placa de red:**
   - *Opciones avanzadas*: "Wake on Magic Packet" = Habilitado.
   - *Administración de energía*: "Permitir que este dispositivo reactive el equipo".
3. **Desactivá el Inicio rápido** (Opciones de energía).
4. Conectá la PC **por cable** (WoL por Wi-Fi casi nunca funciona).
5. Para que la búsqueda obtenga la MAC: *NetBIOS sobre TCP/IP* habilitado (IPv4 → Opciones avanzadas → WINS). Si no, la MAC sale con `ipconfig /all` → "Dirección física".

> La búsqueda solo encuentra equipos **encendidos**. Agregala una vez y después la podés prender aunque esté apagada.

### Vincular con Monitor del sistema

1. En la PC, en el Monitor: *Ajustes → Privacidad → Celular → Activar*. Windows pregunta si la app puede usar la red: permití **redes privadas**.
2. En el celular, tocá el ícono de QR arriba a la derecha (o apuntá la cámara al código: abre la app sola) y escaneá el código.
3. Si la PC ya estaba en la lista (misma MAC), queda vinculada; si no, se abre el formulario con nombre, MAC e IP ya cargados.

El celular consulta `http://<ip>:47811/api/v1/estado` con la clave del código. Funciona en la misma red o por Tailscale. Si en la PC tocan *Cambiar clave*, la tarjeta lo avisa y hay que volver a escanear. Para desvincular: editar el equipo → *Desvincular*.

### Desde fuera de casa: con la Central (recomendado)

[Central](https://github.com/K0W415KI/Central-Android) es otra app para un **celular viejo que queda enchufado en casa**. Desde afuera, por Tailscale, le pedís que encienda la PC y te pase el estado del Monitor. Funciona aunque tu proveedor use CGNAT y sin abrir puertos.

1. En el celular viejo: Tailscale + Central, con tus PC cargadas (escaneando el código del Monitor).
2. En la Central: *Vincular un celular*. En Wake on LAN: ícono de QR y escaneá ese código.
3. Las PC de la Central quedan asociadas (por MAC) o se agregan. En casa se sigue usando el camino directo; si no llega, la app le pregunta a la Central.

Tu celular también necesita Tailscale para llegar a la Central desde afuera.

**Administrar la Central desde WOL:** con la Central vinculada aparece un ícono en la barra de arriba. Entrás con el usuario y la contraseña del panel de la Central (no alcanza con la clave del vínculo) y desde ahí ves su salud, agregás, editás o quitás equipos (también escaneando el código del Monitor), das de alta las cámaras (con su usuario y contraseña, que la app Cámaras recibe sola), ves y revocás los celulares vinculados, mostrás el código para vincular una versión vieja, controlás las actualizaciones de la Central, ves los últimos accesos y cambiás tu contraseña.

| Entrar | Administrar |
|---|---|
| ![](screenshots/9_central_entrar.png) | ![](screenshots/10_central_admin.png) |

### Desde fuera de casa: sin Central

En *Opciones avanzadas* poné tu IP pública/DDNS y redirigí en el router un puerto UDP al broadcast de la LAN (no todos los routers lo permiten). Alternativa más confiable: una VPN (Tailscale/WireGuard) hacia un equipo siempre encendido de tu red.

## Compilar

```bash
./gradlew assembleRelease          # APK en app/build/outputs/apk/release/
./gradlew testDebugUnitTest        # tests + capturas (Roborazzi) en screenshots/
```

Requiere JDK 17+ y Android SDK 35.

## Estructura

| Archivo | Qué hace |
|---|---|
| `WakeOnLan.kt` | Arma y envía el magic packet, calcula el broadcast, chequea estado por TCP |
| `Discovery.kt` | Escaneo de la subred: consultas NetBIOS NBSTAT + sondeo de puertos |
| `HomeScreen.kt` | Lista de equipos, botón de encendido, indicador de estado |
| `Monitor.kt` / `MonitorSheet.kt` | Vínculo con Monitor del sistema (QR, API) y pantalla de detalle con el gráfico |
| `EditorSheet.kt` / `DiscoverySheet.kt` | Paneles para agregar/editar y buscar equipos |
| `BuscarCentral.kt` | Vínculo automático: encuentra la Central en el Wi-Fi (NSD) y se vincula por Tailscale |
| `Central.kt` / `CentralAdmin.kt` / `CentralAdminScreen.kt` | Vínculo con la Central y módulo nativo para administrarla |
| `Updates.kt` | Busca versiones nuevas en GitHub Releases, baja el APK y abre el instalador |
| `ui/Theme.kt` | Sistema de diseño: colores, tipografía, formas |

## Licencias

La tipografía Plus Jakarta Sans se distribuye bajo SIL Open Font License 1.1 (`FONT-LICENSE-OFL.txt`).
