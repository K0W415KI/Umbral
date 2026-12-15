# Backlog

## Monitor del sistema
- ✅ 1.1 — Ver estado, métricas e incidentes de la PC (sólo lectura, QR de vinculación).
- ⬜ **Acciones desde el celular:** modo eficiencia, cerrar el programa que satura, apagar y suspender la PC. Requiere el cambio en el Monitor (tanda 7.1 de su backlog): confirmación, registro y una clave de escritura aparte.
- ⬜ **Avisos en el celular** cuando se abre un incidente. Opciones: consulta periódica con WorkManager (mínimo cada 15 min, sin nube) o push (necesita un servidor/Firebase).
- ⬜ Probar el escaneo en un celular sin Google Play Services (hoy queda la cámara del sistema como alternativa).

## Central
- ✅ 1.3 — Encender y ver la PC desde afuera a través de la Central (Tailscale).
- ✅ 1.3 — Módulo nativo para administrar la Central (usuario y contraseña).
- ✅ 1.4 — Vínculo automático sin QR (NSD + `/api/v1/vincular`) y cámaras, celulares vinculados y actualizaciones en el módulo.
- ⬜ **Probar encender la PC apagada desde afuera** (datos móviles + Tailscale). Si no arranca: mirar en Administrar la Central › Últimos accesos si llegó el `POST …/encender`.
- ⬜ **Probar el vínculo automático** en un celular sin vincular (o reinstalando WOL): en casa, con Wi-Fi y Tailscale, tiene que vincularse solo.
- ⬜ **Pasar el Edge a clave propia:** hoy sigue con la clave del QR. Si la Central responde 401, re-vincular solo una vez (como hace la app Cámaras) y después cambiar la clave del QR desde el panel.

## App
- ✅ 1.2 — Actualizar desde la app (GitHub Releases, clave de firma fija). Ojo: anduvo recién desde que el repo es público (2026-12-14); antes la API respondía 404.
- ⬜ La búsqueda de actualizaciones corre sólo al abrir la app desde cero; podría revisar también al volver desde segundo plano (como mucho una vez por día).
