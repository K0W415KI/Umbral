**Veredicto (re-QA del 16/12/2026): APTO, con excepciones aceptadas por escrito por el usuario.**

Los 3 bloqueantes y los 5 mayores están corregidos, cada uno con su test. También se corrigieron los problemas que aparecieron durante el re-QA: B1 bis, B2 bis y el APK de release de Umbral, que no compilaba. Las suites están en verde.

Pruebas:
- **Release:** la migración desde la 1.6.2 anda con los APK de release (R8 y la clave fija).
- **Emuladores:** las pruebas manuales salieron en Android 9, 10, 11 y 14.
- **Celular real:** en un Moto con Android 16 salieron 1.1, 1.2, 1.4, 2, 5 y 6, con el Keystore por hardware.

Excepciones aceptadas por el usuario el 16/12/2026:
- Android 9 y 10 en emulador en lugar de celulares;
- la prueba 1.3 (rostro débil);
- la prueba 3 en el celular real;
- **la prueba 7 (invitado real por Tailscale)**.

Los riesgos que eso deja están en la sección 0.5 bis. **Orden de publicación** (sección 0.6): primero la Central, ver que la de la casa se actualice y migre bien, y recién después Umbral.

# Informe de QA: Umbral 2.3.0 y Umbral Central 1.7.0

## 0. Re-QA del 16/12/2026 (PC de escritorio con emulador)

- **Código probado:** Umbral `fbe76a4` y Central `96e3de6`, rama `claude/epic-ramanujan-gc4iuw` en los dos repos (PR K0W415KI/Umbral#10 y K0W415KI/Umbral-Central#7).
- **Emuladores** (imágenes Google APIs x86_64, con WHPX):
  - **A:** `UmbralA_API30`, Android 11 (API 30), PIN y huella;
  - **B:** `UmbralB_API29`, Android 10 (API 29), PIN y huella.
- **Central:** la Central real en la JVM de la PC (`ArnesVivoTest`, que no se commitea; lo levanta `build/correr-arnes.sh` en el repo de la Central). Escucha en 48812 (casa), 48813 (Tailscale) y 48814 (pasarela), y anuncia `10.0.2.2` (la PC vista desde el emulador) y `127.0.0.1`. Arranca con los datos de una 1.6: Juan (administrador) y Mamá, migrados, y la cuenta única del panel.
- **Lo que se armó para probar** (sólo en esta PC, nada de esto está en los repos):
  - **Tailscale:** no se puede emular. Umbral sólo comprueba que el paquete `com.tailscale.ipn` esté instalado, así que se instaló en los dos emuladores un APK vacío con ese nombre.
  - **Puerto de entrada:** «Entrar con tu usuario» usa el puerto por defecto (47812), y se reenvió 47812 → 48813 en la PC.
  - **Migración:** el vínculo de Juan se cargó en A como lo dejaba la 2.2 (clave en claro, con `run-as`) para probar que la 2.3 lo migra.
- **Evidencia:** [`docs/qa/evidencia/`](evidencia/). Cada paso tiene una captura (`.png`) y el texto de la pantalla (`.txt`, con `uiautomator dump`).
  - Las pantallas con `FLAG_SECURE` (la de bloqueo y la huella) salen en negro: de esas queda sólo el `.txt`, y que no se puedan capturar es justamente lo que se pide.
  - El prefijo de cada archivo es el emulador (A o B). Después va la prueba: `pN` es la prueba manual N de la sección 4 y `fN` el flujo completo N.

### 0.1 Estado de cada hallazgo

| # | Estado | Commit | Test |
|---|---|---|---|
| B1 | **Corregido.** No se confía en el `bloqueada` guardado si el proceso es otro. `Central` no manda nunca `SIN_CLAVE`: devuelve `CentralResult.Bloqueada` sin pedir nada. | Umbral `0ec0680` | `RecreadaTest` (4); `E2EContraCentralTest.f_` contra la Central viva |
| B1 bis | **Corregido** (lo encontró el emulador). Con «No conservar actividades», Android destruye la Activity sin matar el proceso, y la regla de los 5 minutos se perdía: no volvía a pedir la huella nunca. | Umbral `edbda5d` | `RecreadaTest.recreadaEnElMismoProcesoDespuesDeCincoMinutosPideLaHuella` |
| B2 | **Corregido.** Sin pedir identificarse, detecta que falta el bloqueo de pantalla (`isDeviceSecure`) o que la llave no existe (`getKey` en null) y ofrece «Entrar con mi usuario». Al miembro migrado sin usuario le dice que necesita una invitación nueva. | Umbral `0ec0680` | `BloqueoSinCredencialTest` (4) |
| B2 bis | **Corregido** (lo encontró el emulador). Sin PIN y con una huella todavía registrada, al volver a entrar la clave nueva se cifraba con la llave protegida perdida. Resultado: «Entrar con mi usuario» en cada apertura. | Umbral `30f70fc` | `BloqueoSinCredencialTest` (2 más) |
| B3 | **Corregido.** Decisión del usuario: **la clave de celulares del QR se rechaza** en la API (401 `clave`) y en la pasarela (`ERROR clave`), igual que una desconocida. La de administración del QR sirve sólo para el panel y no tiene permisos de persona. Umbral deja de aceptar `wolcentral://`, y ni la Central ni el panel muestran más ese QR. Está documentado en `docs/autenticacion.md` y en el README de la Central. | Central `f0ba809`, Umbral `0beb2cd` | `HallazgosQaTest.laClaveDelQrNoSaltaLosPermisos`, `laClaveCelularDelQrDa401…`; `QrDeLaCentralTest` |
| M1 | **Corregido.** Con usuario bloqueado, inexistente o con la contraseña mala, la respuesta es la misma: 401 `credenciales`, con el mismo texto y el mismo PBKDF2 (contra un hash ficticio si el usuario no existe). | Central `a23c261` | `HallazgosQaTest` (2, el del tiempo con las 120 000 iteraciones reales) |
| M2 | **Corregido.** Con `#clave=`, el panel ofrece «Restablecer la contraseña de un administrador». | Central `c522a37` | `HallazgosQaTest` (2); probado en el navegador contra la Central viva |
| M3 | **Corregido.** `wol.xml` y `camaras_modulo.xml` quedan fuera del respaldo (`fullBackupContent` y `dataExtractionRules`). Un texto restaurado que no se puede leer se trata como llave perdida. | Umbral `cb11a8a` | `RespaldoTest` (3) |
| M4 | **Corregido.** Con el grupo ilegible no se reconoce a nadie y no se escribe nada encima. Se guarda una copia en `grupoIlegible`, y `/vincular` y el panel responden 503 `grupo_ilegible`, que el panel muestra como problema grave. Queda en el backlog de la Central cómo salir de ese estado. | Central `7302a96` | `GrupoIlegibleTest` |
| M5 | **Corregido.** Sin modo «streaming» en los pedidos sin clave, y `Http.leer` lee siempre el cuerpo del error. | Umbral `a44a15f` | `MotivoDelRechazoTest` (3), `E2EContraCentralTest.b_`/`c_`, y en los dos emuladores |
| m6 | Corregido: el texto desapareció con M1. | Central `a23c261` | — |
| m7 | Corregido: «Sacar» en «Mis dispositivos» pide la huella. | Umbral `f832138` | Emulador A (`A-17`) |
| m11 | Corregido: `autenticacion.md` ya no se contradice (huella nueva: sigue andando). | Umbral `f832138` | Emulador A y B (prueba 2) |
| m1, m3, m4, m5, m8 | Quedan para la versión siguiente, en el `BACKLOG.md` de la Central. | Central `96e3de6` | — |
| m2, m9, m10 | Quedan para la versión siguiente, en el `BACKLOG.md` de Umbral. m2 lo cubren las notas del release. | Umbral `f832138` | — |
| n1 (nuevo) | **Corregido.** Sin permiso de presencia, los demás figuraban «Se conectó hace 20803 días» (el `ultimo` nulo se mostraba como 1970). Ahora dice «No sabés dónde está». | Umbral `0f2e6ce` | `CasaTest.sinPermisoDePresenciaNoInventaUnaFecha` |
| n2 (nuevo) | Menor, en el backlog. En el emulador, la pestaña Casa dijo dos veces «La Central no responde» en la primera carga, recién vinculado, y con «Actualizar» anduvo. En el Moto real cargó bien al primer intento (`M-03`): probablemente fue la carga de los emuladores. | — | Emulador A y B; Moto |

**Suites:**
- Umbral `testDebugUnitTest`: 130 tests, 0 fallan. Hay 6 salteados: el E2E, que sólo corre con la Central viva. Con la Central viva, el E2E pasa 6 de 6.
- Central `:app:testDebugUnitTest`: 140 tests, 0 fallan. Hay 1 salteado: el arnés, que sólo corre con `ARNES_VIVO=1`.
- `assembleDebug` compila en los dos repos.
- No se commitearon cambios a `screenshots/`: las capturas cambiaron sólo por cómo dibuja esta PC.

### 0.2 Pruebas manuales en los emuladores

| Prueba (sección 4) | A, Android 11 | B, Android 10 |
|---|---|---|
| 1.1 «Usar huella» abre | ✅ `A-01`, `A-02` | ✅ `B-12` |
| 1.2 Apagar «Pedir huella al abrir»: abre sin pedir nada (la clave pasa a `s1:`) | ✅ `A-10`, `A-11` | ✅ `B-19` |
| 1.3 Rostro «débil» con PIN de respaldo | — (Android 11 no lo ofrece) | ⏳ **No se puede emular** |
| 1.4 6 minutos en segundo plano, mismo proceso: pide la huella | ✅ `A-23` (pid 9478 antes y después) | ✅ `B-24` (pid 16895) |
| 2 Huella nueva: abre con ella sin pedir la contraseña | ✅ `A-20`, `A-21` | ✅ `B-23` |
| 3 Sacar el PIN: «Entrar con mi usuario»; vuelve a entrar y no queda en círculo | ✅ `A-27`, `A-28`, `A-30` (círculo: `A-29`, corregido como B2 bis) | ✅ `B-25`, `B-26` |
| 3b PIN puesto de nuevo: desbloquea con el PIN y la clave vuelve a `p1:` con una llave nueva | ✅ `A-31` | — |
| 4 401: código cambiado → «La invitación no es válida…» | (por E2E) | ✅ `B-03` |
| 4 401: contraseña mala → «Usuario o contraseña incorrectos.» | ✅ `A-14` | ✅ `B-05` |
| 5 «No conservar actividades», volver enseguida desde Recientes: sigue abierta (regla de los 5 minutos) | ✅ `A-24` | ✅ `B-12` |
| 5 Proceso matado en segundo plano, volver desde Recientes: pide la huella | ✅ `A-25` | ✅ `B-13` |
| 6 Avisos con la app cerrada (proceso matado) y el celular bloqueado | ✅ `A-26`: «Entraste desde un dispositivo nuevo», un solo pedido, con la clave de avisos | ✅ `B-14`: «Hubo intentos fallidos…», un solo pedido, con la clave de avisos |
| 7 Invitado real por Tailscale | ⏳ **No se puede emular** | ⏳ |
| 8 Respaldo y restauración (`bmgr`, transporte local) | ✅ `A-12`, `A-13`: van `bloqueo.xml` y `avisos.xml`, no va `wol.xml`; restaurado, sin casa | ✅ `B-20`, `B-21`. Además, una clave restaurada sin su llave ofrece entrar sin pedirle nada a la Central: `B-22` |
| 9 Recientes con la app abierta | ⚠️ se ve el contenido (m10, en el backlog): `A-22` | ⚠️ `B-11` |

**Cómo se forzaron los tiempos:**
- **1.4:** se adelantó 6 minutos el reloj del emulador.
- **6:** WorkManager no deja correr un trabajo periódico antes de su horario («executed before schedule»):
  - en B, el aviso llegó solo, en la corrida de las 11:05, con la app matada y la pantalla apagada;
  - después, en A y en B, se adelantó el reloj 17 minutos y se forzó el trabajo con `cmd jobscheduler run -f`.

### 0.3 Flujos de punta a punta

1. ✅ **Invitar desde A y unirse desde B con el enlace:**
   - Juan, migrado desde la 2.2, crea su usuario (`A-03`…`A-05`);
   - la clave queda `p1:` y la de avisos `s1:`, sin nada en claro;
   - invita a «Tia Nona» (`A-06`…`A-08`);
   - B abre el enlace con `am start` y se une (`B-02`, `B-06`, `B-07`).
2. ✅ **Permisos limitados** (sólo la Notebook, sin cámaras, sin Monitor y sin presencia): B ve sólo la Notebook, sin la pestaña Cámaras y sin dónde están los demás (`B-07`, `B-08`).
3. ✅ **Entrar con usuario y contraseña desde un celular sin datos:**
   - A, después de restaurar un respaldo, vuelve a entrar y trae las PC (`A-15`);
   - en «Mis dispositivos» aparece el anterior y se saca con huella (`A-16`…`A-18`).
4. ✅ **Recuperar la contraseña:**
   - Juan genera el código desde A (`A-19`);
   - B, con los datos borrados, usa «Olvidé mi contraseña», elige una nueva y entra con sus permisos (`B-15`, `B-16`).
5. ✅ **Salir de la casa** (`B-17`, `B-18`): las tres claves de Tía pasan a dar 401, y B no vuelve a pedirle nada a la Central.
6. ✅ **Avisos con la app cerrada y bloqueada:** ver la prueba 6.
7. ✅ **Panel** (navegador contra la Central viva):
   - con `#clave=<clave de administración>` aparece «Restablecer la contraseña de un administrador» y anda (M2);
   - `/sesion` con un usuario existente y la contraseña mala, y con uno inexistente, contesta lo mismo (M1).

**Accesos de la Central:** el arnés anota cada credencial que llega y el rol con que se la reconoció (`null` = rechazada).
- En toda la sesión de emuladores no hubo ni un pedido rechazado de los celulares. Los únicos `null` son los `curl` de control de QA después de «Salir de la casa».
- Ningún pedido llevó `(bloqueada)`.

### 0.3 bis Celular real: Moto Edge 60 Fusion (Android 16, huella, rostro y PIN)

- **Instalación:** es el celular de uso diario del usuario, con Umbral 2.2.2 de verdad. Para no tocarla, se instaló al lado una Umbral 2.3 de prueba con otro paquete (`com.jfedele.wol.qa`, compilada con un script de Gradle que no está en el repo).
- **Conexión:** por USB a la Central de prueba de la PC (`adb reverse`). La huella la puso el usuario en cada paso.

| Prueba | Resultado |
|---|---|
| Migración desde la 2.2: el vínculo con la clave en claro, al abrir con huella, queda con la clave cifrada por la llave protegida (`p1:`) | ✅ `M-01`, `M-02` |
| **Keystore por hardware:** cerrar, abrir, huella. La clave protegida se descifra (RSA-OAEP con MGF1 SHA-1) y la Central la reconoce como DISPOSITIVO | ✅ `M-04` |
| Crear el usuario (pide la huella) | ✅ `M-03` |
| Rostro débil en Android 16: con la cara configurada, el cartel ofrece sólo huella o PIN | ✅ `M-01` |
| 1.2 Apagar «Pedir huella al abrir»: abre sin pedir nada (`s1:`); al prenderla de nuevo vuelve a `p1:` | ✅ `M-05` |
| 1.4 6 minutos y 20 segundos en segundo plano, mismo proceso (pid 29320): pide la huella | ✅ `M-08` |
| 5 (B1) Proceso matado: Android recrea la Activity con «desbloqueada» guardado (`guardado=false`) en un proceso nuevo, y Umbral pide la huella sin pedirle nada a la Central | ✅ `M-09` |
| 6 Avisos con la app cerrada: el trabajo corrió a las 19:04:40, hizo un pedido con la clave de avisos y llegó «Entraste desde un dispositivo nuevo». El usuario había desbloqueado la pantalla del celular a las 19:01:29: con la pantalla bloqueada se probó en los cuatro emuladores | ✅ `M-10` |
| 2 Huella nueva (la registró el usuario): abre con ese dedo sin pedir la contraseña | ✅ `M-12` |
| 3 Sacar el PIN | **Excepción aceptada por el usuario (16/12/2026):** en un celular de uso diario borra las huellas y puede sacar las tarjetas de Wallet. Salió bien en los cuatro emuladores (Android 9, 10, 11 y 14) |
| 8 Respaldo | No se hizo en el Moto, para no tocar su configuración de respaldo. Está probado en Android 9, 10, 11 y 14 |

**Observación no reproducida.** En una corrida, la Umbral de prueba se abrió con la casa sin pedir la huella. Con una compilación de diagnóstico, que no se commiteó y anotaba cada arranque, se repitió cuatro veces: arranque en frío, con el proceso matado, con la pantalla bloqueada y con el diálogo de permiso encima. En las cuatro se bloqueó (`estado=LISTA … bloqueada=true`). La explicación más probable es el procedimiento de prueba: el vínculo se escribió con `run-as` por debajo de una instancia que seguía viva y abierta sin casa, y el `am start` siguiente le llegó a esa misma instancia («delivered to currently running top-most instance»). En uso real, el vínculo sólo lo guarda la propia app al unirse o al entrar con la contraseña.

### 0.3 ter APK de release (R8 y clave fija) y migración desde la 1.6.2, en emuladores

Las pruebas anteriores usaban los APK de debug. Los de release pasan por R8 y se firman con la clave fija (`wolFirma`, que está en esta PC).
- **Umbral 2.3.0 de release no compilaba.** `lintVitalRelease` fallaba con `InvalidFragmentVersionForActivityResult`: `biometric:1.1.0` trae `fragment 1.2.5`, y `registerForActivityResult` (el PIN cuando la huella no libera la llave) necesita 1.3.0 o posterior para recibir el resultado.
  - Se corrigió con `androidx.fragment:fragment-ktx:1.8.5` (commit `d00a1bc`). El chequeo de lint del release es la guarda.
- **Firmas:** Umbral 2.3.0 (`versionCode` 14) y la Central 1.7.0 (`versionCode` 14) salen firmadas con el mismo certificado que la Central de la casa (`19bee72e…`), y los `versionCode` son mayores que los de la 2.2.2 y la 1.6.2 (13).
- **Migración real**, en el emulador C (Android 14, PIN y huella), con los mismos APK que se publicarían:
  - la Central 1.6.2 es el APK sacado de la Central de la casa;
  - Umbral 2.2.2 se compiló de release desde su tag.

| Paso | Resultado |
|---|---|
| Central 1.6.2 con una casa (Juan administrador, Mamá, una PC) y Umbral 2.2.2 de Juan andando | ✅ `C-01` |
| Actualizar la Central a 1.7.0 encima, sin abrirla: vuelve a atender sola en 5 s | ✅ |
| Migración: Juan y Mamá pasan a ser personas sin usuario, Juan sigue administrando, sus claves de la 1.6 andan y la PC sigue | ✅ (API) |
| B3: la clave de celulares del QR de esa Central da 401; la de administración no ve equipos | ✅ (API) |
| Umbral 2.2.2 sigue andando con la Central 1.7.0 | ✅ `C-02` |
| Actualizar Umbral a 2.3.0 encima: pide la huella, abre, la clave pasa a `p1:` y consigue su clave de avisos | ✅ `C-03`, `C-04` |
| Crear el usuario e invitar, con huella | ✅ `C-05`, `C-06` |
| Unirse con el enlace desde otro emulador (A, Android 11) con Umbral 2.3.0 de release | ✅ `C-07` |
| Proceso muerto: al volver pide la huella | ✅ `C-09` |
| **Respaldo en Android 14** (`dataExtractionRules`): va `avisos.xml`, no va `wol.xml`; restaurado, no hay `wol.xml` | ✅ `C-08` |
| Una clave restaurada sin su llave ofrece «Entrar con mi usuario» | ✅ `C-10` |
| Panel de la 1.7.0 de release: carga; `/sesion` entra con la contraseña buena y contesta igual con la mala o un usuario inexistente | ✅ (API) |

Queda sin probar la actualización automática de la Central desde GitHub Releases (`Actualizador`): necesita un release publicado. Al publicar, hay que mirar que la Central de la casa pase sola de 1.6.2 a 1.7.0.

### 0.3 quater Android 9 en emulador, con el APK de release

**Aceptación del usuario (16/12/2026, por escrito en la sesión):**
- Para el criterio 5, el emulador reemplaza al «celular con Android 9 o 10»: B con Android 10 y D (`UmbralD_API28`) con Android 9.
- **Excepción aceptada:** la prueba 1.3 (rostro débil), que no se puede emular.
  - Su camino se cubre con `PinAparteTest`: la biometría da OK, la llave sigue cerrada, Umbral pide el PIN aparte y el resultado vuelve. Sin `androidx.fragment` 1.3.0 o posterior, los dos tests fallan.
  - El rostro débil en un celular real queda sin probar.

Emulador D (Android 9, PIN y huella), con Umbral 2.3.0 de release contra la Central viva del arnés. Se unió «Abuela», con sólo la Notebook, sin presencia y sin cámaras.

| Prueba | Resultado |
|---|---|
| 4a Código cambiado → «La invitación no es válida…» | ✅ `D-01` |
| Unirse con permisos limitados; la clave queda `p1:` | ✅ `D-02` |
| 1.1 Huella: abre (Keystore de Android 9, `setUserAuthenticationValidityDurationSeconds`) | ✅ `D-03`, `D-04` |
| 1.2 Apagar la huella: abre sin pedir nada (`s1:`); al prenderla, `p1:` | ✅ `D-05` |
| 1.4 6 minutos, mismo proceso: pide la huella | ✅ `D-06` |
| 2 Huella nueva: abre con ella | ✅ `D-09` |
| 5 Volver enseguida: sigue abierta; proceso matado: pide la huella; sin rechazos | ✅ `D-07`, `D-08` |
| 6 Avisos con la app cerrada y bloqueada: un pedido, con la clave de avisos («Hubo intentos fallidos…») | ✅ `D-10` |
| 8 Respaldo (`adb backup`, que en Android 9 aplica `fullBackupContent`): va `bloqueo.xml`, no va `wol.xml` | ✅ `D-11` |
| 3 Sacar el PIN: «Entrar con mi usuario»; volver a entrar; reabrir sin círculo | ✅ `D-12`, `D-14` |
| 4b Contraseña mala → «Usuario o contraseña incorrectos.» | ✅ `D-13` |
| Recuperar la contraseña con un código y entrar | ✅ `D-15` |

**Notas de la corrida:**
- **M1 con la contraseña buena:** después de los 5 intentos de la prueba 6, el usuario quedó bloqueado. Con la contraseña buena, `/entrar` contestó lo mismo que con una mala, que es lo que pide M1. Se siguió con un código de recuperación.
- **Respaldo:** en Android 9, `bmgr fullbackup` no respalda una app detenida (`force-stop`), por eso se usó `adb backup` con la app abierta.
- **Volcado de pantalla:** en Android 9, `uiautomator` a veces no actualiza el volcado. Donde hizo falta, la evidencia es la captura.

### 0.4 Lo que queda para un celular real

(Todo lo que sigue quedó cubierto o aceptado como excepción; ver la sección 0.5 bis.)

Con esto el veredicto pasa a APTO: las pruebas 1.3 y 7 bien en un celular con Android 11 o posterior y en uno con Android 9 o 10, más los puntos que siguen.
- **1.3, rostro «débil»** (Android 9 o 10): excepción aceptada por el usuario; si aparece un celular así, probarla igual.
- **7, invitado real por Tailscale**, completa:
  - compartir la Central con otra cuenta de Tailscale;
  - abrir el enlace desde WhatsApp;
  - unirse fuera del Wi-Fi;
  - pasarela y encender;
  - la IP `100.x` en el tailnet del invitado;
  - «en casa» con Tailscale prendido.
- **Keystore por hardware:** bien en el Moto (sección 0.3 bis). La 3 (sacar el PIN) en un celular real es una excepción aceptada.
- **n2:** fijarse si la primera carga de Casa dice «La Central no responde».
- **Migración real de la Central de la casa** (SM-A055M, Android 14, Central 1.6.2): por decisión del usuario, no se tocó.
  - La 1.6.2 está firmada con la clave fija de los releases. Un APK de debug sale con otro certificado y no se puede instalar encima sin borrar los datos de la casa.
  - El de release, compilado en esta PC con `wolFirma`, tiene el mismo certificado. La migración con esos APK se probó en un emulador (sección 0.3 ter).
  - La primera actualización real 1.6.2 → 1.7 hay que revisarla en ese celular: personas migradas, Juan administrador y las claves viejas andando.
  - Ese celular no tiene lector de huellas, sólo rostro débil.

### 0.5 Criterio de salida (sección 5)

| Punto | Estado |
|---|---|
| 1. B1, B2 y B3 corregidos con test | ✅ |
| 2. M1 a M5 corregidos | ✅ (los cinco) |
| 3. Los tests de `docs/qa/arnes/` pasan y están en los repos | ✅ Central: `HallazgosQaTest` y `GrupoIlegibleTest`. Umbral: `BloqueoSinCredencialTest`, `RecreadaTest` y `E2EContraCentralTest`, que se saltea sin la Central viva y pasa 6 de 6 con ella. |
| 4. Suites en verde y `assembleDebug` | ✅ Umbral 130 y Central 140 |
| 5. Pruebas manuales 1 a 7 en un celular con Android 11 o posterior y en uno con Android 9 o 10 | ✅ con excepciones aceptadas (sección 0.5 bis). Antes: ⏳ **Android 9 y 10:** en emulador, aceptado por el usuario; salen todas, con la 1.3 como excepción aceptada (sección 0.3 quater). **Android 11 o posterior (Moto real):** salieron 1.1, 1.2, 1.4, 2, 5 y 6 y el rostro; la 3 es una excepción aceptada por el usuario. **La 7 falta en todos.** |
| 6. Notas del release | ✅ Borrador abajo |

### 0.5 bis Excepciones aceptadas y riesgos que quedan

Las aceptó el usuario por escrito en la sesión del 16/12/2026.

| Excepción | Por qué | Riesgo que queda |
|---|---|---|
| Android 9 y 10 en emulador | No hay un celular así | Diferencias de algún fabricante en el Keystore o en la biometría de esas versiones |
| 1.3 Rostro débil | No se puede emular | El PIN aparte está cubierto por `PinAparteTest` (y por el arreglo de `androidx.fragment`). Falta verlo con un rostro débil real |
| 3 Sacar el PIN en el celular real | Borra las huellas y quizás las tarjetas de Wallet del celular de uso diario | Salió en los cuatro emuladores; en un celular real, Android además borra las huellas, caso que el código contempla (B2 bis) |
| **7 Invitado real por Tailscale** | El usuario no tiene otra cuenta de Tailscale | Ver abajo |

**Prueba 7.** La documentación de Tailscale (*Share a machine with another user*) dice:
- **Cuarentena:** la máquina compartida *«puede recibir conexiones pero no iniciarlas»*. En Umbral siempre inicia el celular (API, avisos y pasarela de video), así que no debería afectar. No se probó.
- **IP en el tailnet del invitado:** *«normalmente»* es la misma, pero si está ocupada allá se le asigna otra. A las máquinas compartidas se llega por su nombre `<equipo>.<tailnet>.ts.net`.
  - El enlace de invitación trae sólo la IP (menor m5). Si la IP cambia, el invitado ve «La Central no responde» al unirse y no tiene cómo seguir.
  - m5 sube de prioridad en el backlog de la Central: sumar el nombre MagicDNS al enlace.
- **Primera invitación real:** hacerla con alguien a mano para ver que se una, que vea una cámara por la pasarela y que encienda una PC. Si falla, revocar la invitación y dejarle de compartir la Central.

### 0.6 Notas del release (borrador)

> **Umbral Central 1.7.0 y Umbral 2.3.0**
>
> **Antes de actualizar:**
> 1. **Actualizá primero la Central** (1.7.0) y después Umbral (2.3.0) en cada celular. Umbral 2.3 con una Central 1.6 deja de recibir los avisos en segundo plano.
> 2. En la consola de Tailscale, **desactivá el vencimiento de la clave de la Central** (*Machines › la Central › Disable key expiry*). Si vence, todos los que entran por Tailscale, invitados incluidos, se quedan sin acceso.
>
> **Novedades:**
> - Invitaciones con permisos por persona.
> - Usuario y contraseña para entrar desde otro celular.
> - Huella al abrir Umbral.
> - Panel web con el usuario de cada administrador.
>
> **Cambio importante:** el código QR de la Central ya no sirve para vincular celulares. Se entra con una invitación o con el usuario.

---

## Informe original (16/12/2026, NO APTO)

**Veredicto: NO APTO.** Hay 3 hallazgos bloqueantes, los tres reproducidos ejecutando código: (1) si Android mata a Umbral en segundo plano y después la recrea, se abre sin pedir la huella y le manda a la Central la clave falsa `(bloqueada)`; (2) si la persona saca el bloqueo de pantalla, Umbral queda trabada en «Usar huella» y no ofrece volver a entrar; (3) la clave fija del QR de la Central se saltea los permisos por persona y no se corta al sacar a nadie. Además hay 5 hallazgos mayores, entre ellos la enumeración de usuarios por el bloqueo, que el diseño prohíbe de forma explícita.


- Ramas: `claude/epic-ramanujan-gc4iuw` en los dos repos (PR K0W415KI/Umbral#10 y K0W415KI/Umbral-Central#7).
- Código probado: Umbral `4c0188e`, Central `56a4282`. El comportamiento esperado sale de `docs/invitaciones.md` y `docs/autenticacion.md`.
- Fecha: 16/12/2026.

## 1. Cómo se probó

No hay KVM, así que no se levantó ningún emulador. Todo lo que figura como «verificado» se ejecutó de verdad en este entorno.

### Arnés de punta a punta en la JVM

- **Central real en localhost** (`app/src/test/.../CasaDePrueba.kt`, en el repo de la Central): `Servidor` + `Api` + `Grupo` + `Pasarela` + `ApiCamaras` + `Cuenta` + `Novedades`. Los datos están en memoria. Hay una «cámara» TCP de eco y la autenticación está armada igual que en `CentralService.iniciarServidor`: claves fijas del QR, claves de dispositivo y sesiones del panel que se cortan al quitar el rol.
- **Casa y Tailscale:** la Central escucha en dos puertos sobre los mismos datos. Uno trata los pedidos como si llegaran del Wi-Fi de casa (192.168.0.77) y el otro como si llegaran por Tailscale (100.101.1.2). Para eso sólo se reemplaza la IP de la `Peticion` antes de pasársela a la `Api`, sin tocar código de producción. El chequeo de `Host`/`Origin` y el bloqueo por IP son los reales.
  - Limitación: la composición de `CentralService` (que no corre sin Android) está copiada en el arnés. Si cambia una, hay que cambiar la otra.
- **Central viva para la app** (`docs/qa/arnes/ArnesVivoTest.kt`, que se levanta con `correr-arnes.sh`): la misma Central, en los puertos fijos 48812 (casa), 48813 (Tailscale) y 48814 (pasarela), con:
  - dos miembros migrados desde un JSON de la 1.6;
  - la cuenta única vieja del panel;
  - los archivos reales de `assets/panel/`;
  - un registro de cada credencial que llega y con qué rol se la reconoció.
- **Código cliente real de Umbral contra la Central viva** (`docs/qa/arnes/E2EContraCentralTest.kt`, Robolectric, copiado temporalmente a `app/src/test`): `Central.kt`, `CuentaCasa` (`Invitaciones.kt`), `BuscarCentral.parseVinculo`, `Avisos.revisar`, `PcRepository` con un cofre falso y `MainActivity` (Robolectric).
- **Panel web** con Playwright (Chromium) contra la Central viva: `docs/qa/arnes/panel-qa.js` y `panel-qr2.js`.

### Lo que se ejecutó

| Suite | Tests | Resultado |
|---|---|---|
| Central `:app:testDebugUnitTest` completa (`--rerun-tasks`) | **132** (114 existentes + 18 nuevos de punta a punta) | 132 pasan, 0 fallan, 0 salteados |
| Central `:app:assembleDebug` | — | OK |
| Umbral `testDebugUnitTest` completa (`--rerun-tasks`) | **88** en `app` (82 existentes + 6 nuevos de pantallas) + **15** en `camaras` | 103 pasan, 0 fallan, 0 salteados |
| Umbral `assembleDebug` | — | OK |
| App contra la Central viva (`E2EContraCentralTest`, no se commitea) | 6 | 5 pasan. Falla `f_recreadaDespuesDeMorirElProceso` (bug B1) |
| Bloqueo sin credencial (`BloqueoSinCredencialTest`, no se commitea) | 1 | Falla (bug B2) |
| Central: tests que fallan por bugs (`TestsQueFallanCentral.kt`, `GrupoCorruptoScratchTest.kt`, no se commitean) | 4 | Fallan (M1 ×2, B3, M4) |
| Panel con Playwright | 2 scripts | Ver M1, M2 y m6 |

Los tests que fallan por un bug no están en los repos. Están en `docs/qa/arnes/` con el código completo, para reproducirlos.

### Commits de QA

- Central `de516db`: «QA: pruebas de punta a punta de la Central 1.7» (`CasaDePrueba.kt`, `PuntaAPuntaTest.kt`, 18 tests que pasan).
- Umbral: `FlujosPantallasTest.kt` (6 tests de pantallas que pasan) y este informe, con el material del arnés en `docs/qa/arnes/`.
- No se commitearon cambios a `screenshots/`.

## 2. Qué quedó verificado y anda

**Migración desde la 1.6** (`PuntaAPuntaTest`):
- los miembros y sus claves viejas siguen andando;
- el id de la persona es el del miembro viejo;
- conservan todos los permisos;
- sin administrador, el miembro más antiguo pasa a administrar;
- las entradas rotas (que no son un objeto, sin hash, sin id o con tipos raros) se descartan sin perder a los demás;
- la migración queda guardada.

**Umbral 2.2 con un miembro existente:** `/grupo` (con `X-Central-Lugar`), `/novedades/0`, `/camaras` (con credenciales), pasarela de video, encender y cambiar roles andan. Un celular nuevo con la 2.2 recibe 403 `necesita_invitacion`. La 2.3 pide su clave de avisos con la clave vieja (`POST /grupo/yo/avisos`), y la completa sigue valiendo.

**Invitaciones:**
- el enlace `umbral://unirse` viene bien formado, con Tailscale primero, y el nombre «Casa de Mamá & Papá» va codificado;
- `CuentaCasa.parseInvitacion` lo lee bien;
- se guarda sólo el hash del código;
- el código es de un solo uso (410 `codigo_usado`);
- una invitación vencida da 410 `codigo_vencido`;
- revocar funciona;
- el tope de 10 pendientes funciona (409 `demasiadas_invitaciones`);
- la vigencia fuera de rango da 400;
- usuario ocupado, contraseña débil o común y usuario inválido **no gastan el código**;
- **8 `/unirse` simultáneos con el mismo código: entra exactamente uno**;
- el nombre se normaliza a minúsculas.

**Seguridad:**
- sin clave, todo da 401 salvo `/sesion`;
- sin `X-Central-App` → 400; con `Origin` (ajeno, propio o `null`) → 403; con un `Host` ajeno → 403;
- 10 fallos bloquean la IP un minuto;
- **la clave de avisos sólo lee novedades**: 12 rutas dan 403 `clave_de_avisos` y la pasarela la rechaza;
- un miembro común no administra (10 rutas, 403);
- quitar el rol corta el panel y la administración en el siguiente pedido;
- sacar a alguien corta sus dos claves, el video y el `/entrar`;
- nunca queda la casa sin administrador, tampoco con dos administradores que se quitan el rol a la vez;
- en ninguna respuesta salen hashes, claves ajenas ni la clave del Monitor;
- no hay `Log.*` ni `println` con datos en ninguno de los dos repos.

**Bloqueo por usuario:** 5 fallos → 15 min, después 30, 60, 120, 240, 480, 960 y 1440, con tope en 24 h (medido en 9 rachas). Entrar bien lo reinicia, y el bloqueo vale aunque la contraseña sea la buena.

**Permisos:**
- equipos, Monitor (`estado`), cámaras (lista, PTZ y pasarela) y presencia (`lugar` y `ultimo` en null) filtran como dice el diseño;
- las novedades de una PC y las de presencia filtran por permiso;
- un equipo o una cámara nuevos los ve sólo quien tiene «todos»;
- un administrador ve todo, aunque tenga guardados permisos más chicos.

**Panel:**
- la cuenta única pasa al administrador más antiguo cuando se entra con ella antes de que exista otro usuario;
- un miembro común ve «El panel es sólo para quienes administran la casa»;
- la recuperación con la clave de administración del QR (rol ADMIN) restablece la contraseña y cierra sus sesiones;
- con la clave de celulares del QR no se puede;
- la recuperación con un código de un administrador funciona y no gasta el código si la contraseña es débil.

**App contra la Central viva:**
- un miembro migrado crea su usuario y pide su clave de avisos;
- el administrador invita con permisos e invitar → parsear el enlace → unirse anda de punta a punta;
- después de unirse se respetan las pestañas visibles y las listas filtradas;
- entrar desde otro celular, ver y sacar dispositivos propios, cambiar permisos, el código de recuperación, `recuperar` y salir de la casa (las claves pasan a dar 401) andan;
- **`Avisos.revisar` con la completa bloqueada usa sólo la clave de avisos**: el registro de la Central muestra un solo pedido, con la clave de avisos, reconocido como DISPOSITIVO;
- sin clave de avisos y con la completa bloqueada, `Presencia` no pregunta nada.

**Pantallas** (`FlujosPantallasTest`):
- Unirse no habilita el botón si las contraseñas no coinciden, muestra el aviso «la reemplaza» y manda usuario y contraseña;
- sin Tailscale ofrece instalarlo;
- Invitar arranca con todo marcado menos el Monitor;
- la pantalla de bloqueo pide la huella al aparecer y, con la llave perdida, ofrece «Entrar con mi usuario».

**`CofreAndroid` contra la documentación oficial** (Context7, `/websites/developer_android`):
- OAEP con `OAEPParameterSpec("SHA-256", "MGF1", SHA1)` coincide con el MGF1 por defecto del Android Keystore («For Android Keystore, SHA-1 is used for the MGF1 digest»);
- cifrar con la parte pública fuera del Keystore es lo que se usa para no pedir identificarse;
- `setUserAuthenticationParameters(30, BIOMETRIC_STRONG|DEVICE_CREDENTIAL)` en Android 11 o posterior y `setUserAuthenticationValidityDurationSeconds` antes;
- `UserNotAuthenticatedException` se atrapa en `init`.

El diseño está bien. Lo que falta es probarlo en un celular (sección 4).

## 3. Hallazgos

### Resumen

| # | Sev. | Dónde | Qué |
|---|---|---|---|
| B1 | **Bloqueante** | `MainActivity.kt:61`, `Pc.kt:84` | Recreada después de morir el proceso: no pide la huella y manda `Bearer (bloqueada)` |
| B2 | **Bloqueante** | `MainActivity.kt:86-108` | Sin bloqueo de pantalla: trabada en «Usar huella», nunca ofrece entrar con el usuario |
| B3 | **Bloqueante** | `CentralService.kt:118,123`, `Servidor.kt:51` | La clave fija del QR (rol CELULAR) se saltea los permisos y no se corta al sacar a nadie |
| M1 | Mayor | `Grupo.kt:601`, `Api.kt:349,355` | Un usuario existente se delata por el código, el mensaje y el tiempo de respuesta |
| M2 | Mayor | `panel.js:436` | El último administrador no tiene cómo recuperar la contraseña desde el panel |
| M3 | Mayor | `AndroidManifest.xml:18`, `Pc.kt:84,136` | Restaurar un respaldo de Android deja la app abierta con `(bloqueada)` |
| M4 | Mayor | `Grupo.kt:196-203,298` | Un grupo guardado ilegible deja la casa «vacía»: cualquiera por Tailscale pasa a administrar |
| M5 | Mayor | `Servidor.kt:212`, `Invitaciones.kt:172-180` | Con 401, la app pierde el cuerpo: «La Central respondió 401» en vez del mensaje (en JVM; ver en celular) |
| m1 | Menor | `Api.kt:400,456-472`, `panel.js:433` | La cuenta única vieja no se migra si el administrador creó antes su usuario en Umbral; el panel muestra un usuario que no sirve |
| m2 | Menor | `Presencia.kt:23` | Umbral 2.3 con una Central 1.6 y la huella prendida: los avisos en segundo plano se cortan sin aviso |
| m3 | Menor | `BuscarCentral.kt:94` | El primer celular (`/vincular`) no crea usuario ni contraseña, como pide el diseño |
| m4 | Menor | `Grupo.kt:319-322,337` | Novedades: no existe `invitacion_usada` (sólo para administradores); `dispositivo_nuevo` no les llega a los administradores si la persona es administradora |
| m5 | Menor | `Api.kt:276-283` | El enlace no trae el nombre MagicDNS (`h=<ip-ts>,<magicdns>`) |
| m6 | Menor | `panel.js:50` | «probá después de las 12:43 p. m..» (doble punto) |
| m7 | Menor | `CasaScreen.kt:753` | Sacar un dispositivo propio no pide la huella (el diseño la pide para «sacar dispositivos») |
| m8 | Menor | `Grupo.kt:621-637` | Una invitación vencida no se borra sola: 410 o 401 según si otro administrador invitó después; el diseño la nombra `invitacion_vencida` y el código `codigo_vencido` |
| m9 | Menor | `Invitaciones.kt:39-50` | Un enlace `umbral://unirse` puede apuntar a cualquier host: el usuario y la contraseña viajan por HTTP a donde diga el enlace |
| m10 | Menor | `MainActivity.kt:68-71` | `FLAG_SECURE` sólo mientras está bloqueada: la miniatura de Recientes se toma desbloqueada (cámaras, casa) |
| m11 | Menor | `docs/autenticacion.md` | El diseño se contradice («Huellas nuevas: nada» y «comprobar que pida la contraseña una vez»; «sin biometría pide la contraseña al abrir» y «sin pedir nada al abrir») |

### B1. Bloqueante: recreada después de morir el proceso, no pide la huella y manda «(bloqueada)»

- **Dónde:** `MainActivity.kt:61`: `bloqueada = savedInstanceState?.getBoolean("bloqueada") ?: hayQueBloquear()`. Además, `onStart` (`:134-141`) no vuelve a bloquear porque `enSegundoPlanoDesde` arranca en 0. `Pc.kt:84` devuelve el vínculo con `key = "(bloqueada)"` cuando la clave completa no está en memoria (`enMemoria` es estático y se pierde con el proceso).
- **Cómo se reproduce:** `docs/qa/arnes/E2EContraCentralTest.kt`, test `f_`.
  1. Guardar un vínculo con la completa protegida (`claveCifrada: "p1:…"`).
  2. `Robolectric.buildActivity(MainActivity).create(Bundle{bloqueada=false})`: es lo que hace Android cuando mata la app en segundo plano y la persona vuelve desde Recientes.
  3. Leer `bloqueada`.
  4. Pedir el grupo con el vínculo cargado, como hace `UmbralApp` (`Umbral.kt:114-118`) y `WolApp` cada 5-15 s.
- **Se esperaba** (diseño): pedir la huella al volver después de 5 minutos y que «mientras está bloqueada no se ve nada».
- **Pasó:** `recreada tras morir el proceso: bloqueada=false`, mientras que la misma Activity abierta de cero da `bloqueada=true`. En la Central llegó `Authorization: Bearer (bloqueada)` → 401, que cuenta como intento fallido.
- **Consecuencias:**
  - se ven sin huella las PC, sus vínculos con el Monitor (que se consultan directo en casa), el Wake-on-LAN local y la pestaña Casa;
  - cada pedido a la Central suma un fallo: con un par de PC vinculadas pasa los 10 por minuto y la Central bloquea la IP de ese celular;
  - la app muestra «La Central ya no reconoce este celular», y la persona cree que la sacaron de la casa.

### B2. Bloqueante: sin bloqueo de pantalla, Umbral queda trabada en «Usar huella»

- **Dónde:** `MainActivity.kt:86-108`. `llavePerdida = true` sólo se marca dentro de `abrir()`, que corre después de que `BiometricPrompt` dio OK. Sin bloqueo de pantalla, `BiometricPrompt` (con `DEVICE_CREDENTIAL`) no puede dar OK nunca.
- **Cómo se reproduce:** `docs/qa/arnes/BloqueoSinCredencialTest.kt`. Se guarda un vínculo con `claveCifrada: "p1:…"`, se deja `BiometricManager.canAuthenticate = false` (como queda un celular al sacarle el bloqueo de pantalla) y se abre `MainActivity`.
- **Se esperaba** (diseño, «Se saca el bloqueo de pantalla»): «Umbral avisa y pide entrar de nuevo con usuario y contraseña».
- **Pasó:** `bloqueada=true llavePerdida=false`. La pantalla sólo ofrece «Usar huella», que falla siempre. La persona tiene dos salidas, y ninguna es obvia:
  - volver a ponerle un PIN al celular;
  - borrar los datos de la app.

  Un miembro migrado que todavía no creó su usuario pierde el acceso a la casa del todo: sólo vuelve con otra invitación.

### B3. Bloqueante: la clave fija del QR se saltea los permisos por persona

- **Dónde:**
  - `CentralService.kt:118`: `Rol.CELULAR to almacen.clave` sigue valiendo;
  - `Servidor.kt:51`: los permisos son `TODOS` para cualquier rol que no sea DISPOSITIVO;
  - `CentralService.kt:123`: `puedeVer` deja pasar `porClave(c) != null` en la pasarela;
  - en Umbral, `Central.parseLink` sigue aceptando `wolcentral://vincular`, y `hacerseMiembro` ahora recibe 403 `necesita_invitacion`, así que ese celular se queda para siempre con la clave del QR.
- **Cómo se reproduce:** `docs/qa/arnes/TestsQueFallanCentral.kt`, `laClaveDelQrNoSaltaLosPermisos`:

  ```kotlin
  assertEquals(403, c.pedir("POST", "/api/v1/equipos/pc/encender", c.claveQr).codigo)  // dio 202
  assertTrue(c.video("patio", c.claveQr).startsWith("ERROR"))                          // dio OK
  ```

- **Se esperaba:** el diseño dice que «sin invitación no se entra», que cada persona ve sólo lo que le permiten y que al sacar a alguien se le corta todo.
- **Pasó:** con la clave del QR se enciende cualquier PC, se ve la lista completa de cámaras, se mueve cualquier PTZ y se ve el video de cualquier cámara por la pasarela. No hay persona detrás, así que sacar a alguien no la corta. Un celular vinculado por QR antes de la 1.6, o cualquiera que haya visto el QR del panel, mantiene acceso total sin pasar por los permisos.
- **Mitigación hoy:** «Cambiar clave» en el panel. No está documentada para este caso.

### M1. Mayor: un usuario existente se delata (código, mensaje y tiempo)

- **Dónde:** `Grupo.kt:601` lanza `BLOQUEADO` (429, con `hasta`) sólo para usuarios que existen, y sin calcular el PBKDF2.
- **Cómo se reproduce:** `TestsQueFallanCentral.kt`.

  ```
  existe=[401 credenciales ×5, 429 bloqueado]   noExiste=[401 credenciales ×6]
  bloqueado=0ms   inexistente=102ms   (con las 120 000 iteraciones reales)
  ```

  En el panel (Playwright): el 6.º intento con `juan` muestra «Demasiados intentos con este usuario…», y con `pedro` sigue «Usuario o contraseña incorrectos.».
- **Se esperaba:** el diseño y el pedido de QA dicen que un usuario inexistente no se delata ni por el tiempo ni por el mensaje.
- **Impacto:** quien llega por Tailscale (un invitado al que se le compartió la Central) o desde el Wi-Fi puede confirmar usuarios con 6 pedidos cada uno, y de paso bloquear a esa persona 15 minutos o más. Lo frena el límite de 10 pedidos por minuto por IP.

### M2. Mayor: el último administrador no puede recuperar la contraseña desde el panel

- **Dónde:** `panel.js:436` esconde «Cambiar contraseña» cuando `rol === "ADMIN" && personas`. No hay otra pantalla de recuperación. La API sí lo permite (`Api.kt:542-547`, verificado en `laCuentaUnicaPasaAlAdministradorMasAntiguo`).
- **Cómo se reproduce:** Playwright, `panel-qr2.js`. Abrir el panel con `#clave=<clave de administración>` → `botón cambiar contraseña visible = false`. No aparece ningún texto de «restablecer», «olvidé» ni «recuperar».
- **Se esperaba** (diseño): «Si es el último administrador: se recupera con la clave de administración del QR de la Central».
- **Pasó:** el camino existe en la API pero ninguna pantalla lo usa.

### M3. Mayor: restaurar un respaldo de Android deja la app abierta y rota

- **Dónde:** `AndroidManifest.xml:18` tiene `allowBackup="true"` sin reglas, y las preferencias `wol` (con los textos cifrados) van al respaldo de Google. Las llaves del Keystore no se respaldan. Con la huella apagada (`s1:`), `Pc.kt:84` devuelve `(bloqueada)` y `claveBloqueada()` (`Pc.kt:136`) da false, porque `s1` no es «protegida». Entonces no se bloquea, no se ofrece volver a entrar y se repite el caso de B1 (401 en cada pedido).
- **Cómo se reproduce:** por lectura del código. El efecto, un vínculo con `(bloqueada)` que la app usa, es el mismo que se midió en B1.
- **Se esperaba:** al no poder descifrar, ofrecer «Entrar con mi usuario».
- **Nota:** la 2.2 ya mandaba la clave en claro al respaldo. Hay que excluir `wol` del respaldo o tratar cualquier fallo al descifrar como `LlavePerdida`.

### M4. Mayor: un grupo guardado ilegible abre la casa a cualquiera

- **Dónde:** `Grupo.kt:196-203`. Si el JSON de `grupo` no se puede leer, `getOrDefault(Estado(vacío))` deja la casa vacía, y `vincular` (`:298`) se la da al primero que llega por Tailscale. La primera escritura pisa el JSON original.
- **Cómo se reproduce:** `docs/qa/arnes/GrupoCorruptoScratchTest.kt`. Se cortan los últimos 5 caracteres del JSON guardado.

  ```
  grupo cortado: vincular=201 admin=true ; clave vieja=401
  ```

- **Se esperaba:** que la Central no tome el error de lectura como «casa vacía». Por ejemplo, que guarde una copia y no atienda `/vincular` hasta resolverlo.

### M5. Mayor (a confirmar en celular): con 401, la app no muestra el motivo

- **Dónde:**
  - `Servidor.kt:212` agrega `WWW-Authenticate: Bearer` a todo 401;
  - `Invitaciones.kt:172` usa `setFixedLengthStreamingMode`;
  - en la JVM, `HttpURLConnection` no puede reintentar en modo streaming y `errorStream` queda en null (`:175`).
- **Cómo se reproduce:** `E2EContraCentralTest`, tests `b_` y `c_`.

  ```
  código inventado: Problema(error=, mensaje=La Central respondió 401)
  entrar con contraseña mala: Problema(error=, mensaje=La Central respondió 401)
  ```

- **Se esperaba:** «La invitación no es válida…» y «Usuario o contraseña incorrectos.». Con la Central de verdad, el cuerpo sí trae `codigo_invalido` o `credenciales`: se comprobó con otro cliente.
- **Nota:** el `HttpURLConnection` de Android (OkHttp) puede comportarse distinto, así que hay que confirmarlo en un celular (prueba manual 4). Si pasa también ahí, la persona que se equivoca de contraseña o de código ve un error técnico.

### m1–m11. Menores

- **m1.** Si el administrador abre primero Umbral y crea su usuario (la app se lo pide), la cuenta única vieja nunca se pasa a nadie. En el panel, `Panel.Casa` da «Usuario o contraseña incorrectos.» sin explicar por qué. Con el QR, el panel dice «Panel.Casa · … Es el mismo usuario y contraseña que usás en Umbral.», que es falso (Playwright, `panel-qa.js` paso 1 y `panel-qr2.js`).
- **m2.** Si se actualiza Umbral antes que la Central, `pedirClaveAvisos` recibe 404. Con la huella prendida, la completa queda bloqueada y `Presencia` sale sin preguntar: no hay avisos hasta actualizar la Central. Hay que avisar en las notas del release que la Central va primero.
- **m3.** El primer celular de una casa vacía queda administrando sin usuario (lo crea después desde Casa). El diseño dice que `/vincular` también le pide crear usuario y contraseña.
- **m4.** Novedades:
  - en lugar de `invitacion_usada` (sólo para administradores), se anota `miembro_nuevo` para todos;
  - si la persona que entra desde un dispositivo nuevo es administradora, no se avisa a los otros administradores.
- **m5.** El enlace trae sólo las IP (`Red.direcciones()`), no el nombre MagicDNS que pide el diseño. Si la IP de Tailscale de la Central cambia en el tailnet del invitado, no hay respaldo.
- **m6.** `toLocaleTimeString` ya termina en «p. m.», y el texto le agrega otro punto.
- **m7.** «Sacar» en «Mis dispositivos» no pide la huella.
- **m8.** Las invitaciones vencidas sólo se borran al crear otra invitación o un código de recuperación. Una vencida contesta 410 `codigo_vencido`, o 401 `codigo_invalido` si ya se limpió. El diseño dice que «se borra sola» y la nombra `invitacion_vencida`. La app maneja bien los dos códigos.
- **m9.** `parseInvitacion` acepta cualquier host. Un enlace armado por un tercero muestra «Te invitaron a una casa» y manda el usuario y la contraseña que elija la persona, por HTTP, a ese host. Además, si la persona ya estaba en otra casa, el vínculo viejo se pierde. Conviene aceptar sólo IP de Tailscale o de la red privada y nombres `*.ts.net`.
- **m10.** La captura de Recientes se toma al pasar a segundo plano, cuando todavía no está bloqueada.
- **m11.** Contradicciones dentro de `autenticacion.md`; ver la tabla de resumen.

## 4. Lo que no se pudo verificar en este entorno

Sin un celular real esto no se puede dar por bueno. B1 y B2 se reprodujeron en Robolectric, pero hay que confirmar su arreglo en un celular. Varias de estas pruebas tocan el centro del diseño (Keystore y huella), así que por sí solas impiden el APTO.

Preparación: Central 1.7 en el celular de la casa, con Tailscale y la clave sin vencimiento. Dos celulares con Umbral 2.3: A, con Android 11 o posterior y huella; B, con Android 9 o 10 y, si se puede, rostro «débil».

1. **Huella y llave protegida (A y B):**
   1. Abrir Umbral y tocar «Usar huella»: tiene que abrir.
   2. En Casa › Yo, apagar «Pedir huella al abrir», cerrar la app y abrirla: no tiene que pedir nada. Prenderlo de nuevo.
   3. En B, desbloquear con el rostro: tiene que pedir además el PIN del celular y después abrir.
   4. En A, mandar la app a segundo plano 6 minutos y volver: tiene que pedir la huella.
2. **Huella nueva (A):** agregar una huella en Ajustes, abrir Umbral y anotar qué pasa. El diseño se contradice (m11): decidir cuál es el comportamiento correcto.
3. **Sacar el bloqueo de pantalla (A)** (es B2): con Umbral cerrada, sacar el PIN del celular y abrir Umbral. Se espera «Entrar con mi usuario». Hoy queda en «Usar huella».
4. **Mensajes con 401 (M5):** en Unirse, usar un enlace con el código cambiado. Se espera «La invitación no es válida…». En «¿Ya sos miembro?», poner una contraseña mala. Se espera «Usuario o contraseña incorrectos.».
5. **Proceso muerto (B1):**
   1. En Opciones de desarrollador, prender «No conservar actividades».
   2. Abrir Umbral, desbloquearla, ir al inicio del celular y volver desde Recientes.
   3. Tiene que pedir la huella, y en el panel de la Central (Accesos) no tiene que aparecer ningún pedido rechazado.
6. **Avisos con la app bloqueada:** con la app cerrada y bloqueada, encender una PC o hacer que otro miembro llegue a casa. El aviso tiene que llegar en 15 minutos o menos, y en el panel no tiene que haber intentos fallidos de ese celular.
7. **Invitado real por Tailscale** (lo que pide `invitaciones.md`):
   1. Compartir la Central (Share) con otra cuenta de Tailscale.
   2. Mandar el mensaje por WhatsApp y abrir el enlace desde WhatsApp: tiene que abrir Umbral en «Te invitaron…».
   3. Unirse fuera del Wi-Fi.
   4. Ver una cámara por la pasarela y encender una PC.
   5. Revisar si la IP `100.x` de la Central es la misma en el tailnet del invitado.
   6. Con Tailscale prendido en el Wi-Fi de casa, revisar que la Casa diga «en casa».
8. **Restaurar un respaldo (M3):** en un celular con la huella apagada, hacer un respaldo de Android, restaurarlo en otro celular y abrir Umbral. Anotar qué se ve.
9. **Recientes (m10):** con cámaras en pantalla, ir a Recientes y fijarse si se ve la imagen.

## 5. Criterio de salida: qué tiene que pasar para que sea APTO

1. **B1, B2 y B3 corregidos**, cada uno con un test que lo cubra:
   - B1: no confiar en el `bloqueada` guardado si la clave no está en memoria (por ejemplo, recalcular `hayQueBloquear()` siempre en `onCreate`), y no mandar nunca `SIN_CLAVE` a la Central;
   - B2: detectar sin identificarse que no hay credencial o que la llave se perdió (`KeyguardManager.isDeviceSecure` o `getKey` en null) y ofrecer «Entrar con mi usuario»;
   - B3: decidir qué hace la clave del QR desde la 1.7 (rechazarla en la API y la pasarela, o tratarla como una persona sin permisos) y documentarlo.
2. **M1 a M5 corregidos o aceptados por escrito por el usuario.** Como mínimo, M1 (lo exige el diseño) y M2 (recuperación del último administrador).
3. Los tests de `docs/qa/arnes/` que hoy fallan (`TestsQueFallanCentral.kt`, `GrupoCorruptoScratchTest.kt`, `BloqueoSinCredencialTest.kt`, `E2EContraCentralTest.f_`) pasan y se suman a los repos.
4. Las suites completas de los dos repos siguen en verde (hoy: Central 132/132, Umbral 88/88 + `camaras` 15/15) y `assembleDebug` compila.
5. Las pruebas manuales 1 a 7 de la sección 4 salen bien en al menos un celular con Android 11 o posterior y uno con Android 9 o 10.
6. Las notas del release dicen que hay que actualizar la Central antes que Umbral (m2) y desactivar el vencimiento de la clave de Tailscale de la Central.

Los menores pueden quedar para una versión siguiente, anotados en `BACKLOG.md`.
