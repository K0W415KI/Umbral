# Backlog

## Hecho
- ✅ 1.1–1.4 (WOL-Android): Wake on LAN con búsqueda en la red, Monitor del sistema, actualizaciones desde GitHub Releases con clave de firma fija, Central (encender y ver desde afuera, administración nativa, vínculo automático sin QR).
- ✅ 2.0: **Umbral**, una sola app con Equipos, Cámaras y Casa; grupo de la casa con presencia y administradores.
- ✅ 2.1: avisos por notificaciones sin nube, cámaras encontradas en la red, ícono nuevo.
- ✅ 2.2: cámaras Dahua/Imou, red de casa (router en sólo lectura), accesibilidad; 2.2.2 sin depender del límite de la API de GitHub.

## Casa: invitaciones
Diseño completo en [`docs/invitaciones.md`](docs/invitaciones.md). Requiere el cambio en la Central.
- ⬜ **Invitar a alguien:** el administrador crea una invitación de un solo uso, con rol y permisos. Umbral arma el mensaje con el link de Tailscale (se comparte sólo la Central) y el enlace `umbral://unirse`. El invitado entra directo, desde cualquier lado.
- ⬜ **Permisos por miembro:** qué equipos y cámaras ve, si ve el Monitor y si ve dónde están los demás. Los controla la Central, y las pestañas sin permiso no se muestran.
- ⬜ **Sin invitación no se entra:** el vínculo automático desde el Wi-Fi queda sólo para el primer celular de una casa vacía.
- ⬜ **Salir de la casa** por cuenta propia, y recordatorio de dejar de compartir la Central en Tailscale al sacar a alguien.
- ⬜ **Personas con usuario y contraseña:** cada miembro es una persona con varios dispositivos. Entra en un celular nuevo sin pedir otra invitación, recupera la contraseña con un código, y los administradores entran al panel web con su propio usuario (se elimina la cuenta única). Diseño en [`docs/autenticacion.md`](docs/autenticacion.md).
- ⬜ **Huella o rostro al abrir Umbral** (cada persona lo puede apagar) y siempre para administrar. La clave completa queda protegida por biometría en el Keystore, y otra clave de avisos, que sólo lee novedades, mantiene las notificaciones en segundo plano.
- ⬜ **Invitado temporal** (próxima versión): acceso que vence solo (por ejemplo, alguien que cuida la casa unos días), con los mismos permisos que un miembro. Aviso a los administradores antes de que venza, y opción de extenderlo.

## Monitor del sistema
- ⬜ **Acciones desde el celular:** modo eficiencia, cerrar el programa que satura, apagar y suspender la PC. Requiere el cambio en el Monitor: confirmación, registro y una clave de escritura aparte.
- ⬜ Probar el escaneo de QR en un celular sin Google Play Services (hoy queda la cámara del sistema como alternativa).

## App
- ⬜ La búsqueda de actualizaciones corre al abrir la app; podría revisar también al volver desde segundo plano (como mucho una vez por día).
- ⬜ **Avisos más rápidos:** hoy llegan cada 15 minutos (lo mínimo de Android sin nube). Mientras la app está abierta podrían revisarse más seguido.
- ⬜ **Luces y enchufes Tuya:** pestaña o tarjeta para prenderlos y apagarlos a través de la Central (ver el backlog de Umbral Central).
- ⬜ **Inglés:** la app y el README están en español; traducir los textos a recursos para sumar inglés.
