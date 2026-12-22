# Invitar a alguien a la casa

Diseño de la función para sumar personas al grupo de la casa desde cualquier lado, sin estar en el Wi-Fi. Afecta a **Umbral** y a **Umbral Central**.

## Decisiones

- **Tailscale: se comparte sólo la Central** (*node sharing*). El invitado usa su propia cuenta de Tailscale y ve únicamente la Central, no el resto de tus equipos. Es gratis y no cuenta como usuario del tailnet.
- **La invitación entra directo:** quien la usa queda como miembro sin que nadie tenga que aprobarlo.
- **El administrador define todo al invitar:** el rol (miembro o administrador) y qué puede ver y usar (ver *Permisos*).
- **Sin invitación no se entra:** el vínculo automático desde el Wi-Fi (`/api/v1/vincular`) nunca se probó en uso real. Queda sólo para el **primer celular** de una casa vacía, que se convierte en administrador. Con la casa ya armada, todos los demás entran con invitación.
- **El invitado temporal** (acceso que vence) queda para la próxima versión (ver `BACKLOG.md`).

## Por qué hace falta un código

Hoy la Central le da una clave de miembro a cualquier pedido que llegue por Tailscale (`100.64.0.0/10`), con la idea de que *la cuenta de Tailscale dice que el equipo es del usuario*. Con la Central compartida a otras cuentas, eso ya no es cierto. Además, la Central es una app de Android: no puede consultar la LocalAPI de Tailscale para saber de quién es una IP. Por eso **quien autoriza es Umbral, con un código de invitación**, y no Tailscale.

## El flujo

![Invitar a alguien a la casa](invitacion.png)

1. **Administrador › Casa › Invitar a alguien:**
   - nombre (por ejemplo, «Mamá»);
   - rol: miembro o administrador;
   - permisos (si es administrador, ve todo);
   - vigencia del código: 48 h por defecto, hasta 7 días.
2. **La Central crea la invitación:** de un solo uso, guarda sólo el SHA-256 del código y devuelve el enlace
   `umbral://unirse?v=1&n=<casa>&h=<ip-ts>,<magicdns>&p=<puerto>&c=<código>`.
3. **Link de Tailscale:** el administrador comparte la Central en la consola de Tailscale (*Machines › Share › Copy invite link*) y pega el link en Umbral. Umbral lo puede recordar para la próxima invitación, siempre que sea reutilizable y no esté vencido.
4. **Umbral arma el mensaje para compartir** (WhatsApp u otra app):
   1. instalá Tailscale y aceptá este link;
   2. instalá Umbral;
   3. tocá este enlace.

   También muestra un QR, para cuando están juntos.
5. **El invitado abre el enlace** y Umbral lo guía paso a paso:
   - sin Tailscale instalado (`com.tailscale.ipn`) → Play Store;
   - la Central no responde → «Aceptá la invitación de Tailscale y prendelo»;
   - la Central responde → `POST /api/v1/unirse`.
6. **La Central valida y lo suma:**
   - valida el código: vigente, sin usar, pedido desde Tailscale o desde la red de casa;
   - crea la persona con el usuario y la contraseña que eligió el invitado, y con el nombre, el rol y los permisos de la invitación; registra su primer dispositivo y marca el código como usado;
   - devuelve las claves del dispositivo (completa y de avisos) y las direcciones (ver [`autenticacion.md`](autenticacion.md));
   - anota la novedad `invitacion_usada`: «Mamá se unió con la invitación de Juan».

## Cómo llega el invitado a la PC y a las cámaras

Desde afuera sólo llega a la Central por Tailscale; la Central hace el resto por el Wi-Fi de casa. Siempre empieza el celular, así que la «cuarentena» de la Central compartida no lo afecta.

![Acceso del invitado](acceso-invitado.png)

## Invitado fuera de casa

No necesita pisar la casa, ni para unirse ni para usar la app:

- **Para unirse:** el enlace trae la IP de Tailscale y el nombre MagicDNS de la Central, así que Umbral va directo a `/unirse` por Tailscale, sin buscar la Central en el Wi-Fi.
- **Para usarla:** todo pasa por la Central: encender, Monitor, video por la pasarela y PTZ. En la pestaña Casa aparece como «afuera».
- **Avisos:** Umbral le pregunta a la Central cada 15 minutos por Tailscale, igual que a cualquier miembro.

| Tema | Qué pasa | Qué hacemos |
|---|---|---|
| **Tailscale apagado** | No llega a la Central: ni la app ni los avisos funcionan | Mensaje claro, «Prendé Tailscale», con botón para abrirlo. En las instrucciones de la invitación: activar Tailscale como VPN siempre activa. |
| **Otra VPN en el celular** | Android permite una sola VPN a la vez: si usa otra (la del trabajo, por ejemplo), Tailscale se apaga | Avisarlo en la pantalla de bienvenida. |
| **Calidad del video** | El video sale por la subida de internet de casa, pasando por la Central. Si Tailscale no logra conexión directa entre los dos (pasa a veces con CGNAT), usa sus servidores de relevo y puede andar más lento | Elegir una calidad más baja, opción que ya existe en el módulo de cámaras. Probarlo con un invitado real. |
| **Varios mirando a la vez** | Cada persona mirando desde afuera es otro video pasando por la Central y por la subida de casa | Para una familia alcanza. Si hiciera falta, limitar los videos simultáneos en la pasarela. |
| **Nunca va a la casa** | Usa siempre la pasarela, nunca la conexión directa por el Wi-Fi | No hace falta nada. |
| **La invitación vence antes de que instale todo** | `/unirse` responde 410 `codigo_vencido` (durante una semana; después la invitación ya no existe y es 401 `codigo_invalido`) | Umbral le muestra «Pedile una invitación nueva a [admin]», y el administrador genera otra en un toque. |

## Permisos

Lo define el administrador al invitar y lo puede cambiar después desde la ficha del miembro. Un administrador tiene todos.

| Permiso | Valores | Qué controla en la Central |
|---|---|---|
| `equipos` | `todos` · lista de ids · ninguno | `GET /equipos`, `GET /equipos/{id}`, `POST /equipos/{id}/encender` |
| `monitor` | sí / no | si `GET /equipos/{id}` incluye el `estado` del Monitor |
| `camaras` | `todas` · lista de ids · ninguna | `GET /camaras`, PTZ, y la **pasarela** (`CAMARA/1 <id> <clave>`) |
| `presencia` | sí / no | en `GET /grupo`, si ve el `lugar` de los demás (sin el permiso, ve la lista sin ubicación) |

- **Se controla en la Central, no en la app.** Las listas llegan ya filtradas, y un pedido a algo que no le corresponde devuelve 403 `sin_permiso`.
- **Las novedades se filtran igual:** un aviso de una PC o una cámara le llega sólo a quien tiene permiso sobre ella, y los de presencia sólo a quien tiene `presencia`.
- **Valor por defecto** en la pantalla de invitar: todo marcado menos `monitor`. El administrador desmarca lo que no quiera.
- **Miembros que ya existen:** al migrar quedan con todos los permisos, así nadie pierde acceso.
- **Equipo o cámara nueva:** si el permiso es `todos`/`todas`, la ve automáticamente; si es una lista, no.

## Cambios en la Central

- **Datos:**
  - `Invitacion {id, hash, nombre, admin, permisos, creada, vence, creadaPor, usadaPor?, usada?}`;
  - `Persona` lleva `permisos` (null = todos, para los miembros que ya existen). Ver el modelo de personas y dispositivos en [`autenticacion.md`](autenticacion.md).
- **API:**
  - `GET/POST /api/v1/grupo/invitaciones`, `DELETE /api/v1/grupo/invitaciones/{id}` (sólo administradores);
  - `POST /api/v1/unirse` `{codigo, usuario, contrasena, dispositivo}`: sin clave, cuenta para el bloqueo de 10 intentos por minuto, y sin `Origin`, como `/vincular`;
  - `PUT /api/v1/grupo/{id}` acepta `permisos`;
  - `/api/v1/vincular`: con la casa vacía, igual que hoy; con miembros, 403 `necesita_invitacion`.
- **Reglas de las invitaciones:**
  - el código es de 32 bytes al azar (Base64 URL, como las claves);
  - cuando vence se borra sola: se guarda una semana para contestar «venció» y después desaparece (Central 1.7.1);
  - como mucho 10 invitaciones pendientes por casa.
- **Novedades:**
  - `invitacion_usada`, para los administradores;
  - `invitacion_vencida`: opcional, sólo para quien la creó (no está hecha).
- **Panel web:** listar las invitaciones pendientes y revocarlas.
- **Puesta en marcha:** en la consola de Tailscale, desactivar el vencimiento de la clave de la Central (*Disable key expiry*). Si vence, todos los invitados se quedan sin acceso.

## Cambios en Umbral

- **Pestaña Casa:**
  - botón *Invitar a alguien*;
  - invitaciones pendientes, con vigencia y opción de revocar;
  - en la ficha de cada miembro, sus permisos.
- **Texto para sumar gente:** se reemplaza «Para sumar a alguien: que instale Umbral…» por el flujo de invitación.
- **Deep link `umbral://unirse`:**
  - se registra en el manifest;
  - abre una pantalla «Te invitaron a la casa de X» con los pasos y el estado de cada uno;
  - si el celular ya es miembro de otra Central, avisa que la reemplaza.
- **Las pestañas respetan los permisos:**
  - sin `camaras` no aparece Cámaras;
  - sin `equipos` no aparece Equipos;
  - la lista viene filtrada por la Central.
- **Salir de la casa:** cada miembro puede irse por su cuenta, sin depender de un administrador.
- **Al sacar a un miembro:** se le recuerda al administrador que también deje de compartirle la Central en Tailscale. La Central no puede hacerlo sola.

## Para verificar con un invitado real

- Si la Central conserva la misma IP `100.x` en el tailnet del invitado. Umbral no lo supone: guarda los `hosts` que devuelve `/unirse`, y el enlace trae también el nombre MagicDNS.
- Que la pasarela de video funcione con la Central compartida, que queda en cuarentena: sólo responde, no inicia conexiones. Debería andar, porque el celular es siempre el que abre la conexión.
- Que la presencia «casa/afuera» del invitado se informe bien cuando está en el Wi-Fi de casa con Tailscale prendido.

## Más adelante

- **Generar el link de Tailscale desde la Central** con un token de la API de Tailscale. No se encontró documentado un endpoint para invitaciones a compartir, y guardar ese token en la Central agranda lo que se expone si se la compromete.
- **Una persona en varias casas:** hoy `CentralLink` es uno solo por celular.
