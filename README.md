<p align="center"><img src="docs/logo.png" alt="Umbral" width="600"></p>

<p align="center"><b>Tu casa, desde el celular. Sin nube.</b><br>
Encendé tus PC, mirá tus cámaras y sabé quién está en casa, desde cualquier lado.</p>

---

**Umbral** es una app para Android que junta en un solo lugar lo que pasa en tu casa: las computadoras, las cámaras, la gente y la red. Todo corre en equipos tuyos: un celular viejo que queda enchufado en casa hace de **Central**, y desde afuera se llega por [Tailscale](https://tailscale.com). No hay servidores de terceros, cuentas en la nube ni puertos abiertos en el router, y anda aunque tu proveedor use CGNAT.

| Equipos | Casa | Administración | Red de casa |
|---|---|---|---|
| ![](screenshots/1_inicio_oscuro.png) | ![](screenshots/11_casa.png) | ![](screenshots/10_central_admin.png) | ![](screenshots/13_red_de_casa.png) |

## Qué hace

- **Equipos.** Encendé tus PC con Wake on LAN, en casa o desde afuera (por la Central). Si la PC tiene [Monitor del sistema](https://github.com/K0W415KI/monitor-sistema), ves CPU, RAM, temperatura, discos e incidentes en vivo.
- **Cámaras.** Video en vivo y movimiento (PTZ por ONVIF) de cámaras **Thingino** y **Dahua / Imou**. En casa va directo; desde afuera, por la pasarela de la Central. La Central encuentra sola las cámaras nuevas de la red y un administrador las agrega con un toque.
- **Casa.** Cada persona de la casa tiene su usuario y contraseña y puede usar varios celulares. Un administrador **invita** a alguien con un enlace de un solo uso y elige qué puede ver y usar (equipos, cámaras, Monitor, quién está en casa); los demás ven quién está en casa y quién afuera. Umbral se desbloquea con **huella** (o el PIN del celular) y la pide siempre para administrar.
- **Avisos.** Notificaciones cuando una PC se enciende, el Monitor detecta algo grave, la Central se desenchufa o se calienta, alguien llega o se va, aparece una cámara o un equipo desconocido en el Wi-Fi. Sin nube: el celular le pregunta a la Central cada 15 minutos.
- **Red de casa.** Con el usuario de tu router (Sagemcom F@st, como los de Telecentro), la Central lista los equipos conectados. **Sólo lectura:** no puede cambiar nada del router.

## Cómo funciona

```
                     Tailscale (desde cualquier lado)
   Celulares  ───────────────────────────────────────►  Umbral Central
   con Umbral                                          (celular viejo, en casa)
                                                          │  Wi-Fi de casa
                          ┌───────────────┬───────────────┼───────────────┐
                          ▼               ▼               ▼               ▼
                    PC (Wake on LAN  Cámaras (RTSP,    Router         Otros
                    + Monitor)       ONVIF)            (sólo lectura)
```

- **[Umbral Central](https://github.com/K0W415KI/Umbral-Central)** centraliza y reenvía: guarda equipos, cámaras y miembros, manda el *magic packet* en la red de casa, hace de pasarela del video y junta las novedades para los avisos. Cada sistema sigue haciendo su trabajo: las métricas son del Monitor, el video es de la cámara.
- **Umbral** (esta app) es lo que usa cada persona de la casa. En el Wi-Fi de casa habla directo con todo; afuera, pasa por la Central.

## Instalación

1. **La Central:** en un celular viejo, instalá Tailscale y el APK de [Umbral Central](https://github.com/K0W415KI/Umbral-Central/releases). Dejalo enchufado y conectado al Wi-Fi.
2. **Umbral:** en tu celular, instalá Tailscale (con la misma cuenta) y el APK desde [Releases](../../releases). Android 8.0 o posterior.
3. Abrí Umbral en el Wi-Fi de casa con Tailscale prendido: **encuentra la Central y se une solo**, sin códigos. El primero en unirse administra la casa (con la casa ya armada, se entra con una invitación).
4. Desde *Casa › Administrar la Central* cargás tus PC (escaneando el código del Monitor), tus cámaras y, si querés, el router.

Para sumar a alguien: en la consola de Tailscale compartí sólo la Central con su cuenta (*Machines › la Central › Share*), y en Umbral tocá *Casa › Invitar a alguien*. Umbral arma el mensaje con los dos links y un QR; la persona instala Tailscale y Umbral, abre el enlace y elige su usuario y contraseña, desde cualquier lado. Para cambiar de celular, *Casa › ¿Ya sos miembro? Entrá con tu usuario*.

**Actualizaciones:** Umbral avisa cuando hay una versión nueva en Releases y la instala con tu confirmación. La Central se actualiza sola una vez por día.

> **Si venís de la 2.2 (Central 1.6):**
> 1. **Actualizá primero la Central a 1.7.0** y después Umbral a 2.3.0 en cada celular. Con una Central 1.6, Umbral 2.3 deja de recibir los avisos en segundo plano.
> 2. En la consola de Tailscale, **desactivá el vencimiento de la clave de la Central** (*Machines › la Central › Disable key expiry*). Si vence, todos los que entran por Tailscale, invitados incluidos, se quedan sin acceso.
> 3. Al abrir Umbral 2.3, cada persona crea su usuario y contraseña desde *Casa*. Los miembros siguen siendo los mismos y conservan sus permisos.
> 4. **El código QR de la Central ya no sirve para vincular celulares:** se entra con una invitación o con el usuario.

## Seguridad

- **Nada sale de casa:** la Central sólo atiende la red local y Tailscale (`100.64.0.0/10`), rechaza pedidos de páginas web (chequeo de `Host` y `Origin`) y bloquea tras 10 intentos fallidos por minuto.
- **Huella para la clave:** la clave completa de cada celular se guarda cifrada con una llave del Android Keystore, que sólo se libera con la huella o el PIN del celular. Las claves no van al respaldo de Android. Si se saca el bloqueo de pantalla, se vuelve a entrar con usuario y contraseña.
- **Una clave por celular:** cada dispositivo recibe su propia clave al unirse o entrar (la Central guarda sólo su SHA-256), más una clave de avisos que sólo lee novedades y es la que usa el trabajo en segundo plano. Un administrador saca a una persona o a uno de sus dispositivos.
- **Invitaciones de un solo uso** que vencen, y **permisos por persona** que controla la Central (no la app).
- **Usuarios que no se delatan:** con un usuario inexistente, una contraseña mala o un usuario bloqueado por intentos fallidos, la Central contesta lo mismo y tarda lo mismo.
- **Las contraseñas quedan en la Central:** las del Monitor, las cámaras y el router se guardan en el almacenamiento protegido del celular de la Central y la API nunca las devuelve. El panel web usa PBKDF2.
- **Router en sólo lectura:** el cliente del router implementa únicamente entrar, leer y salir. Fija el certificado HTTPS del router la primera vez.
- **APK firmados con la misma clave** desde la 1.1: la Central verifica la firma antes de actualizarse.

## Preparar la PC para Wake on LAN

1. **BIOS/UEFI:** activá *Wake on LAN* / *Power On by PCI-E* y desactivá *ErP / Deep Sleep*.
2. **Windows › Administrador de dispositivos › placa de red:** en *Opciones avanzadas*, "Wake on Magic Packet" habilitado; en *Administración de energía*, "Permitir que este dispositivo reactive el equipo".
3. **Desactivá el Inicio rápido** (Opciones de energía).
4. Conectá la PC **por cable**: Wake on LAN por Wi-Fi casi nunca funciona.

Con el [Monitor del sistema](https://github.com/K0W415KI/monitor-sistema) en la PC (*Ajustes › Privacidad › Celular › Activar*), escaneá su código desde Umbral o desde la administración de la Central.

## Compilar

```bash
./gradlew testDebugUnitTest          # tests + capturas (Roborazzi) en screenshots/
./gradlew assembleRelease            # APK en app/build/outputs/apk/release/
```

JDK 17 y Android SDK 35. Para firmar, la propiedad `wolFirma` en `~/.gradle/gradle.properties` apunta a un `.properties` con el keystore (nunca va al repositorio).

| Módulo / archivo | Qué hace |
|---|---|
| `app/…/Umbral.kt` | Pestañas, vínculo único con la Central, avisos y paso a clave de miembro |
| `app/…/CasaScreen.kt` | Grupo de la casa: miembros, presencia, administradores, permisos, invitaciones pendientes |
| `app/…/Invitaciones.kt` · `UnirseScreen.kt` · `InvitarScreen.kt` | Invitar (QR y mensaje con los dos links) y unirse con `umbral://unirse` |
| `app/…/CuentaScreen.kt` · `Permisos.kt` · `Bloqueo.kt` | Entrar con usuario, contraseña y recuperación; permisos; bloqueo con huella |
| `app/…/Avisos.kt` · `Presencia.kt` | Notificaciones y aviso de presencia cada 15 min (WorkManager) |
| `app/…/Central.kt` · `CentralAdmin*.kt` | Cliente de la Central y administración nativa (equipos, cámaras, red, actualizaciones) |
| `app/…/WakeOnLan.kt` · `Discovery.kt` · `Monitor.kt` | Encendido, búsqueda en la red (NetBIOS) y Monitor del sistema |
| `docs/invitaciones.md` | Diseño de las invitaciones a la casa (próxima versión) |
| `docs/autenticacion.md` | Diseño de personas, contraseñas y huella (próxima versión) |
| `camaras/` | Módulo de cámaras: video RTSP (Media3), PTZ ONVIF, pasarela de la Central |

## English

**Umbral** ("threshold") is a self-hosted Android app to wake your PCs, watch your cameras (Thingino, Dahua/Imou; RTSP + ONVIF PTZ), see who's home and get notifications — with no cloud. An old phone left at home runs [Umbral Central](https://github.com/K0W415KI/Umbral-Central) as a hub, reached from anywhere through Tailscale (works behind CGNAT, no port forwarding). UI in Spanish.

## Licencia

[Apache 2.0](LICENSE). La tipografía Plus Jakarta Sans se distribuye bajo SIL Open Font License 1.1 (`FONT-LICENSE-OFL.txt`).
