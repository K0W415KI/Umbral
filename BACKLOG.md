# Backlog

## Hecho
- ✅ 1.1–1.4 (WOL-Android): Wake on LAN con búsqueda en la red, Monitor del sistema, actualizaciones desde GitHub Releases con clave de firma fija, Central (encender y ver desde afuera, administración nativa, vínculo automático sin QR).
- ✅ 2.0: **Umbral**, una sola app con Equipos, Cámaras y Casa; grupo de la casa con presencia y administradores.
- ✅ 2.1: avisos por notificaciones sin nube, cámaras encontradas en la red, ícono nuevo.
- ✅ 2.2: cámaras Dahua/Imou, red de casa (router en sólo lectura), accesibilidad; 2.2.2 sin depender del límite de la API de GitHub.
- ✅ 2.3: invitaciones a la casa con rol y permisos, personas con usuario y contraseña (entrar desde otro celular, recuperación), permisos en las pestañas, clave de avisos, bloqueo con huella. Requiere Central 1.7.

## Casa: invitaciones
Diseño completo en [`docs/invitaciones.md`](docs/invitaciones.md). Requiere el cambio en la Central.
- ✅ **Invitar a alguien:** el administrador crea una invitación de un solo uso, con rol y permisos. Umbral arma el mensaje con el link de Tailscale (se comparte sólo la Central) y el enlace `umbral://unirse`. El invitado entra directo, desde cualquier lado.
- ✅ **Permisos por miembro:** qué equipos y cámaras ve, si ve el Monitor y si ve dónde están los demás. Los controla la Central, y las pestañas sin permiso no se muestran.
- ✅ **Sin invitación no se entra:** el vínculo automático desde el Wi-Fi queda sólo para el primer celular de una casa vacía.
- ✅ **Salir de la casa** por cuenta propia, y recordatorio de dejar de compartir la Central en Tailscale al sacar a alguien.
- ✅ **Personas con usuario y contraseña:** cada miembro es una persona con varios dispositivos. Entra en un celular nuevo sin pedir otra invitación y recupera la contraseña con un código. Diseño en [`docs/autenticacion.md`](docs/autenticacion.md). Falta el panel web con el usuario de cada administrador (en la Central).
- ✅ **Huella o rostro al abrir Umbral** (cada persona lo puede apagar) y siempre para administrar; la clave de avisos, que sólo lee novedades, mantiene las notificaciones en segundo plano.
- ✅ **Clave completa cifrada con la huella:** llave RSA del Keystore que sólo se usa 30 segundos después de la huella o el PIN; la de avisos, con otra llave sin requisitos. Si se saca el bloqueo de pantalla, se vuelve a entrar con usuario y contraseña.
- ⬜ **Probar en celulares reales:** huella en Android 9–10 y 11+, rostro débil y fuerte, avisos con la app bloqueada, invitado desde afuera con su propia cuenta de Tailscale.
- ⬜ **Invitado temporal** (próxima versión): acceso que vence solo (por ejemplo, alguien que cuida la casa unos días), con los mismos permisos que un miembro. Aviso a los administradores antes de que venza, y opción de extenderlo.

## Pendientes del QA de la 2.3 (menores)
Del informe [`docs/qa/informe-2.3-central-1.7.md`](docs/qa/informe-2.3-central-1.7.md). Los de la Central están en su backlog.
- ⬜ **m2:** Umbral 2.3 con una Central 1.6 y la huella prendida: los avisos en segundo plano se cortan sin avisar (la Central 1.6 no da clave de avisos). Hoy lo cubren las notas del release («actualizar primero la Central»); podría avisarlo la app.
- ✅ **m9 (2.3.1):** un enlace `umbral://unirse` sólo se abre con direcciones de casa (10/8, 172.16/12, 192.168/16), de Tailscale (100.64/10, `fd7a:115c:a1e0::/48`, `*.ts.net`) o del propio celular; las demás se descartan y, si no queda ninguna, Umbral avisa que no lo abre.
- ⬜ **m10:** `FLAG_SECURE` sólo mientras está bloqueada: la miniatura de Recientes se toma desbloqueada (cámaras, casa). Decidir si se pone siempre (impide también las capturas de pantalla).
- ✅ **n1:** sin permiso de presencia, en Casa los demás figuraban «Se conectó hace 20803 días» (el `ultimo` nulo se mostraba como 1970). Ahora dice «No sabés dónde está».
- ✅ **n2 (2.3.1):** un 5xx de la Central (por ejemplo 503 `grupo_ilegible`) ya no se muestra como «La Central no responde»: llega con su motivo, y en Casa sólo un 403 dice «todavía no es miembro». La primera carga lenta del emulador no se reprodujo en el Moto real.
- 🔶 **Central issue #10 (2.3.2):** sacar o revocar el último dispositivo de una persona (ficha en Casa y *Administrar la Central*) avisa que se queda sin dispositivos y ofrece sacarla; si administra, lo advierte. Probado el 22/12/2026 en emulador con la Central 1.7.2 y los APK de release (informe en el repo de la Central, `docs/qa/informe-1.7.2-umbral-2.3.2.md`): la ficha de Casa y *Administrar la Central*. La ficha de una persona (`MiembroDialog`) no se puede dibujar en Robolectric (agota la memoria midiendo texto, también antes de este cambio): se prueba la confirmación sola.
- ✅ **QA-3 (2.3.2).** A quien nombran administrador desde el panel o la pantalla de la Central no le llegaba el aviso: Umbral no muestra las novedades que hablan de uno mismo. `rol_cambiado` se muestra igual y va al canal de Casa.
- ✅ **QA-4 (2.3.2).** En las confirmaciones de sacar o revocar el último dispositivo, con un nombre largo «Cancelar» quedaba encimado con «Sacar a … de la casa». Los tres botones van en una columna. La lista de *Celulares vinculados* muestra también cuándo se vinculó cada uno, y su texto ya no dice que las apps se vinculan solas.
- ⬜ **QA-7.** *Celulares vinculados* no marca cuál es «este celular»: con dos registros del mismo modelo se distinguen sólo por vinculado y último uso. Marcarlo, y advertir antes de revocarlo.
- ⬜ **QA-8.** Si en *Administrar la Central* se entró con una cuenta (y no con la clave del celular) y se saca a la persona dueña de esa cuenta, después dice «La sesión venció o la contraseña cambió». Avisarlo antes, como hace el panel («Sos vos: este panel se cierra»).
- ✅ **m7:** sacar un dispositivo propio pide la huella, como el resto de lo que se administra.
- ✅ **m11:** `docs/autenticacion.md` ya no se contradice (huella nueva: sigue andando; sin biometría ni bloqueo: no pide nada al abrir).

## Red y equipos de la casa
Requiere el cambio en la Central (ver su backlog).
- ⬜ **Estado de los equipos de la casa (TV, decos):** ver si están prendidos, apagados o en espera, y recibir avisos («La tele del living quedó prendida»). La Central lo averigua sólo mirando la red, sin cambiar nada en los equipos. Lleva un permiso propio, como las PC y las cámaras. Hay que probar marca por marca qué se puede saber: muchos equipos en espera siguen conectados al Wi-Fi.
- ⬜ **Datos de los dispositivos conectados:** en *Red de casa*, una ficha por dispositivo:
  - IP, MAC y fabricante;
  - cable o Wi-Fi, con banda y señal;
  - desde cuándo está conectado y cuándo se vio por última vez;
  - qué servicios anuncia.

  Se le puede poner nombre y dueño a cada uno y marcar los conocidos, así el aviso de equipo nuevo salta sólo con los desconocidos. Sólo administradores.

## Monitor del sistema
- ⬜ **Acciones desde el celular:** modo eficiencia, cerrar el programa que satura, apagar y suspender la PC. Requiere el cambio en el Monitor: confirmación, registro y una clave de escritura aparte.
- ⬜ Probar el escaneo de QR en un celular sin Google Play Services (hoy queda la cámara del sistema como alternativa).

## App
- ⬜ La búsqueda de actualizaciones corre al abrir la app; podría revisar también al volver desde segundo plano (como mucho una vez por día).
- ⬜ **Avisos más rápidos:** hoy llegan cada 15 minutos (lo mínimo de Android sin nube). Mientras la app está abierta podrían revisarse más seguido.
- ⬜ **Luces y enchufes Tuya:** pestaña o tarjeta para prenderlos y apagarlos a través de la Central (ver el backlog de Umbral Central).
- ⬜ **Inglés:** la app y el README están en español; traducir los textos a recursos para sumar inglés.
