# Personas, contraseñas y huella

Diseño de la autenticación de los miembros de la casa. Afecta a **Umbral** y a **Umbral Central**, y cambia el modelo de miembros que usan las invitaciones (ver [`invitaciones.md`](invitaciones.md)).

## Decisiones

- **Persona y dispositivo se separan.** Cada miembro es una persona con usuario y contraseña, y puede tener varios dispositivos (celular, tablet), cada uno con su clave.
- **La contraseña es obligatoria para todos**, no sólo para los administradores. Sin ella no se puede cambiar de celular.
- **Huella o rostro al abrir Umbral**, activado por defecto. Cada persona lo puede apagar. Las acciones de administración la piden siempre, aunque esté apagado.
- **Se elimina la cuenta única del panel web.** Entran las personas administradoras con su propio usuario.

## Cómo es hoy

- **La clave de cada celular *es* el miembro.** No existe la persona: quien cambia de celular aparece como un miembro nuevo.
- **El panel web tiene un solo usuario y contraseña** para toda la casa (`Cuenta.kt`). No queda registro de quién hizo cada cambio.
- **Umbral no tiene bloqueo:** con el teléfono desbloqueado, cualquiera puede abrir la app y ver las cámaras.

## El modelo

```
Persona (Mamá)  ── usuario + contraseña, rol, permisos
   ├── Dispositivo: Galaxy A14   ── clave completa + clave de avisos
   └── Dispositivo: tablet       ── clave completa + clave de avisos
```

- **El rol y los permisos son de la persona.** Todos sus dispositivos ven lo mismo.
- **Un dispositivo se puede sacar sin sacar a la persona**, por ejemplo uno perdido.
- **La presencia («en casa» / «afuera») es de la persona:** vale lo que informó el último dispositivo que usó. Así, una tablet que quedó en casa no la deja «en casa» para siempre.

## Usuario y contraseña

- **Usuario:** de 3 a 32 caracteres, entre `a-z`, `0-9`, `.`, `_` y `-`. Es único en la casa y no distingue mayúsculas. Es distinto del nombre que se muestra («Mamá»).
- **Contraseña:** al menos 10 caracteres, sin reglas de composición. Se rechazan las muy comunes con una lista corta incluida en la Central.
  - Se guarda con **PBKDF2-HMAC-SHA256**, 120 000 iteraciones y sal propia: el mismo formato que usa hoy `Cuenta.kt` (`pbkdf2$iteraciones$sal$hash`).
  - Cambiarla cierra las sesiones del panel web de esa persona. Las claves de sus dispositivos siguen valiendo.
- **Bloqueo por intentos:**
  - por IP: 10 intentos fallidos por minuto, como hoy;
  - por usuario: después de 5 fallos seguidos se bloquea 15 minutos, y el bloqueo se duplica en cada racha hasta un máximo de 24 h;
  - la persona recibe un aviso: «Hubo intentos fallidos de entrar con tu usuario».

### Para qué sirve la contraseña

| Situación | Qué pasa |
|---|---|
| **Cambiar de celular o sumar otro** | Umbral pide usuario y contraseña; la Central registra el dispositivo nuevo y le da sus claves. No hace falta otra invitación. |
| **Se borró la app** | Igual: entra con usuario y contraseña. |
| **Panel web** | Las personas administradoras entran con su usuario. |
| **Huella no disponible** | Si el celular no tiene biometría ni bloqueo de pantalla, no hay con qué proteger la clave: Umbral abre sin pedir nada (ver *Límites de Android*). La contraseña se pide sólo si la clave ya no se puede leer, por ejemplo porque se sacó el bloqueo de pantalla después de protegerla. |

**La contraseña no se pide cada vez que se abre la app:** eso lo resuelve la huella.

### Contraseña olvidada

- **Un administrador genera un código de recuperación** para esa persona. Funciona igual que una invitación: un solo uso y vence a las 48 h. Con el código, la persona elige una contraseña nueva.
- **Si es el último administrador:** se recupera con la clave de administración del QR de la Central, que exige tener ese celular en la mano. Es el mismo mecanismo de recuperación que tiene hoy el panel.

## Dos claves por dispositivo

Para que la clave principal quede protegida por biometría, los avisos tienen que funcionar sin ella: el trabajo que corre cada 15 minutos (`Presencia`) no tiene a nadie mirando el celular.

| Clave | Cómo se guarda en el celular | Qué permite (lo controla la Central) |
|---|---|---|
| **Completa** | Cifrada con una llave del Android Keystore que **sólo se usa durante 30 segundos después de identificarse** con biometría fuerte o el PIN del celular | Todo lo que dejan los permisos de la persona |
| **De avisos** | Cifrada con una llave del Keystore, sin biometría | Sólo `GET /api/v1/novedades` (filtradas por permisos) e informar dónde está con `X-Central-Lugar` |

- **Si alguien saca la clave de avisos** de un celular, sólo puede leer avisos.
- **El trabajo en segundo plano usa sólo `/novedades`**, que pasa a incluir `yo` en la respuesta. Así ya no necesita `GET /grupo`.
- **Sin biometría:** si la persona apaga la huella o el celular no la tiene, la clave completa se guarda en el Keystore sin ese requisito, como hoy.

## Huella o rostro en Umbral

**La huella o la cara nunca salen del celular.** Umbral sólo le pide a Android que libere la llave del Keystore con `BiometricPrompt` (`androidx.biometric`), y la Central nunca se entera de cómo se desbloqueó.

**Cuándo la pide:**
- al abrir la app;
- al volver después de **5 minutos** en segundo plano;
- siempre, aunque esté apagada, para:
  - crear o revocar invitaciones;
  - cambiar roles o permisos;
  - sacar personas o dispositivos;
  - generar códigos de recuperación;
  - cambiar la contraseña.

**Límites de Android** (según la documentación de `androidx.biometric`):

| Caso | Qué pasa | Qué hace Umbral |
|---|---|---|
| **Rostro** | Para liberar una llave del Keystore, Android exige biometría *fuerte*. Muchos celulares tienen reconocimiento facial *débil* (con la cámara común) | En Android 11 o posterior, el rostro débil no aparece como opción. En Android 8 a 10 se acepta para desbloquear, pero como no libera la llave, Umbral pide además el PIN del celular. |
| **Respaldo con PIN o patrón** | La combinación «biometría fuerte o PIN del celular» no está soportada en Android 9 y 10 (API 28–29) | El PIN del celular sirve en todas las versiones: también libera la llave. |
| **Huellas nuevas** | La llave tiene validez por tiempo (30 s), y esas llaves Android no las invalida al sumar una huella (`setInvalidatedByBiometricEnrollment` sólo aplica a las de uso por operación) | Nada: sigue andando. |
| **Se saca el bloqueo de pantalla** | Android borra la llave protegida | Al abrir, Umbral se da cuenta sin pedir la huella (el celular ya no tiene bloqueo de pantalla, o la llave no existe) y ofrece «Entrar con mi usuario» (el dispositivo viejo queda en la lista de dispositivos de la persona, para sacarlo). Un miembro migrado que todavía no había creado su usuario ve que necesita una invitación nueva. |
| **Android mata la app en segundo plano** | Al volver desde Recientes, la Activity se recrea con su estado guardado, pero la clave desbloqueada ya no está en memoria | Umbral no confía en el «desbloqueada» guardado si el proceso es otro: pide la huella de nuevo. |
| **Respaldo de Android** | Las llaves del Keystore no se respaldan | Las preferencias con las claves (`wol.xml`) y la copia de las cámaras quedan fuera del respaldo y del traspaso a otro celular. Si igual llega un texto cifrado que no se puede leer (un respaldo de una versión anterior), se trata como la llave perdida: «Entrar con mi usuario». |
| **Sin biometría ni bloqueo de pantalla** | No se puede proteger la clave con el Keystore | La clave completa se guarda con la llave simple, sin pedir nada al abrir. |

**Cómo se cifra** (`Cofre.kt`):
- **La clave completa** va con una llave RSA del Keystore. Cifrar usa su parte pública, que no pide nada, así la app puede guardar el vínculo cuando quiera. Descifrar usa la privada, que sólo funciona en los 30 segundos después de la huella o el PIN.
- **Después de desbloquear,** la clave queda en memoria mientras la app esté abierta, y se borra al bloquearse.
- **La clave de avisos** va con una llave AES-GCM del Keystore sin requisitos.
- **Si la llave protegida no se puede crear,** va con la simple. Sólo si el Keystore no anda en absoluto, en claro, como antes.

**Pantalla de bloqueo:**
- muestra el nombre de la casa y el botón «Usar huella»;
- si la llave se perdió, en lugar de «Usar huella» ofrece «Entrar con mi usuario»;
- mientras está bloqueada no se ve nada: tampoco en la vista de apps recientes (`FLAG_SECURE` en esa pantalla).

## Cambios en la Central

**Datos:**
- **`Persona`** `{id, usuario, nombre, hash, rol, permisos, creada}`. El nombre que se muestra, el rol y los permisos pasan de `Dispositivo` a acá.
- **`Dispositivo`** `{id, persona, modelo, hashCompleta, hashAvisos, creado, ultimo, lugar}`.
- **`Cuenta`:** deja de existir como cuenta única. Las sesiones del panel web pasan a ser de una persona.

**API:**

| Ruta | Quién | Qué hace |
|---|---|---|
| `POST /api/v1/unirse` | sin clave | Además del código, recibe `usuario` y `contrasena`: crea la persona y su primer dispositivo |
| `POST /api/v1/entrar` | sin clave | `{usuario, contrasena, dispositivo}`: registra un dispositivo nuevo y devuelve sus dos claves. Les avisa a la persona y a los administradores. |
| `POST /api/v1/recuperar` | sin clave | `{codigo, contrasena}`: con un código de recuperación, define una contraseña nueva |
| `PUT /api/v1/grupo/yo/contrasena` | la persona | `{actual, nueva}` |
| `GET /api/v1/grupo/yo/dispositivos` | la persona | Sus dispositivos |
| `DELETE /api/v1/grupo/yo/dispositivos/{id}` | la persona | Saca un dispositivo suyo |
| `POST /api/v1/grupo/{id}/recuperacion` | administradores | Genera un código de recuperación para esa persona |
| `DELETE /api/v1/grupo/{id}/dispositivos/{id}` | administradores | Saca un dispositivo de otra persona |
| `POST /api/v1/sesion` (panel) | sin clave | Pasa a recibir el usuario de una persona administradora |

- **Todas las rutas sin clave** cuentan para el bloqueo por IP y exigen `X-Central-App` sin `Origin`, como `/vincular`. La del panel es la excepción: viene del navegador, y la protegen el chequeo de `Host`/`Origin` y el bloqueo por intentos que ya existen.
- **Clave de avisos:** la Central la reconoce y rechaza con 403 `clave_de_avisos` cualquier ruta que no sea `GET /novedades`.
- **Primer celular de una casa vacía:** el vínculo automático (`/vincular`) también le pide crear usuario y contraseña.

**La clave fija del QR de la Central (desde la 1.7):**
- **La clave de celulares del QR (`wolcentral://vincular`) ya no sirve para nada:** la API responde 401 y la pasarela, error, igual que con una clave desconocida. No es de ninguna persona, así que no tenía permisos propios ni se cortaba al sacar a alguien (hallazgo B3 del QA de la 2.3).
- Un celular que todavía estaba vinculado sólo con esa clave (anterior a la 1.6) entra con una invitación, o con su usuario si ya lo tiene.
- Umbral 2.3 no acepta más ese QR al escanear, y la administración nativa ya no muestra «Mostrar código» ni «Cambiar clave».
- **La clave de administración del QR** («Administrar desde otro equipo», `#clave=…`) sirve sólo para el panel: administrar la Central y restablecer la contraseña de un administrador, incluido el último (ver *Contraseña olvidada*). No tiene permisos de persona: no enciende equipos, no lista ni mueve cámaras y la pasarela no la acepta.

**Novedades:**
- `dispositivo_nuevo`: para la persona y para los administradores;
- `intentos_fallidos`: para la persona;
- `contrasena_cambiada`: para la persona.

**Migración desde la versión actual:**
- cada `Dispositivo` existente pasa a ser una `Persona` sin contraseña con un solo dispositivo, y conserva su clave actual como clave completa;
- al abrir Umbral con la versión nueva, la persona ve «Creá tu usuario y contraseña». Hasta que la cree, la Central le genera la clave de avisos y le pide crearla en cada pedido de la app;
- la cuenta del panel se asigna al administrador más antiguo, que en el primer ingreso al panel confirma su usuario.

## Cambios en Umbral

- **Unirse con una invitación:** el paso final pide usuario (sugerido a partir del nombre) y contraseña dos veces.
- **Entrar en un celular nuevo:** «¿Ya sos miembro? Entrá con tu usuario». Busca la Central en el Wi-Fi o pide su dirección de Tailscale si está afuera.
- **Bloqueo:** pantalla de bloqueo con huella y, desde *Casa › Yo*, el interruptor «Pedir huella al abrir».
- **Casa › Yo:**
  - cambiar contraseña;
  - mis dispositivos, con la opción de sacar uno.
- **Ficha de una persona** (administradores):
  - sus dispositivos;
  - «Generar código de recuperación».
- **Almacenamiento de las claves:**
  - `PcRepository` guarda las dos claves por separado;
  - `Presencia` y `Avisos` usan sólo la de avisos;
  - el resto de la app, la completa, liberada con la huella.

## Para verificar en celulares reales

- **Biometría:** probar la huella en un celular con Android 9 o 10 y en uno con Android 11 o posterior, y comprobar que se use el respaldo que corresponde en cada uno.
- **Rostro:** probar en un celular con reconocimiento facial débil y en uno con rostro fuerte, y comprobar en cada caso si aparece como opción.
- **Huella nueva:** agregar una huella al celular y comprobar que Umbral siga funcionando sin pedir la contraseña (la llave por tiempo no se invalida al sumar huellas; ver *Límites de Android*).
- **Avisos con la app bloqueada:** que sigan llegando con la clave de avisos, sin abrir la app.
