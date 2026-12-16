# Prompt para seguir en la PC de escritorio (con emulador)

Copiá todo lo que está debajo de la línea en una sesión de Claude Code en la PC, dentro del clon de `K0W415KI/Umbral` (con `K0W415KI/Umbral-Central` clonado al lado).

---

Necesito terminar y certificar el release de **Umbral 2.3.0** y **Umbral Central 1.7.0**. Un QA estricto lo dio **NO APTO** y no se publica nada hasta que sea APTO. Esta PC puede correr el emulador de Android: usalo para todo lo que en el entorno anterior no se pudo probar.

## Contexto
- Repos: `K0W415KI/Umbral` (app de cada miembro, `applicationId com.jfedele.wol`) y `K0W415KI/Umbral-Central` (la Central, `com.jfedele.central`). Los dos trabajan en la rama `claude/epic-ramanujan-gc4iuw`, con los PR Umbral#10 y Umbral-Central#7 abiertos como borrador. Hacé `git fetch` y `git checkout claude/epic-ramanujan-gc4iuw` en los dos, y `git pull` antes de empezar.
- Leé primero, en Umbral:
  - `docs/invitaciones.md` y `docs/autenticacion.md`: el diseño acordado;
  - `docs/qa/informe-2.3-central-1.7.md`: el informe de QA con todos los hallazgos, cómo reproducirlos, las pruebas manuales y el criterio de salida.
  - `docs/qa/arnes/`: el arnés que levanta la Central real en la JVM (`ArnesVivoTest.kt` + `correr-arnes.sh`, con rutas del entorno anterior que vas a tener que adaptar) y los tests que hoy fallan y reproducen cada bug (`TestsQueFallanCentral.kt`, `GrupoCorruptoScratchTest.kt`, `BloqueoSinCredencialTest.kt`, `E2EContraCentralTest.kt`).
- Todo el texto de la app, los comentarios y los commits van en español rioplatense con voseo, como el resto del código. Antes de usar APIs de librerías o de Android que no estén ya en el código, consultá la documentación oficial.

## Parte 1: corregir
Corregí con un test que cubra cada uno, en este orden:
- **B1** (`MainActivity.kt`, `Pc.kt`): recreada después de morir el proceso, no pide la huella y manda `Bearer (bloqueada)`. No confiar en el `bloqueada` guardado si la clave no está en memoria (recalcular `hayQueBloquear()` en `onCreate`), y no mandar nunca `PcRepository.SIN_CLAVE` a la Central en ningún camino.
- **B2** (`MainActivity.kt`): sin bloqueo de pantalla, la app queda en «Usar huella». Detectar sin identificarse que no hay credencial o que la llave se perdió (`KeyguardManager.isDeviceSecure`, o `getKey` en null) y ofrecer «Entrar con mi usuario». Contemplar al miembro migrado que todavía no tiene usuario.
- **B3** (Central: `CentralService.kt`, `Servidor.kt`, `Pasarela.kt`): la clave fija del QR (`wolcentral://`) se saltea los permisos. **Preguntame antes de elegir**: rechazarla en la API y la pasarela desde la 1.7, o tratarla como una persona sin permisos. Documentá lo que decida.
- **M1** (`Grupo.kt`): un usuario existente se delata por el código, el mensaje o el tiempo después del bloqueo. Responder igual con usuarios existentes e inexistentes.
- **M2** (`panel.js`): con la clave del QR, el panel tiene que permitir restablecer la contraseña de un administrador.
- **M3** (`AndroidManifest.xml`): excluir las claves del respaldo de Android (`allowBackup` / reglas de respaldo) o manejar la restauración.
- **M4** (`Grupo.kt`): un grupo guardado ilegible no puede tomarse como casa vacía. Que la Central no deje entrar a nadie por `/vincular` y avise.
- **M5** (`Invitaciones.kt`, cliente HTTP de la app): con un 401, leer el cuerpo (`errorStream`) y mostrar el motivo real.

Los menores (m1–m11) van anotados en `BACKLOG.md` de cada repo, salvo que alguno sea trivial y seguro. El m11 (`autenticacion.md` se contradice) sí corregilo.

Después:
- pasá los tests de `docs/qa/arnes/` a los `src/test` de cada repo; ya tienen que pasar;
- corré las suites completas de los dos repos (`./gradlew testDebugUnitTest`, `:app:testDebugUnitTest` en la Central) y `assembleDebug`;
- los tests regeneran las capturas de `screenshots/`: no commitees cambios a capturas existentes, salvo que el cambio visual sea a propósito;
- hacé un commit por arreglo con su test, push a `claude/epic-ramanujan-gc4iuw` y actualizá la descripción de los dos PR.

## Parte 2: probar en el emulador
Creá dos AVD con imagen de Google APIs: **A** con Android 11 o posterior (API 30+) y **B** con Android 10 (API 29). Instalá los APK de debug de los dos repos.

**Red:**
- **Central:** puede correr en un tercer emulador o, más simple, con el arnés de la JVM en la PC (`ArnesVivoTest` adaptado).
- **Cómo llegan las apps:** desde los emuladores, la PC es `10.0.2.2`. Tailscale no se puede emular; las rutas que exigen Tailscale (`/vincular`) probalas con el arnés, inyectando el chequeo de IP.

**Comandos útiles:**

| Para qué | Comando |
|---|---|
| Poner PIN | `adb -s <emu> shell locksettings set-pin 1234` |
| Sacar PIN | `adb -s <emu> shell locksettings clear --old 1234` |
| Registrar una huella | Configuración › Seguridad, tocando con `adb -s <emu> emu finger touch 1` |
| Usar la huella | `adb -s <emu> emu finger touch 1` |
| «No conservar actividades» | `adb -s <emu> shell settings put global always_finish_activities 1` |
| Matar el proceso en segundo plano | `adb -s <emu> shell am kill com.jfedele.wol` |
| Abrir un enlace de invitación | `adb -s <emu> shell am start -a android.intent.action.VIEW -d "umbral://unirse?v=1&n=...&h=10.0.2.2&p=...&c=..."` |
| Probar respaldo y restauración | `adb shell bmgr` |

**Pruebas:** hacé, en A y B, las pruebas manuales 1 a 9 de la sección 4 del informe, adaptadas al emulador.
- **Rostro «débil»:** no se puede emular; dejalo anotado como pendiente para un celular real.
- **Evidencia:** sacá capturas de cada paso (`adb exec-out screencap -p > archivo.png`).
- **Accesos de la Central:** revisá en el panel o en `GET /api/v1/admin/central` que no aparezcan pedidos rechazados de los celulares.
- **Los flujos completos, de punta a punta en los emuladores:**
  1. Invitar desde A y unirse desde B con el enlace.
  2. Permisos limitados: B no ve las pestañas ni las PC o cámaras no permitidas.
  3. Entrar desde otro celular con usuario y contraseña.
  4. Recuperar la contraseña.
  5. Salir de la casa.
  6. Que los avisos lleguen con la app cerrada y bloqueada: forzá el trabajo con `adb shell cmd jobscheduler run -f com.jfedele.wol <id>` o esperá los 15 minutos.

## Parte 3: veredicto de QA
Actuá como QA estricto: si algo no se pudo probar, no es APTO. Actualizá `docs/qa/informe-2.3-central-1.7.md` con:
- cada hallazgo: corregido (commit y test) o aceptado por mí por escrito;
- los resultados en el emulador con la evidencia;
- lo que quede para un celular real;
- el veredicto nuevo.

Reglas:
- **No publiques releases ni mergees.** La Central se actualiza sola desde GitHub Releases, así que un release roto llega a la casa sin que nadie lo toque. Cuando sea APTO, avisame y lo publico yo.
- **Notas del release:** que digan que hay que actualizar la Central antes que Umbral, y desactivar el vencimiento de la clave de Tailscale de la Central.
