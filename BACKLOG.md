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
- ⬜ **m9:** un enlace `umbral://unirse` puede apuntar a cualquier host, y el usuario y la contraseña viajan por HTTP a donde diga. Aceptar sólo IP de Tailscale (`100.64.0.0/10`), de la red privada y nombres `*.ts.net`, y avisar antes de reemplazar el vínculo con otra casa.
- ⬜ **m10:** `FLAG_SECURE` sólo mientras está bloqueada: la miniatura de Recientes se toma desbloqueada (cámaras, casa). Decidir si se pone siempre (impide también las capturas de pantalla).
- ✅ **n1:** sin permiso de presencia, en Casa los demás figuraban «Se conectó hace 20803 días» (el `ultimo` nulo se mostraba como 1970). Ahora dice «No sabés dónde está».
- ⬜ **n2:** en el emulador, la pestaña Casa dijo «La Central no responde» en la primera carga recién vinculado; con «Actualizar» anduvo. En el Moto real cargó bien al primer intento, así que probablemente fue la carga de los emuladores. Aparte de eso, `Central.request` toma cualquier código inesperado (500, 503 `grupo_ilegible`) como «no responde»: conviene mostrar «La Central tuvo un problema» en esos casos.
- 🔶 **Central issue #10 (2.3.2):** sacar o revocar el último dispositivo de una persona (ficha en Casa y *Administrar la Central*) avisa que se queda sin dispositivos y ofrece sacarla; si administra, lo advierte. Falta probarlo en el emulador con la Central 1.7.2 (guion en el PR de la Central). La ficha de una persona (`MiembroDialog`) no se puede dibujar en Robolectric (agota la memoria midiendo texto, también antes de este cambio): se prueba la confirmación sola.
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
