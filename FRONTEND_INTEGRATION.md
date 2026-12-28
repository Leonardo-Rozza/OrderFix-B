# OrdenFix — Guía de integración Frontend

Fuente de verdad del contrato entre el frontend y el backend de **OrdenFix**.
Copiá este archivo al repo del frontend (o usalo como referencia para Claude Code).

---

## ⚡ Novedades de esta versión (para actualizar un front existente)

Si venís de una versión anterior del contrato, esto es lo que cambió / se agregó:

1. **⚠️ BREAKING — Fotos**: el campo `fotos` de reparación pasó de `string[]` a
   `{ url, momento }[]` con `momento: "INGRESO" | "POST_REPARACION"` (§4.5).
2. **Máquina de estados**: `EstadoReparacion` ahora tiene **12 estados** y el backend valida las
   transiciones → un salto ilegal en `PATCH /estado` devuelve **`409`**. El front debería ofrecer
   solo los estados legales según la tabla de transiciones (§4.5).
3. **Estado de pago** en cada reparación: `cobrado`, `saldo` y `estadoPago`
   (`SIN_COBRAR | PARCIAL | PAGADO`) — mostrar como chip aparte del estado (§4.5).
4. **Ingreso enriquecido**: flags de riesgo (`mojado`, `trabajoEnPlaca`, `noTesteableAlIngreso`),
   bloqueo de cuenta (`tieneCuentaVinculada`, `clienteConoceCredenciales`) y la bandera roja
   derivada **`riesgoCuentaSinCredenciales`** (§4.5). Nuevo **`numeroOrden`** (`ORD-2026-0042`,
   lo genera el backend, solo lectura).
5. **Presupuestos pro** (§4.11): ítems con `tipoItem` (`MANO_DE_OBRA|REPUESTO`) y `calidad`,
   `tipo` (`ORIGINAL|ADICIONAL`), validez con estado **`VENCIDO`** derivado, re-presupuestar,
   aprobar/rechazar desde el taller, y auto-estado de la reparación.
6. **Conformidad de entrega**: `fechaConformidadEntrega` se sella sola al pasar a `ENTREGADO` (§4.5).
7. **Garantía** (§4.5): `garantiaDias/Inicio/Fin/Condiciones`, `garantiaVigente` derivado, y
   **reclamo en garantía** `POST /api/reparaciones/{id}/garantia` (crea reparación vinculada,
   no consume cupo FREE). En la ficha de una reparación entregada, si `garantiaVigente`,
   ofrecé el botón "Reclamo en garantía".
8. **Seguridad**: un usuario desactivado pierde acceso **al instante** (su token viejo deja de
   servir → `403`). En una ruta base autenticada ese `403` invalida la sesión; en una acción
   solo-ADMIN puede significar únicamente falta de rol.
9. **Exportar datos**: `GET /api/export/excel` (solo ADMIN, todos los planes) descarga un `.xlsx`
   con clientes, órdenes, cobros y presupuestos del taller (§4.14).
10. **Cuentas por email** (§4.1): login/register ahora devuelven **`emailVerificado`** (mostrar
    vista previa "Confirmá tu email" si es `false`, sin datos ni operaciones del taller). Nuevas pantallas:
    **olvidé mi contraseña** (`/password/olvide` + `/password/reset`) y **verificación de email**
    (`/verificar-email` + `/verificar-email/reenviar`). El front necesita las rutas
    `/reset-password?token=...` y `/verificar-email?token=...` (ahí llegan los links del email).
11. **Credenciales del dispositivo protegidas** (§4.5): PIN/patrón se aceptan en altas y ediciones,
    pero el backend solo los devuelve en el **detalle autenticado**. Nunca aparecen en altas, PUT,
    PATCH, listados, dashboard, ingreso rápido ni seguimiento público. Se borran al entregar.
12. **TRIAL con experiencia PRO** (§4.2 y §6): mientras `estado: "TRIAL"`, el taller tiene
    reparaciones ilimitadas y todas las capacidades habilitadas aunque `plan` todavía sea `FREE`.
13. **Checkout MP endurecido** (§4.7): abono mensual de **ARS 24.900**, respuesta validada contra
    `collector_id`/`application_id`, checkout apagado por defecto, kill switch y reintentos
    idempotentes.
14. **Perfil autenticado** (§4.2.a): `GET /api/perfil` devuelve por separado la identidad del usuario
    y la del taller; usá el nombre del taller como marca principal dentro de la aplicación.
15. **Cobros manuales consistentes** (§4.13): admiten `referencia`, nunca permiten superar el saldo
    pendiente y exponen `excedente/requiereRevision` para datos históricos inconsistentes.
16. **Anulación auditable** (§4.13): el endpoint canónico conserva el movimiento, requiere motivo y
    devuelve quién/cuándo lo anuló. El `DELETE` anterior queda como alias deprecado.
17. **Datos para recibir pagos** (§4.13): el ADMIN configura alias, titular, entidad y un QR raster
    opcional por taller; USER puede consultarlos, pero no modificarlos.
18. **Resumen digital no fiscal** (§4.13): `GET /resumen-digital` reemplaza al recibo imprimible. El
    alias `/recibo` sigue temporalmente disponible con el mismo JSON, pero está deprecado.
19. **Consentimiento legal** (§4.1.a): `/api/legales` publica `TERMINOS` y `PRIVACIDAD`, el registro envía
    `documentosAceptados` y los usuarios reaceptan versiones nuevas. Sin documentos publicados nada cambia.
20. **Cierre y restauración del taller, Corte E** (§4.2.b): API y UI con flags apagados por defecto,
    confirmación por contraseña/frase, estado y constancia recuperables. El perfil agrega
    `accesoTaller: OPERATIVE | RESTRICTED`. D sigue parcial; no se anuncia eliminación completada.

Los tipos operativos de §7 y los tipos de consentimiento de §4.1.a reflejan estos contratos.

---

## 1. Qué es OrdenFix

SaaS para **talleres de reparación de tecnología** (celulares y dispositivos). Multi-empresa
(cada taller ve solo sus datos) y por **suscripción freemium** (plan FREE con límites + plan PRO).

Flujo del dominio:

```
Taller (cuenta/tenant)
  └── Usuarios (login por email)
  └── Clientes
        └── Equipos (celular/dispositivo del cliente)
              └── Reparaciones (orden de trabajo, con estado)
                    └── Repuestos (partes usadas)
```

El **multi-tenant es transparente para el frontend**: nunca se envía un `tallerId`.
El backend deduce el taller desde el token y filtra todo automáticamente.

---

## 2. Entorno / Base URL

- Local: `http://localhost:8080`
- Configurable por variable de entorno: `VITE_API_URL` (o equivalente).
- Todas las rutas cuelgan de `/api`.

`http://localhost` es correcto para desarrollar el API y el frontend. Si `MP_ENABLED=true`, el
`MP_BACK_URL` del frontend y el webhook del backend deben exponerse como URLs HTTPS públicas mediante
un túnel o staging; Mercado Pago no puede acceder a `localhost`.

CORS habilitado para:
- `http://localhost:5173` (Vite dev)
- `https://mvgr-reparaciones-frontend.vercel.app`

> Si el frontend se despliega en otro dominio, hay que agregarlo en el backend (`CorsConfig`).

---

## 3. Autenticación (JWT)

- Endpoints públicos: `/api/auth/**`, `/api/seguimiento/**`, `/api/pagos/webhook` y
  `/actuator/health`. Los GET legales de §4.1.a también son públicos cuando su flag correspondiente
  está activo; los métodos y rutas vecinas conservan autenticación. **El resto requiere token.**
  El webhook es exclusivo de Mercado Pago; el frontend nunca debe invocarlo.
- Header en cada request autenticada:
  `Authorization: Bearer <token>`
- El token es un JWT que contiene `iss`, `aud`, `sub` (email), `exp`, `iat`, `nbf`, `jti`, `role`,
  `tallerId` y `tokenVersion`. El claim `role` llega exactamente como `ROLE_ADMIN` o `ROLE_USER`.
  La respuesta de login no trae un campo `role` separado: si el front usa `ADMIN`/`USER` en sus
  guards, debe decodificar el claim y normalizar el prefijo de forma explícita.
  Se puede decodificar en el front para mostrar email/rol, **pero la seguridad la
  valida siempre el backend** (no confíes en el token para habilitar acciones críticas).
- Duración del token: es corta (inactividad, `SESSION_IDLE_TIMEOUT`, 30 min por defecto) y se renueva
  con `POST /api/auth/refresh` mientras el usuario está activo; ninguna sesión supera
  `SESSION_MAX_LIFETIME` (12 h por defecto) desde el login (`auth_time`), momento en que el refresh
  responde `401` con `code: SESION_VENCIDA`. El token rota en cada renovación: la sesión se identifica
  por el claim `sid`, no por el string del token. El front debe guiarse por el claim `exp`, no asumir
  una duración fija. En la configuración actual, una ruta protegida con
  token ausente, inválido, revocado o de un usuario/taller desactivado responde `403`; ver el manejo de
  sesión debajo.
- **Roles**: `ADMIN` (dueño) y `USER` (empleado). Hoy el registro crea siempre ADMIN.
  Operaciones **solo ADMIN** (un USER recibe `403`): iniciar/cancelar la suscripción PRO, gestionar
  empleados, anular cobros, modificar los datos de cobro/QR y los **borrados** de recursos operativos.
  USER conserva acceso a la operatoria cotidiana autenticada que no tenga un guard ADMIN explícito.

### Flujo
1. **Registro** (`POST /api/auth/register`) o **Login** (`POST /api/auth/login`) → devuelven
   `{ token, type, email, emailVerificado }`.
2. Guardar el token (localStorage) y mandarlo en el header en todas las llamadas.
3. Un **401** en login significa credenciales rechazadas; no hay sesión válida que conservar.
4. En rutas protegidas, un **403** puede significar tanto sesión ausente/inválida/revocada como falta
   de rol o email pendiente. Un `403` con `code: "EMAIL_NO_VERIFICADO"` conserva la sesión y exige
   volver a la vista previa. Al iniciar la app, validar primero `GET /api/perfil`; un `401/403` en ese perfil propio
   exige login nuevo. Sólo un perfil operativo con `usuario.emailVerificado: true` continúa con `GET /api/suscripcion` para acceder
   a la aplicación comercial. En una acción conocida como solo-ADMIN, mostrar "sin permisos"
   al USER; ante un `403` inesperado, comprobar la sesión antes de decidir. Para Cuenta y una
   sesión restringida por cierre (§4.2.b), basta la validación del perfil: `/api/suscripcion`
   queda fuera del acceso permitido y responde `423 CUENTA_EN_CIERRE`. El HTTP de cierre usa
   `401` para una sesión inválida y distingue sus errores de permiso; no aplicar el flujo
   comercial a esa superficie.

---

## 4. Endpoints

### 4.1 Auth — PÚBLICO

#### `POST /api/auth/register` — alta de taller (onboarding)
Crea el taller + usuario admin + suscripción FREE en TRIAL (14 días) y deja al usuario logueado.

Request:
```json
{
  "nombreTaller": "CelExpress",        // obligatorio, máx 120
  "telefonoTaller": "1133334444",      // opcional, máx 20
  "nombreAdmin": "Juan",               // obligatorio, máx 50 (nombre visible)
  "email": "juan@celexpress.com",      // obligatorio, formato email, único global
  "password": "juan123"                // obligatorio, 6 a 100 chars
}
```
Respuesta `201`:
```json
{ "token": "eyJ...", "type": "Bearer", "email": "juan@celexpress.com", "emailVerificado": false }
```
Errores: `400` (email ya registrado o validación).
> Además manda el email de bienvenida con el link de verificación (ver más abajo).

#### `POST /api/auth/login`
Request:
```json
{ "email": "juan@celexpress.com", "password": "juan123" }
```
Respuesta `200`:
```json
{ "token": "eyJ...", "type": "Bearer", "email": "juan@celexpress.com", "emailVerificado": true }
```
Errores: `401` genérico (email/contraseña incorrectos o usuario/taller deshabilitado).

Desde 15K, el login relee la cuenta por sus IDs persistidos y vuelve a comprobar contraseña y estado
actuales antes de emitir la sesión. Email, `emailVerificado`, rol, tenant y `tokenVersion` provienen
de esa lectura; la forma del JWT y de la respuesta permanece igual. La desactivación del taller
invalida también sus sesiones existentes al validar el siguiente request. El login sigue disponible
para una cuenta pendiente de verificación, pero su sesión sólo permite vista previa y las excepciones siguientes.
El registro legacy también conserva la escritura confirmada antes de emitir sesión.

**Verificación obligatoria antes de operar.** `emailVerificado` también viene en el registro:
inicialmente `false`; en replay refleja el estado actual. La fuente vigente para la UI es
`GET /api/perfil` → `usuario.emailVerificado`, leído del usuario persistido. Si es `false`, mostrar
la estructura de la UI en vista previa, sin consultar registros privados ni montar formularios
operativos. Ofrecer reenviar y consultar de nuevo la confirmación. Después de abrir cualquier link,
refrescar el perfil de la sesión actual: verificar el email de otra cuenta no debe desbloquearla.
Un estado ausente/desconocido nunca habilita operatoria por sí mismo.

El backend aplica la política en cada request autenticado, activa por defecto y sin flag ni
migración de estados históricos. Las lecturas y escrituras privadas fuera de esta lista responden
`403 { "status": 403, "code": "EMAIL_NO_VERIFICADO", "message": "Verificá tu email para continuar." }`,
con `Cache-Control: private, no-store`:

| Excepción privada exacta | Finalidad y permisos que permanecen |
| --- | --- |
| `GET /api/perfil` | Identidad y estado de verificación del usuario actual |
| `GET /api/legales/pendientes` | Documentos vigentes que el usuario aún no aceptó |
| `GET /api/legales/aceptaciones` | Historial propio de aceptaciones |
| `POST /api/legales/aceptaciones` | Reaceptación propia de los documentos vigentes |
| `POST /api/cuenta/baja-acceso` | Baja propia de empleado USER, exige su contraseña (o `credencialGoogle` si entra con Google) |
| `GET /api/suscripcion` | Sólo ADMIN pendiente: consultar el plan para poder cancelarlo |
| `POST /api/pagos/suscripcion/cancelar` | Sólo ADMIN: conserva la cancelación de planes históricos |

Login/registro, recuperación, verificación/reenvío, documentos/requisitos públicos, seguimiento
público, health y webhook conservan su acceso público existente. Iniciar un checkout, exportar,
leer datos del taller y operar siguen bloqueados. Cierre/exportación conservan además sus
comprobaciones propias de email confirmado. `accesoTaller: RESTRICTED` sigue significando cierre
reversible del taller; es independiente de la verificación pendiente.

#### `POST /api/auth/google` — entrar (o registrarse) con Google

Público. Mismo límite por IP que el login (`RATE_LIMIT_GOOGLE_*`). El front dibuja su propio botón "Continuar con
Google" y usa el token client OAuth de Google Identity Services (popup, scopes `openid email profile`), que entrega un
**access token** (no un ID token). El backend lo verifica contra Google (`tokeninfo`: `aud`/`azp` = nuestro client ID,
vigente, scopes `openid` + email; `userinfo`: mismo `sub`, email presente y `email_verified`). Nunca se usa el client
secret. La sesión que devuelve es la misma que la del login con contraseña (mismo JWT, mismo refresh, mismas reglas).

Request:
```json
{
  "accessToken": "ya29....",           // obligatorio: access token de Google (máx 4096)
  "nombreTaller": "CelExpress",        // opcional; solo para quien todavía no tiene cuenta (máx 120)
  "nombreAdmin": "Juan",               // opcional (máx 50); por defecto, el nombre que dio Google
  "telefonoTaller": "1133334444",      // opcional (máx 20)
  "documentosAceptados": [1, 2]        // igual que en /register (máx 10 IDs)
}
```

Respuesta `200`, siempre con uno de dos `estado`:
```json
{ "estado": "SESION", "token": "eyJ...", "type": "Bearer", "email": "juan@celexpress.com", "emailVerificado": true }
```
```json
{ "estado": "REGISTRO_PENDIENTE", "email": "juan@celexpress.com", "nombreSugerido": "Juan Pérez" }
```
- `SESION`: la persona ya tenía cuenta (o se la acaba de crear). `emailVerificado` es siempre `true`: Google lo garantiza.
- `REGISTRO_PENDIENTE`: no existe cuenta con esa identidad ni con ese email y el request **no** traía `nombreTaller`.
  No se creó nada. El front pide nombre del taller y aceptación legal y vuelve a llamar al mismo endpoint con
  el **mismo** `accessToken` (si ya venció, repetir el botón de Google) más `nombreTaller` (+ `documentosAceptados`).
  Ese segundo llamado crea taller + trial de 14 días + usuario titular verificado **sin contraseña**, y devuelve `SESION`.
- Los campos que no aplican a cada `estado` no viajan (no vienen en `null`: no están).
- Si ya había cuenta, `nombreTaller` y los demás campos de alta se ignoran y simplemente entra.

Cómo se resuelve la cuenta: primero por la identidad de Google (`sub`, estable aunque la persona cambie su email en
Google); si no, por el email. Si existe una cuenta con ese email, **se vincula** en el primer ingreso. Si esa
cuenta nunca había verificado su email, además se le **borra la contraseña** y se cierran sus sesiones (quien la
creó por adelantado no conserva el acceso). Una cuenta ya vinculada a *otra* cuenta de Google nunca se re-vincula.

Errores (cuerpo estándar de la sección 5; el `code` es el estable):

| HTTP | `code` | Cuándo |
|---|---|---|
| `401` | `GOOGLE_CREDENCIAL_INVALIDA` | Token vencido, de otra app, sin los scopes `openid`/email, email sin verificar o rechazado por Google. Sin más detalle |
| `503` | `GOOGLE_NO_RESPONDE` | Google no respondió (inalcanzable, timeout o 5xx): "Google no respondió. Probá de nuevo en un momento." No cuenta como intento fallido; reintentar |
| `401` | _(genérico, sin code)_ | Igual que el login: usuario desactivado o taller cerrado/inactivo |
| `403` | `INVITACION_PENDIENTE` | Empleado con invitación sin aceptar: tiene que aceptarla desde el email |
| `403` | `PLAN_FREE_SOLO_TITULAR` | Igual que el login: el taller volvió a FREE y entra solo el titular |
| `409` | `GOOGLE_CUENTA_YA_VINCULADA` | El email pertenece a una cuenta vinculada a otra cuenta de Google |
| `400` | `DOCUMENTOS_LEGALES_DESACTUALIZADOS` / validación | Solo al registrarse (mismos que `/register`) |
| `404` | — | Google deshabilitado en el backend (`GOOGLE_AUTH_ENABLED=false`): ocultar el botón |
| `429` | — | Demasiados intentos (por IP, y por email + IP como el login) |

**Cuentas sin contraseña.** Quien se registró con Google no tiene contraseña: `GET /api/perfil` →
`usuario.tienePassword: false`.
- `POST /api/auth/login` con ese email responde igual que con una contraseña incorrecta (`401` genérico).
- `POST /api/cuenta/password` (cambiar contraseña) responde `400` `SIN_PASSWORD` con un mensaje que manda a
  "Olvidé mi contraseña". Con `tienePassword: false`, mostrar en su lugar "Crear contraseña" que dispara
  `POST /api/auth/password/olvide`; el link del email crea la contraseña (`/password/reset`) y cierra las demás sesiones.
- Donde se pide la contraseña de nuevo (exportar, cierre del taller, baja de acceso de empleado) se confirma con Google:
  el campo `credencialGoogle` (un access token de Google **nuevo**, pedido hace menos de 5 minutos con el popup, de la misma cuenta de Google
  vinculada) **reemplaza** a `passwordActual`; se manda uno solo de los dos, nunca ambos. Va en estos endpoints:
  - `POST /api/cuenta/reauthenticaciones` (exportar): `{ "credencialGoogle": "ya29....", "proposito": "EXPORTAR" | "DESCARGAR_EXPORTACION" }`
  - `POST /api/cuenta/cierre/reauthenticaciones`: igual que con contraseña pero con `credencialGoogle` en lugar de `passwordActual`
  - `POST /api/cuenta/baja-acceso` (empleado): `{ "credencialGoogle": "ya29....", "confirmado": true }`

  Si la confirmación falla: `400` `GOOGLE_CONFIRMACION_INVALIDA` (con contraseña sigue siendo `PASSWORD_ACTUAL_INVALIDA`).
  El token de Google puede ocupar hasta 3500 caracteres; el cuerpo sigue limitado a 4 KiB. Si Google no responde: `503` `GOOGLE_NO_RESPONDE`.

#### Olvidé mi contraseña — `POST /api/auth/password/olvide` / `POST /api/auth/password/reset`

1. `POST /api/auth/password/olvide` con `{ "email": "..." }` → **siempre `200`** (no revela si
   el email existe). Si existe, le llega un email con un link a `{front}/reset-password?token=...`
   (el token vence en **1 hora**).
2. En esa pantalla del front, pedís la contraseña nueva y mandás
   `POST /api/auth/password/reset` con `{ "token": "...", "nuevaPassword": "..." }` → `200`.
   El token es de **un solo uso**; inválido/vencido/usado → `400` ("El link no es válido o ya venció").
3. Pedir un link nuevo invalida el anterior.

#### Verificación de email — `POST /api/auth/verificar-email` (+ `/reenviar`)

- Al registrarse, llega un email de bienvenida con link a `{front}/verificar-email?token=...` (vence en 48 h).
- En esa pantalla el front manda `POST /api/auth/verificar-email` con `{ "token": "..." }` → `200`
  (inválido/vencido → `400`).
- `POST /api/auth/verificar-email/reenviar` con `{ "email": "..." }` → siempre `200` (reenvía solo
  si la cuenta existe y no está verificada).

> **Rutas nuevas que el front debe tener**: `/reset-password` y `/verificar-email` (leen `?token=`
> de la URL). El link "¿Olvidaste tu contraseña?" va en la pantalla de login.

### 4.1.a Documentos legales y consentimiento — `/api/legales`

Módulo mínimo de consentimiento (Ley 25.326). Dos tipos de documento, `TERMINOS` y `PRIVACIDAD`, con
texto Markdown completo, versión y huella `sha256`. Los textos se publican con una migración Flyway; mientras
no haya ninguno publicado **no hay casilla, ni pendientes, ni exigencia en el registro** y todo se comporta como
antes. Un documento nuevo del mismo tipo reemplaza al anterior como vigente y genera una reaceptación.

| Método | Ruta | Acceso | Respuesta |
| --- | --- | --- | --- |
| GET | `/api/legales/documentos` | Pública | `DocumentView[]` vigentes (uno por tipo); `[]` si no hay publicados |
| GET | `/api/legales/documentos/{id}` | Pública | `DocumentView` publicado (también versiones antiguas); `404` si no existe |
| GET | `/api/legales/pendientes` | ADMIN/USER | `DocumentView[]` vigentes aún no aceptados por el usuario |
| GET | `/api/legales/aceptaciones` | ADMIN/USER | `AcceptanceView[]` propias, la más reciente primero |
| POST | `/api/legales/aceptaciones` | ADMIN/USER | Registra la reaceptación y devuelve las `AcceptanceView[]` de esos documentos |

Sin token, las rutas privadas responden `401`. Las lecturas públicas tienen su propio rate limit por IP
(`429` con `Retry-After`). Las rutas privadas llevan `Cache-Control: no-store`. Con el taller en cierre
(`RESTRINGIDO`, `423 CUENTA_EN_CIERRE`) siguen permitidos los dos GET privados y el POST no. Con el email sin
verificar, los tres endpoints privados siguen disponibles.

```ts
type DocumentView = {
  id: number; tipo: "TERMINOS" | "PRIVACIDAD"; version: string; titulo: string;
  sha256: string; publicadoEn: string; contenido: string; // Markdown
};
type AcceptanceView = {
  id: number; documentoId: number; tipo: "TERMINOS" | "PRIVACIDAD"; version: string; titulo: string;
  sha256: string; contexto: "REGISTRO" | "REACEPTACION"; aceptadoEn: string;
};
```

La IP y el user agent se guardan como evidencia del servidor y nunca se devuelven.

#### Registro con aceptación

`POST /api/auth/register` acepta además `documentosAceptados: number[]` (máximo 10 ids). Si hay documentos
publicados, la lista debe contener **exactamente** los ids vigentes (los de `GET /api/legales/documentos`); la
evidencia se guarda en la misma transacción que la cuenta, así que nunca existe una cuenta sin su evidencia.
Si no hay documentos publicados el campo se ignora.

#### Reaceptación

`POST /api/legales/aceptaciones` con `{ "documentos": [id, ...] }` (1 a 10 ids vigentes). Es idempotente por
usuario y documento: repetir el envío no duplica filas. Con ids que ya no son vigentes devuelve
`409 DOCUMENTOS_LEGALES_DESACTUALIZADOS` (igual que el registro): releer los documentos y volver a pedir la
aceptación. Si cambian los documentos mientras el usuario acepta o se registra, el front debe recargar
`GET /api/legales/documentos` y mostrar la nueva versión.

---

### 4.2 Suscripción / Plan — requiere token

#### `GET /api/suscripcion`
Plan y consumo del taller actual. Úsalo para la pantalla de Planes y el banner de "límite alcanzado".
```json
{
  "plan": "FREE",                  // FREE | PRO
  "estado": "TRIAL",               // TRIAL | ACTIVA | VENCIDA | CANCELADA
  "fechaInicio": "2026-06-16",
  "fechaFinTrial": "2026-06-30",   // null si no aplica
  "proximoCobro": null,            // fecha del próximo cobro PRO (la setea el webhook de MercadoPago)
  "reparacionesEsteMes": 12,
  "limiteReparacionesMes": null,   // null = ilimitado (TRIAL o PRO/ACTIVA)
  "funciones": {                   // capacidades del plan: el front habilita/oculta según esto
    "inventario": true,
    "cobros": true,                // cobros manuales + resumen por período + resumen digital
    "empleadosMultiples": true     // agregar más de 1 usuario
  },
  "cortesiaProHasta": null,        // "2027-06-30" mientras dure un PRO de cortesía; null si no hay o ya venció
  "accesoProHasta": null,          // fecha pagada (instante), sin el margen de renovación
  "cobroRechazado": false,         // el último cobro fue rechazado y la renovación no está cancelada
  "margenHasta": null              // fin del margen de 3 días; ver abajo
}
```

**Según el rol:** el empleado (USER) recibe el mismo contrato con los datos de facturación en `null`:
`proximoCobro`, `ofertaPro`, `accesoProHasta`, `renovacionCancelada`, `cortesiaProHasta`, `cobroRechazado`,
`margenHasta` y `renovacion`. `null` significa "no informado", no "no". Plan, estado, prueba, consumo,
`funciones` y `soloLectura` llegan igual que al titular.

**Margen de renovación:** mientras la renovación no esté cancelada, el PRO pago sigue hasta 3 días después
de `accesoProHasta`. Una renovación cancelada termina exactamente en `accesoProHasta`. `margenHasta` viene con
valor mientras el PRO sale de un pago, la renovación no está cancelada y el cobro fue rechazado o ya pasó la
fecha pagada; si no, es `null`.

**PRO de cortesía:** mientras `cortesiaProHasta` tenga fecha (último día incluido, hora argentina), el taller
recibe `plan: "PRO"`, `estado: "ACTIVA"`, `funciones` completas, sin tope mensual y `soloLectura: false`,
sin pago de MercadoPago. El front debe mostrar "PRO de cortesía hasta {fecha}" y no ofrecer el pago mientras
dure. Al vencer, la respuesta vuelve a reflejar la suscripción guardada. El motivo nunca se expone.

**Entitlements:** durante `estado: "TRIAL"`, el taller recibe la experiencia PRO completa aunque el campo
`plan` sea `"FREE"`: funciones habilitadas y reparaciones ilimitadas. En `estado: "ACTIVA"`, las funciones
`inventario`, `cobros` (cobros manuales, datos de cobro y resumen digital) y `empleadosMultiples`
quedan habilitadas solo para `plan: "PRO"`.
El front debe usar siempre `funciones` y `limiteReparacionesMes` como fuente de verdad, **no inferir permisos
solo desde `plan`**. Debe deshabilitar/ocultar las secciones cuyo flag esté en `false`. Si igual se llama a un
endpoint sin entitlement, el backend responde **`402`** con un `message` accionable (modal "Pasá a PRO").
El plan `FREE/ACTIVA` mantiene clientes, equipos, reparaciones (con tope mensual), repuestos,
presupuestos, **dashboard** y seguimiento público.

### 4.2.a Perfil autenticado — requiere token (`/api/perfil`)

`GET /api/perfil` es la fuente canónica para mostrar quién inició sesión y a qué taller pertenece.
No requiere plan PRO. Tanto ADMIN como USER reciben únicamente su propio usuario y su propio tenant:

```json
{
  "usuario": {
    "id": 17,
    "username": "Juan",
    "email": "juan@celexpress.com",
    "role": "ADMIN",
    "emailVerificado": true,
    "tienePassword": true
  },
  "taller": {
    "id": 4,
    "nombre": "CelExpress",
    "telefono": "1133334444"
  },
  "accesoTaller": "OPERATIVE"
}
```

El frontend no debe inferir el nombre del taller desde `usuario.username` ni enviar ninguno de esos
IDs en otras operaciones. Para la interfaz, `taller.nombre` identifica el negocio y
`usuario.username` identifica a la persona autenticada.

`accesoTaller` pertenece al perfil completo y admite `OPERATIVE` o `RESTRICTED` en una respuesta
correcta. No es un claim ni un permiso deducido de la suscripción. `RESTRICTED` sólo corresponde al
titular activo, con email verificado, dentro de la gracia del cierre; un acceso denegado no se
publica como perfil utilizable. Validar de nuevo este GET al entrar a Cuenta, aislado por la sesión
actual y sin depender de `/api/suscripcion`. No usar un perfil cacheado de otra sesión para decidir
el acceso. `usuario.emailVerificado` es un boolean obligatorio leído del usuario persistido.
`usuario.tienePassword` (boolean) es `false` para quien se registró con Google y todavía no creó una contraseña.
El servicio de cierre mantiene su comprobación independiente de esa condición.
Este GET devuelve `Cache-Control: private, no-store` y `X-Content-Type-Options: nosniff`.

---

### 4.2.b Cierre y restauración del taller — Corte E (`/api/cuenta/cierre`)

Superficie para el titular `ADMIN`, con email verificado, usuario/taller activos y JWT vigente
contrastado con la sesión actual en el servidor. El taller se deriva del JWT; no se aceptan
`tallerId`, `userId`, versión de sesión ni otros datos de autoridad enviados por el cliente.
Los empleados no pueden confirmar el cierre ni la restauración.

El backend queda apagado por defecto mediante `ordenfix.cuenta.cierre.http-enabled=false`.
Sólo admite los literales exactos `true` y `false`; un valor distinto impide el arranque de esta
configuración. Sin `true` no se registran los endpoints ni su filtro. La UI tiene un opt-in
independiente de build: `VITE_WORKSHOP_CLOSURE_ENABLED=true`; cualquier otro valor mantiene la
pantalla informativa sin formulario ni llamadas de cierre. Habilitar un flag no habilita el otro,
los proveedores remotos, la limpieza ni el borrado productivo. Esta superficie permite ensayar la integración
local; las limitaciones de D enumeradas abajo siguen condicionando la activación pública.

| Método | Ruta exacta | Respuesta correcta |
|---|---|---|
| GET | `/api/cuenta/cierre` | `200`, estado actual y última constancia propia |
| POST | `/api/cuenta/cierre/reauthenticaciones` | `200`, prueba temporal de contraseña |
| POST | `/api/cuenta/cierre/operaciones` | `200`, constancia confirmada o replay exacto |

Todas requieren un único `Authorization: Bearer <JWT>`. Los POST requieren
`Content-Type: application/json` (opcional `charset=UTF-8`), JSON realmente UTF-8 de hasta 4 KiB
con exactamente los campos de su ejemplo. Se rechazan claves duplicadas, campos extra, JSON
anidado donde corresponde texto, contenido posterior al objeto, IDs no canónicos y contraseñas
vacías o compuestas sólo por espacios. `passwordActual` admite de 1 a 100 caracteres y no se recorta.
Las rutas no admiten query string, barra final, alias codificados ni otros métodos; el GET no admite
cuerpo. No enviar headers duplicados de autorización, prueba, tipo/longitud/codificación del cuerpo.
No se admite `Content-Encoding`. `X-Reauth-Token` se usa exclusivamente en el POST de operaciones.

Las respuestas y errores de esta superficie usan `Cache-Control: private, no-store` y
`X-Content-Type-Options: nosniff`, sin ETag. El cliente no debe guardar respuestas, contraseña,
prueba ni cuerpo original en cachés persistentes, logs, analytics, URLs o estado de navegación.
Los errores públicos están saneados y no incluyen la causa SQL ni las credenciales recibidas.

#### Consultar el estado y la última constancia

Respuesta de un taller abierto sin operación previa:

```json
{
  "estado": "ABIERTO",
  "tallerNombre": "CelExpress",
  "observadoEn": "2026-09-13T12:00:00Z",
  "referencia": null,
  "confirmadoEn": null,
  "reversibleHasta": null,
  "puedeSolicitar": true,
  "puedeRestaurar": false,
  "ultimaOperacion": null
}
```

Los campos nulos se incluyen explícitamente. En `RESTRINGIDO`, `referencia`, `confirmadoEn` y
`reversibleHasta` identifican el cierre actual, `puedeSolicitar=false` y `puedeRestaurar=true`
mientras la sesión pueda acceder dentro de la gracia. Después de restaurar, vuelven a ser nulos
los tres campos del cierre actual; `ultimaOperacion` conserva la constancia de restauración.
El GET es de sólo consulta: no consume pruebas, cambia épocas ni ejecuta efectos pendientes.

`observadoEn` y las capacidades vienen del servidor. No habilitar restauración calculando días
con el reloj del navegador. El plazo técnico reversible es de siete días corridos (168 horas),
desde `confirmadoEn` inclusive hasta `reversibleHasta` **exclusive**. Al llegar a ese límite, la
sesión restringida deja de permitir el acceso; no se devuelve un permiso de restauración vencido.
Las fechas son instantes ISO 8601 UTC y pueden formatearse en la zona del usuario para mostrarlas.
No son plazos universales de retención legal.

#### Reautenticar y confirmar una operación

Antes de solicitar la prueba, volver a leer el estado y comprobar que no cambió el cierre que la
persona estaba revisando. Generar `operacionId` con `crypto.randomUUID()` y conservarlo únicamente
para ese intento. Ambos IDs deben ser UUID canónicos en minúsculas.

Para cerrar, `operacionId` y `cierreReferencia` deben ser el mismo UUID nuevo:

```json
{
  "passwordActual": "contraseña actual ingresada en el formulario",
  "proposito": "CERRAR",
  "operacionId": "b46c821a-a9de-4cb0-8a74-24c0c728502e",
  "cierreReferencia": "b46c821a-a9de-4cb0-8a74-24c0c728502e"
}
```

Respuesta de `POST /api/cuenta/cierre/reauthenticaciones`:

```json
{
  "token": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  "expiresAt": "2026-09-13T12:05:00Z"
}
```

El token ilustrativo no es una credencial utilizable. La prueba real tiene 43 caracteres base64url
canónicos y está vinculada a esa sesión completa, titular/taller, propósito, IDs y versión de cierre.
Su vigencia máxima es de cinco minutos, limitada además por el vencimiento del JWT y, al restaurar,
por el fin de gracia. El servidor vuelve a comprobar esos límites al confirmar. Emitir otra prueba
del mismo propósito y sesión reemplaza la anterior que siga sin usar. Si se pierde la respuesta de
emisión, pedir otra vez la contraseña; no hay endpoint para recuperar el token anterior.

Esta respuesta se llama `{token, expiresAt}`: no confundirla con el contrato de reautenticación de
exportaciones ni usar sus propósitos `EXPORTAR` o `DESCARGAR_EXPORTACION` en este endpoint.
La contraseña se descarta del formulario al iniciar el intento; la prueba sólo vive en memoria
hasta enviar el comando y se descarta en éxito o error. No se persisten para reintentar al recargar.

Enviar el POST de operaciones con el mismo par de IDs y el header
`X-Reauth-Token: <token temporal>`. No repetir la contraseña en este cuerpo:

```json
{
  "proposito": "CERRAR",
  "operacionId": "b46c821a-a9de-4cb0-8a74-24c0c728502e",
  "cierreReferencia": "b46c821a-a9de-4cb0-8a74-24c0c728502e",
  "confirmacion": "CERRAR MI TALLER"
}
```

Para restaurar se emite una prueba **nueva** con `proposito: "RESTAURAR"`, otro `operacionId` y la
`cierreReferencia` actual recibida en el GET. El comando usa esos mismos datos y la frase exacta
`RESTAURAR MI TALLER`. Las frases no se recortan ni se comparan ignorando mayúsculas.

La constancia pública del comando y el objeto `ultimaOperacion` tienen exactamente estos campos:

```json
{
  "operacionId": "b46c821a-a9de-4cb0-8a74-24c0c728502e",
  "referencia": "b46c821a-a9de-4cb0-8a74-24c0c728502e",
  "proposito": "CERRAR",
  "estadoResultante": "RESTRINGIDO",
  "confirmadoEn": "2026-09-13T12:00:00Z",
  "reversibleHasta": "2026-09-20T12:00:00Z",
  "registradaEn": "2026-09-13T12:00:00Z",
  "reutilizada": false
}
```

Al restaurar, el propósito es `RESTAURAR`, el estado resultante `ABIERTO` y `registradaEn` indica
cuándo se registró esa restauración. `confirmadoEn` y `reversibleHasta` conservan el calendario del
cierre original; restaurar no lo extiende. No se publican generación interna, digests ni fecha
prevista de eliminación. `ultimaOperacion` es sólo la última constancia propia, no un historial
paginado ni evidencia de que todos los trabajos remotos terminaron.

Una operación nueva consume la prueba y confirma en una misma transacción la transición local,
la revocación de sesiones, la constancia y la intención durable de los efectos. Un fallo revierte
ese conjunto. Repetir exactamente una operación ya confirmada, con JWT **actual** del mismo titular
y taller, devuelve la constancia original con `reutilizada=true`, sin consumir otra prueba ni
modificar fechas. La validación HTTP del header de prueba sigue aplicando. Un identificador usado
con datos incompatibles devuelve `409`. `estadoResultante` describe esa operación histórica;
consultar `estado` en el GET para conocer el estado actual si hubo operaciones posteriores.

#### Sesiones y recuperación de una respuesta incierta

Cerrar y restaurar incrementan la época de sesión de todos los usuarios del taller. Los JWT
anteriores dejan de servir, incluido el del titular que confirmó. Después de un `200` validado,
borrar el formulario y la sesión local, pedir login nuevo y volver a Cuenta para leer el estado.
Durante la gracia sólo el titular activo con email verificado puede iniciar una sesión restringida;
los empleados quedan sin acceso. Restaurar no reactiva empleados previamente desactivados: quienes
conserven acceso activo deben iniciar sesión otra vez.

Si, después de enviar el comando, hay timeout, desconexión, respuesta inválida, `401` o `5xx`, el
resultado puede haberse confirmado aunque la UI no haya recibido la constancia. No anunciar éxito,
fracaso definitivo ni borrado, y no reenviar automáticamente el POST. Descartar contraseña/prueba,
salir de la sesión anterior y pedir login nuevo. Consultar `GET /api/cuenta/cierre` y mostrar el
estado y la última constancia recibidos del servidor. Si la consulta no permite acreditar lo
ocurrido, conservar el resultado como no comprobado y ofrecer volver a consultar; una nueva acción
requiere revisión del estado, contraseña y confirmación explícita. La UI actual usa esta consulta
para recuperar el resultado, sin persistir credenciales ni preparar un replay automático.

Una sesión restringida admite perfil propio, lectura de documentos legales pendientes y del historial propio, consulta del ZIP existente,
reautenticación para descargarlo, descarga y este flujo de cierre/restauración. No consultar
`/api/suscripcion`, dashboard o recursos de negocio para validar esa sesión: su rechazo `423` es
esperado. Tampoco se pueden crear ZIP nuevos ni descargar Excel operativo durante la restricción.
Un ZIP previamente `READY` sólo se descarga mientras siga válido; el cierre no amplía su TTL.
Restaurar no reabre una suscripción cancelada, reactiva una renovación ni regenera exportaciones.

#### Errores y límites

| HTTP | `code` de esta superficie | Acción de la UI |
|---|---|---|
| 400 | `SOLICITUD_INVALIDA` | Revisar formato, IDs y frase; pedir una confirmación válida. |
| 400 | `PASSWORD_ACTUAL_INVALIDA` | Vaciar y volver a pedir contraseña. |
| 400 | `REAUTENTICACION_INVALIDA` | Pedir contraseña y prueba nuevas; no reciclar la anterior. |
| 401 | `SESION_INVALIDA` | Pedir login; si ya se envió el comando, recuperar mediante GET posterior. |
| 403 | `ACCESO_DENEGADO` / `EMAIL_NO_VERIFICADO` | Mostrar la condición requerida; no tratarlo como éxito. |
| 404 | `SOLICITUD_INVALIDA` en rutas vecinas del filtro | Ruta incorrecta; con el flag apagado no hay controlador de cierre. |
| 405 / 413 / 415 | `SOLICITUD_INVALIDA` | Corregir método, tamaño o JSON UTF-8; no reintentar sin cambios. |
| 409 | `CIERRE_CONFLICTO` | Consultar estado actual antes de otra confirmación. |
| 423 | `CUENTA_EN_CIERRE` | Usar la cuenta restringida y volver a consultar el estado. |
| 429 | `LIMITE_SOLICITUDES` | Respetar `Retry-After` en segundos. |
| 503 | `CIERRE_NO_DISPONIBLE` | Consultar estado; si se envió el comando, aplicar recuperación incierta. |

Los errores de filtros compartidos pueden tener otro envoltorio; manejar también el HTTP sin
suponer siempre `code`. Con el backend deshabilitado, mostrar función no disponible ante `404`.
Las cuotas locales por titular son 30 consultas por minuto, cinco emisiones de prueba por 15 minutos
y cinco comandos por 15 minutos. Un login nuevo no reinicia esas cuotas. También hay admisión
concurrente acotada por JVM (cuatro solicitudes, como máximo dos comprobando contraseñas); su
saturación devuelve `429`. No son cuotas distribuidas entre réplicas ni sustituyen los controles
compartidos del despliegue. La UI no debe hacer polling continuo ni reintentos automáticos de escritura.

#### Qué acredita E y qué sigue pendiente de D

La constancia acredita solicitud/restricción o restauración **local**. No acredita cancelación
remota de la renovación de OrdenFix, envío de email, eliminación de reparaciones/evidencia ni
borrado integral. Los cobros taller-cliente siguen realizándose por fuera de OrdenFix; el cierre
no valida cobros ni emite comprobantes fiscales.

D permanece parcial: existen mantenimiento interno de temporales vencidos, inventario diagnóstico,
comparación de backups y mantenimiento de vencimientos ya persistidos. Esa limpieza
conserva aceptaciones/evidencia y no equivale a supresión de identidad/negocio, archivos remotos,
WAL, réplicas o backups. Faltan política aprobada por categoría, contrato terminal nuevo compatible
con V27–V34 congeladas, recibos por efecto remoto y resolución/recuperación externa acreditada.
No hay endpoint de eliminación, transición pública a `ELIMINADO`, fecha prometida de borrado ni
reapertura automática de un backup. Ver el
[plan de cierre](docs/plans/2026-09-12-cierre-taller-implementation.md) y el
[runbook de recuperación](docs/runbooks/cierre-recuperacion-backup.md).

El ensayo reproducible se invoca desde el frontend:

```bash
npm run test:e2e:closure-real
```

El script coordina Maven con `WorkshopClosureBrowserE2E`, PostgreSQL 16 descartable, API HTTP real
y Playwright en escritorio y 320 px. Requiere el backend vecino `../mvrg-backend` (o
`ORDENFIX_BACKEND_DIR`) y Docker disponible; inicia su propio Vite local. No ejecutarlo en paralelo
con otra corrida Maven del backend. Usa cuentas sintéticas y no opera proveedores ni bases reales;
no habilita flags productivos. La evidencia y el resultado de cada corrida se registran en el plan,
no se infieren por la sola existencia de este comando.

---

### 4.2.bis Paginación y búsqueda (todos los listados principales)

Los `GET` de listado (`/api/clientes`, `/api/equipos`, `/api/reparaciones`, `/api/repuestos`)
**devuelven una página**, no un array. Aceptan query params:

- `page` (0-based, default 0), `size` (default 20), `sort` (ej: `sort=nombre,asc`).
- `q` = búsqueda por texto (clientes: nombre/apellido/teléfono; equipos: marca/modelo/IMEI **+ cliente nombre/apellido**;
  reparaciones: descripción **+ cliente nombre/apellido/teléfono + equipo marca/modelo**; repuestos: nombre).
- Reparaciones además: `estado=EN_PROCESO` (filtro por estado). Se combinan `estado` + `q` + `page/size/sort`.
- `sort` ordena por **columnas de la entidad** (no por los campos denormalizados). Campos y defaults:
  - reparaciones → `id`,`estado`,`fechaIngreso`,`fechaEstimadaEntrega`,`fechaEntrega`,`precioFinal`,`createdAt` · default `id,desc`
  - clientes → `nombre`,`apellido`,`telefono`,`id` · default `nombre,asc`
  - equipos → `id`,`marca`,`modelo` · default `id,desc`

Forma de la respuesta (estable):
```json
{
  "content": [ /* ...los items... */ ],
  "page": { "size": 20, "number": 0, "totalElements": 42, "totalPages": 3 }
}
```
> En el front, leé `data.content` para los items y `data.page` para la paginación.
> Los endpoints `/cliente/{id}`, `/equipo/{id}`, `/reparacion/{id}` (sub-listados) siguen devolviendo array simple.

---

### 4.3 Clientes — requiere token  (`/api/clientes`)

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST   | `/api/clientes` | ClienteRequest | `200` ClienteResponse |
| PUT    | `/api/clientes/{id}` | ClienteRequest | `200` ClienteResponse |
| GET    | `/api/clientes/{id}` | — | `200` ClienteResponse |
| GET    | `/api/clientes?q=&page=&size=&sort=` | — | `200` Page de ClienteResponse |
| DELETE | `/api/clientes/{id}` | — | `204` |

ClienteRequest:
```json
{
  "nombre": "Pedro",       // obligatorio, máx 60
  "apellido": "Gomez",     // obligatorio, máx 60
  "telefono": "1155556666",// obligatorio, máx 20, único POR TALLER
  "email": "pedro@mail.com",// opcional, formato email, máx 120, único por taller
  "direccion": "Calle 123" // opcional, máx 255
}
```
ClienteResponse: `{ id, nombre, apellido, telefono, email, direccion, equiposCount, reparacionesCount, ultimaVisita }`
- `equiposCount` / `reparacionesCount`: agregados del cliente. `ultimaVisita`: fecha-hora de su última reparación (`null` si no tiene).

Errores: `400` si el teléfono ya existe en el taller (al crear); `409` si choca la unicidad al actualizar
o si se intenta borrar un cliente que todavía tiene equipos. Ante el `409`, conservá la fila y mostrale
al usuario el `message` del backend.

---

### 4.4 Equipos — requiere token  (`/api/equipos`)

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST   | `/api/equipos` | EquipoRequest | `201` EquipoResponse |
| PUT    | `/api/equipos/{id}` | EquipoRequest | `200` EquipoResponse |
| GET    | `/api/equipos/{id}` | — | `200` EquipoResponse |
| GET    | `/api/equipos?q=&page=&size=` | — | `200` Page de EquipoResponse |
| GET    | `/api/equipos/cliente/{clienteId}` | — | `200` EquipoResponse[] |
| DELETE | `/api/equipos/{id}` | — | `204` |

EquipoRequest:
```json
{
  "marca": "Samsung",      // obligatorio, máx 60
  "modelo": "A52",         // obligatorio, máx 60
  "imei": "35...",         // opcional, máx 30
  "color": "Negro",        // opcional, máx 40
  "descripcion": "...",    // opcional, máx 255
  "clienteId": 1           // obligatorio
}
```
EquipoResponse: `{ id, marca, modelo, imei, color, descripcion, clienteId, clienteNombre, clienteApellido, clienteTelefono, reparacionesCount }`

Errores: `404` si el `clienteId` no pertenece a tu taller; `409` si se intenta borrar un equipo que
todavía tiene reparaciones. No elimines optimistamente la fila antes de recibir el `204`.

---

### 4.5 Reparaciones — requiere token  (`/api/reparaciones`)

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST   | `/api/reparaciones` | ReparacionRequest | `201` ReparacionResponse |
| POST   | `/api/reparaciones/{id}/garantia` | `{ "descripcionProblema": "..." }` | `201` ReparacionResponse (reclamo en garantía) |
| PUT    | `/api/reparaciones/{id}` | ReparacionRequest | `200` ReparacionResponse |
| PATCH  | `/api/reparaciones/{id}/estado` | `{ "estado": "EN_PROCESO" }` | `200` ReparacionResponse · `409` si la transición no es legal |
| GET    | `/api/reparaciones/{id}` | — | `200` ReparacionDetalleResponse |
| GET    | `/api/reparaciones?q=&estado=&page=&size=` | — | `200` Page de ReparacionResponse |
| GET    | `/api/reparaciones/equipo/{equipoId}` | — | `200` ReparacionResponse[] |
| GET    | `/api/reparaciones/estado?estado=EN_PROCESO` | — | `200` ReparacionResponse[] |
| DELETE | `/api/reparaciones/{id}` | — | `204` |

ReparacionRequest:
```json
{
  "equipoId": 1,                       // obligatorio
  "descripcionProblema": "No carga",   // obligatorio
  "estado": "INGRESADO",               // opcional (default INGRESADO al crear)
  "precioEstimado": 15000.00,          // opcional, decimal
  "precioFinal": null,                 // opcional, decimal
  "fechaIngreso": "2026-06-16",        // opcional, YYYY-MM-DD
  "fechaEstimadaEntrega": "2026-06-20",// opcional
  "fechaEntrega": null,                // opcional
  // ----- Orden de trabajo ampliada (todo opcional) -----
  "patronDesbloqueo": "L invertida",   // máx 60
  "pinDesbloqueo": "1234",             // máx 20
  "accesorios": "cargador, funda, SIM",// máx 255
  "condicionesIngreso": "rayada",      // máx 500
  "observaciones": "interno, no público", // máx 1000
  // ----- Flags de riesgo del ingreso (todo opcional; default false / NINGUNA) -----
  "mojado": false,                     // cayó al agua: garantía limitada
  "trabajoEnPlaca": false,             // reparación a nivel placa
  "noTesteableAlIngreso": false,       // no enciende / sin carga → diagnóstico provisorio
  "tieneBloqueoPantalla": false,       // tiene PIN/patrón (se guarda en pin/patronDesbloqueo)
  "tieneCuentaVinculada": "NINGUNA",   // NINGUNA | ICLOUD | GOOGLE | OTRA
  "clienteConoceCredenciales": false,  // ¿puede quitar la cuenta?
  "tecnicoId": 1,                      // id de un usuario del taller (404 si no existe)
  "fotos": [                           // la subida del archivo la hace el front a su storage
    { "url": "https://cdn/ingreso1.jpg", "momento": "INGRESO" },
    { "url": "https://cdn/post1.jpg",    "momento": "POST_REPARACION" }
  ],
  "fechaConformidadEntrega": null,     // opcional; si no, se sella solo al pasar a ENTREGADO
  "garantiaDias": 90,                  // opcional; si no, el default del backend al entregar
  "garantiaCondiciones": "Cubre solo el repuesto cambiado" // opcional
}
```
> **Fotos**: cada una lleva `momento` (`INGRESO` | `POST_REPARACION`; si se omite, `INGRESO`).
> Las de ingreso prueban la condición de entrada; las post, el trabajo (QA). **Cambió el formato:**
> antes era `string[]`, ahora es `{ url, momento }[]`.
> El **`numeroOrden`** NO se envía: lo genera el backend al crear (correlativo por taller con
> reinicio anual, ej. `ORD-2026-0042`) y es inmutable. El ingreso rápido también lo asigna; los
> flags de riesgo se pueden completar después editando la reparación.

> **PIN/patrón al escribir:** el alta acepta ambos campos pero su `201` no los devuelve. En un `PUT`,
> omitir el campo conserva el valor ya guardado; enviar string vacío (`""`, también si contiene solo
> espacios) lo borra. Nunca uses la respuesta de un alta/PUT/PATCH para reemplazar en el formulario el
> secreto que el usuario acaba de escribir. Al pasar a `ENTREGADO`, el backend borra ambos valores.

ReparacionResponse: `{ ...campos no sensibles de ReparacionRequest, numeroOrden, equipoMarca, equipoModelo, clienteId, clienteNombre, clienteApellido, clienteTelefono, codigoSeguimiento, tecnicoId, tecnicoNombre, fotos (FotoDTO[]), fechaConformidadEntrega, totalRepuestos, total, cobrado, saldo, estadoPago, mojado, trabajoEnPlaca, noTesteableAlIngreso, tieneBloqueoPantalla, tieneCuentaVinculada, clienteConoceCredenciales, riesgoCuentaSinCredenciales, garantiaDias, garantiaInicio, garantiaFin, garantiaCondiciones, garantiaVigente, esGarantia, reparacionOrigenId }`. Los campos sensibles excluidos son `patronDesbloqueo` y `pinDesbloqueo`.
- **Denormalizado**: cada reparación trae el `equipoMarca/Modelo` y los datos del cliente, así el listado/tablero es autocontenido (no hace falta cruzar con otros endpoints).
> **Contrato de credenciales:** `ReparacionResponse` **no contiene** `patronDesbloqueo` ni
> `pinDesbloqueo`. Es la respuesta segura usada por POST, PUT, PATCH, reclamos en garantía, listados,
> dashboard e ingreso rápido. Solo `GET /api/reparaciones/{id}` autenticado devuelve
> `ReparacionDetalleResponse`, que agrega esos dos campos (pueden ser `null`) y respeta el tenant.
> El seguimiento público nunca los expone. Después de `ENTREGADO`, el detalle devuelve ambos en `null`.
- `codigoSeguimiento`: código público para compartir con el cliente (ver §4.9).
- `totalRepuestos`: suma de los repuestos. `total`: mano de obra (`precioFinal ?? precioEstimado ?? 0`) + repuestos.
- **Estado de pago** (dimensión independiente del estado de reparación): `cobrado` (suma de cobros; **0 en planes FREE**, que no usan cobros), `saldo` = `max(0, total - cobrado)`, y `estadoPago` derivado: `SIN_COBRAR | PARCIAL | PAGADO`.
  - En el tablero mostrá **las dos dimensiones**: ej. chip de estado ("Listo") + chip de pago ("Falta cobrar $X" si `saldo > 0`).
  - **No bloquea la entrega**: se puede pasar a `ENTREGADO` con saldo pendiente (pago al retirar). El front decide si avisa.
- **`numeroOrden`**: correlativo por taller con reinicio anual (`ORD-2026-0042`). Útil para etiquetar/buscar el equipo en el estante. Inmutable.
- **Flags de riesgo del ingreso**: `mojado`, `trabajoEnPlaca`, `noTesteableAlIngreso`, `tieneBloqueoPantalla`, `tieneCuentaVinculada` (`NINGUNA|ICLOUD|GOOGLE|OTRA`), `clienteConoceCredenciales`.
  - **`riesgoCuentaSinCredenciales`** (derivado, solo lectura): `true` cuando `tieneCuentaVinculada != NINGUNA` y `!clienteConoceCredenciales`. Mostrá una **bandera roja**: *"Riesgo: equipo con cuenta activa sin credenciales. Puede no poder entregarse activado."*
- **`fechaConformidadEntrega`**: cuándo el cliente retiró conforme (anti-disputa). Se **sella automáticamente** al pasar la reparación a `ENTREGADO` (si no se mandó antes); también se puede setear a mano en el PUT.
- **Garantía**: al pasar a `ENTREGADO`, el backend fija `garantiaInicio` (hoy), `garantiaFin` (= inicio + `garantiaDias`, default **90**) y deja `garantiaCondiciones`. `garantiaVigente` (derivado) indica si todavía no venció. `esGarantia`/`reparacionOrigenId` marcan los retrabajos en garantía.
  - **Reclamo en garantía**: `POST /api/reparaciones/{id}/garantia` con `{ descripcionProblema }` crea una **reparación nueva** vinculada al original (mismo equipo, `esGarantia: true`, `reparacionOrigenId`). **No consume cupo** del plan FREE y **arranca sin precio** (`total: 0`); el taller cobra solo si el diagnóstico revela falla ajena (golpe/mojado nuevo).

**Avisar al cliente por WhatsApp:** `GET /api/reparaciones/{id}/whatsapp` → `{ url, telefono, mensaje, linkSeguimiento }`.
El front abre `url` (wa.me con mensaje prearmado que incluye el link de seguimiento). Útil al pasar a COMPLETADO.

**Cambiar estado** (`PATCH .../estado`): body JSON con el campo `estado`:
```json
{ "estado": "EN_PROCESO" }
```
(Header `Content-Type: application/json`.)
- Estado inexistente (no está en el enum) → `400`.
- **Transición no permitida** (el salto desde el estado actual no es legal) → **`409`**. Repetir el estado actual (X → X) es un no-op válido (`200`).

Errores: `404` si el equipo/reparación no es de tu taller; **`402` si alcanzaste el límite del plan**
(ver §6); `400` si se intenta borrar una reparación con cobros registrados. En ese caso el historial
de caja se preserva y el front debe mostrar el `message` sin quitar la reparación de la vista.

Estados posibles (enum `EstadoReparacion`):
`INGRESADO`, `EN_DIAGNOSTICO`, `PRESUPUESTADO`, `EN_PROCESO`, `ESPERANDO_REPUESTO`,
`ESPERANDO_ADICIONAL`, `NO_REPARABLE`, `COMPLETADO`, `LISTO_SIN_REPARAR`, `ENTREGADO`,
`ABANDONADO`, `CANCELADO`

**Máquina de estados (transiciones permitidas).** El backend valida el salto; el front
debería ofrecer solo las opciones legales según el estado actual:

| Desde | Hacia (permitidos) |
|-------|--------------------|
| `INGRESADO` | `EN_DIAGNOSTICO`, `PRESUPUESTADO` (presupuesto directo), `EN_PROCESO` (arreglo simple), `CANCELADO` |
| `EN_DIAGNOSTICO` | `PRESUPUESTADO`, `NO_REPARABLE`, `CANCELADO` |
| `PRESUPUESTADO` | `EN_PROCESO` (cliente aprueba), `LISTO_SIN_REPARAR` (rechaza), `CANCELADO` |
| `EN_PROCESO` | `ESPERANDO_REPUESTO`, `ESPERANDO_ADICIONAL`, `COMPLETADO`, `NO_REPARABLE` |
| `ESPERANDO_REPUESTO` | `EN_PROCESO`, `NO_REPARABLE`, `CANCELADO` |
| `ESPERANDO_ADICIONAL` | `EN_PROCESO` (aprueba), `COMPLETADO` (solo lo aprobado), `LISTO_SIN_REPARAR` (rechaza) |
| `NO_REPARABLE` | `LISTO_SIN_REPARAR` |
| `COMPLETADO` | `ENTREGADO`, `ABANDONADO` |
| `LISTO_SIN_REPARAR` | `ENTREGADO`, `ABANDONADO` |
| `ENTREGADO` / `ABANDONADO` / `CANCELADO` | *(terminales: sin salida)* |

---

#### `POST /api/reparaciones/ingreso-rapido` — carga rápida (1 paso)
Crea **cliente + equipo + reparación de una sola vez** con lo mínimo. Ideal para el mostrador:
después se completan los datos faltantes desde las pantallas de Cliente/Equipo/Reparación.

Request (solo lo imprescindible; `clienteApellido` y `precioEstimado` son opcionales):
```json
{
  "clienteNombre": "Marcos",
  "clienteApellido": "Pérez",       // opcional
  "clienteTelefono": "1144556677",
  "equipoMarca": "Apple",
  "equipoModelo": "iPhone 12",
  "descripcionProblema": "Pantalla rota",
  "precioEstimado": 80000            // opcional
}
```
Respuesta `201`:
```json
{
  "clienteId": 1,
  "equipoId": 1,
  "clienteNuevo": true,             // false = se reutilizó un cliente existente
  "reparacion": { "id": 1, "equipoId": 1, "descripcionProblema": "Pantalla rota", "estado": "INGRESADO", "precioEstimado": 80000, "precioFinal": null, "fechaIngreso": null, "fechaEstimadaEntrega": null, "fechaEntrega": null }
}
```
Comportamiento:
- Si ya existe un cliente con ese **teléfono** en el taller, **lo reutiliza** (`clienteNuevo:false`) en vez de duplicarlo; crea siempre un equipo nuevo.
- Devuelve `clienteId` y `equipoId` para que el front pueda enlazar a "completar datos" del cliente/equipo.
- Aplica el límite del plan igual que el alta normal → puede dar **`402`**.

---

### 4.6 Repuestos — requiere token  (`/api/repuestos`)

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST   | `/api/repuestos` | RepuestoRequest | `201` RepuestoResponse |
| PUT    | `/api/repuestos/{id}` | RepuestoRequest | `200` RepuestoResponse |
| GET    | `/api/repuestos/{id}` | — | `200` RepuestoResponse |
| GET    | `/api/repuestos?q=&page=&size=` | — | `200` Page de RepuestoResponse |
| GET    | `/api/repuestos/reparacion/{reparacionId}` | — | `200` RepuestoResponse[] |
| DELETE | `/api/repuestos/{id}` | — | `204` |

RepuestoRequest:
```json
{
  "nombre": "Pantalla",    // obligatorio
  "descripcion": "OLED",   // opcional
  "precio": 8000.00,       // obligatorio, decimal
  "reparacionId": 1,       // opcional (puede cargarse sin asignar)
  "articuloId": 5,         // opcional: enlaza al inventario y DESCUENTA stock
  "cantidad": 2            // opcional, default 1 (cuánto descontar del stock)
}
```
RepuestoResponse: `{ id, nombre, descripcion, precio, reparacionId, reparacionEquipo, articuloId, cantidad }`
- `reparacionEquipo`: label "Marca Modelo" de la reparación asociada (`null` si no tiene reparación).
> Si mandás `articuloId`, el backend **descuenta `cantidad` del stock** (400 si no alcanza) y lo **repone** si borrás el repuesto. Ver inventario en §4.12.

---

### 4.7 Pagos / Upgrade a PRO — requiere token  (`/api/pagos`)

Suscripción PRO con **cobro mensual recurrente** vía MercadoPago (preapproval).

El precio contractual es **ARS 24.900 por mes** (`24900.00`). El monto y la moneda los fija el backend:
el frontend no los envía ni debe calcularlos.

#### `POST /api/pagos/suscripcion`
Inicia el checkout. No lleva body (el taller sale del token). Devuelve la URL de MercadoPago.
```json
{
  "preapprovalId": "2c938084abc...",
  "initPoint": "https://www.mercadopago.com.ar/subscriptions/checkout?preapproval_id=..."
}
```
El front **redirige** al usuario a `initPoint` (`window.location.href = data.initPoint`).
Al terminar, MercadoPago lo devuelve a `MP_BACK_URL` (por defecto `/suscripcion/resultado` del front).
Cuando MP está habilitado, esa URL debe ser **HTTPS**. Para probar el retorno desde un frontend local
se necesita una URL HTTPS pública/túnel; `http://localhost:5173/...` sirve únicamente con MP apagado.

- El backend valida la preferencia recibida contra su monto/moneda, `external_reference`,
  `collector_id: MP_COLLECTOR_ID` y `application_id: MP_APPLICATION_ID`, además de exigir un
  `initPoint` HTTPS de MercadoPago. Si algo no coincide, no entrega el checkout al front.
- `MP_CHECKOUT_ENABLED=false` es el **default seguro** y un kill switch solo para crear nuevos
  checkouts: el POST devuelve `502` ("Los nuevos checkouts están temporalmente deshabilitados"), pero
  siguen funcionando webhooks, cancelación y reconciliación. Se cambia a `true` únicamente después de
  aprobar sandbox. `MP_ENABLED=false` desactiva las llamadas de la integración completa.
- El POST es **idempotente del lado backend**: persiste una `external_reference` y una
  `X-Idempotency-Key` estables antes de llamar a MP. Ante timeout/`502`, el front puede reintentar el
  mismo POST; no debe generar ni mandar una clave propia. El backend reutiliza el intento recuperable
  y, si ya existe un checkout pendiente con URL, devuelve el mismo `preapprovalId`/`initPoint`.
- Si otro request ya lo está creando o ya existe una suscripción activa/pausada, devuelve `409`; mostrá
  el `message` y re-consultá la suscripción en vez de abrir dos checkouts.
- Tras el pago, el plan **no cambia al instante**: se confirma por webhook (server-to-server). El front debe **re-consultar `GET /api/suscripcion`** al volver (y/o reintentar unos segundos) para ver `plan: "PRO"` / `estado: "ACTIVA"`.

#### `POST /api/pagos/suscripcion/cancelar` — solo ADMIN
Cancela la suscripción PRO (cancela el preapproval en MercadoPago si existe) y **baja a plan FREE**
(el taller sigue operando con el tope gratuito). Devuelve la suscripción actualizada (`200`).
Si hay un preapproval remoto y MP está apagado o la cancelación remota falla, devuelve `502` y conserva
el plan/estado local para no dejar un cobro activo escondido detrás de una baja local.

#### `POST /api/pagos/webhook` — PÚBLICO (uso interno de MercadoPago)
Lo llama MercadoPago, **no el frontend**. Los eventos se guardan y procesan de forma durable e idempotente;
los reintentos y la reconciliación no duplican efectos, y un evento histórico fuera de orden no puede
revertir un estado de pago más nuevo. El frontend solo consulta `GET /api/suscripcion`.

El panel debe enviar `subscription_preapproval`, `subscription_authorized_payment` y `payment`. Para
`payment`, el backend consulta el recurso remoto validado y dispara conciliación; nunca toma como
verdad el payload recibido por webhook.

Estados relevantes del preapproval:

- `pending`: no activa PRO por sí solo. Si ese vínculo ya había concedido PRO, pasa a
  `PRO/VENCIDA` hasta recibir una confirmación autorizada; un TRIAL/FREE no se convierte en PRO.
- `authorized`: `PRO/ACTIVA`, salvo que el pago autorizado más reciente esté en un estado bloqueante.
- `paused`: conserva `plan: "PRO"`, pasa a `estado: "VENCIDA"` y pierde los entitlements.
- `canceled`/`cancelled`: vuelve a `FREE/ACTIVA`.
- Desconocido: nunca concede acceso por defecto y cierra un entitlement PRO previamente concedido
  dejándolo en `PRO/VENCIDA`.

Estados relevantes de cada cobro autorizado:

- `approved`: activa `PRO/ACTIVA` únicamente si el preapproval vigente está `authorized`; con
  `pending`, `paused`, cancelado o desconocido se audita sin abrir acceso.
- `rejected`, `cancelled`/`canceled`, `refunded` o `charged_back`: deja `PRO/VENCIDA` y cierra
  los entitlements; un `approved` posterior para la misma factura puede reactivar la suscripción.

---

### 4.8 Dashboard — requiere token  (`/api/dashboard`)

#### `GET /api/dashboard`
Métricas del taller para la pantalla de inicio.
```json
{
  // un contador por CADA estado del enum (12 claves: INGRESADO, EN_DIAGNOSTICO, PRESUPUESTADO,
  // EN_PROCESO, ESPERANDO_REPUESTO, ESPERANDO_ADICIONAL, NO_REPARABLE, COMPLETADO,
  // LISTO_SIN_REPARAR, ENTREGADO, ABANDONADO, CANCELADO)
  "reparacionesPorEstado": { "INGRESADO": 3, "EN_PROCESO": 1, "COMPLETADO": 0, "ENTREGADO": 0, "...": 0 },
  "totalReparaciones": 4,
  "reparacionesEsteMes": 4,
  "equiposListos": 0,
  "articulosStockBajo": 1,
  "plan": "PRO",
  "estadoSuscripcion": "ACTIVA",
  "limiteReparacionesMes": null,
  "ultimasReparaciones": [ /* últimas 5 ReparacionResponse (con equipo+cliente y estado de pago) */ ]
}
```

---

### 4.9 Seguimiento público — SIN token  (`/api/seguimiento`)

#### `GET /api/seguimiento/{codigo}`
Consulta pública (sin login) del estado de una reparación por su `codigoSeguimiento`.
Pensado para que el cliente del taller siga su equipo. Datos mínimos, sin info sensible.
```json
{
  "codigo": "W45TME2L",
  "estado": "INGRESADO",
  "marca": "Apple",
  "modelo": "iPhone 13",
  "taller": "MVGR Reparaciones",
  "fechaIngreso": null,
  "fechaEstimadaEntrega": null
}
```
`404` si el código no existe. La URL pública que se comparte es `{APP_PUBLIC_URL}/seguimiento/{codigo}`
(la arma el backend en el link de WhatsApp). La respuesta incluye `presupuesto` (el último, o `null`).

**Aprobación del presupuesto por el cliente (público, sin token):**
- `POST /api/seguimiento/{codigo}/presupuesto/aprobar` → marca APROBADO el presupuesto pendiente.
- `POST /api/seguimiento/{codigo}/presupuesto/rechazar` → marca RECHAZADO.
- `400` si no hay un presupuesto PENDIENTE para responder.

---

### 4.10 Usuarios / Empleados — solo ADMIN  (`/api/usuarios`)

Los empleados nuevos se crean con `emailVerificado: false`. Después de confirmar su alta en la
base de datos reciben el mismo enlace de verificación que un titular. Pueden iniciar sesión y
reenviar el enlace, pero no acceder a datos u operaciones hasta confirmarlo. El alta no altera
el estado de verificación de los usuarios existentes.

Gestión de los empleados del taller. **Todo el grupo requiere rol ADMIN** (un USER recibe `403`).
`ADMIN` representa al **titular único** del taller; no es un nivel asignable desde esta API.

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST   | `/api/usuarios` | CrearUsuario | `201` UsuarioResponse |
| GET    | `/api/usuarios` | — | `200` UsuarioResponse[] |
| GET    | `/api/usuarios/{id}` | — | `200` UsuarioResponse |
| PATCH  | `/api/usuarios/{id}` | `{ "active"? }` | `200` UsuarioResponse |

CrearUsuario: `{ "username", "email", "password", "role"? }`. Todo empleado se persiste como
`USER`. El campo `role` es transitorio por compatibilidad: puede omitirse o ser `USER`; enviar
`ADMIN` devuelve `400 EMPLEADO_DEBE_SER_USER` y no crea el usuario.
> **PRO**: el plan FREE permite **1 usuario** (el dueño). Agregar empleados requiere PRO → si no, `402`. Ver `funciones.empleadosMultiples` en §4.2.
UsuarioResponse: `{ id, username, email, role, active }`.

- El rol no se edita. Un cliente legacy puede repetir el rol actual como no-op; intentar promover un
  empleado o degradar al titular devuelve `400 ROL_USUARIO_INMUTABLE`.
- La base impide más de un `ADMIN` por taller. Todavía no existe transferencia de titularidad.
- Un usuario **desactivado** (`active:false`) no puede loguear (`401`) y sus tokens ya emitidos
  **dejan de funcionar al instante** (las requests pasan a dar `403`).
- Guarda: un ADMIN **no puede desactivarse a sí mismo** (`400`).
- `400` si el email ya está en uso.

---

### 4.11 Presupuestos  (`/api/reparaciones/{reparacionId}/presupuestos`) — requiere token

Presupuesto de una reparación, con ítems discriminados, validez y aprobación del cliente.

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST   | `/api/reparaciones/{id}/presupuestos` | PresupuestoRequest | `201` PresupuestoResponse |
| GET    | `/api/reparaciones/{id}/presupuestos` | — | `200` PresupuestoResponse[] (más nuevo primero) |
| POST   | `/api/reparaciones/{id}/presupuestos/{presupuestoId}/aprobar` | — | `200` PresupuestoResponse |
| POST   | `/api/reparaciones/{id}/presupuestos/{presupuestoId}/rechazar` | — | `200` PresupuestoResponse |
| POST   | `/api/reparaciones/{id}/presupuestos/{presupuestoId}/represupuestar` | PresupuestoRequest (opcional) | `201` PresupuestoResponse |

PresupuestoRequest:
```json
{
  "items": [
    { "descripcion": "Mano de obra", "cantidad": 1, "precioUnitario": 12000, "tipoItem": "MANO_DE_OBRA" },
    { "descripcion": "Pantalla", "cantidad": 1, "precioUnitario": 30000, "tipoItem": "REPUESTO", "calidad": "ALTERNATIVO" }
  ],
  "observaciones": "Demora 48hs",  // opcional
  "tipo": "ORIGINAL",              // opcional: ORIGINAL (default) | ADICIONAL
  "validezDias": 7                 // opcional: default 7
}
```
- `tipoItem`: `MANO_DE_OBRA` (default si se omite) | `REPUESTO`. `calidad` (solo repuestos, opcional): `ORIGINAL | ALTERNATIVO | USADO_REACONDICIONADO`.

PresupuestoResponse: `{ id, reparacionId, estado, tipo, items[], total, manoDeObraTotal, repuestosTotal, validezDias, validoHasta, vencido, observaciones, fechaRespuesta, createdAt }`
- `estado`: `PENDIENTE | APROBADO | RECHAZADO | VENCIDO`. **VENCIDO es derivado** (un PENDIENTE cuyo `validoHasta` ya pasó); `vencido: true` lo marca también como bool. `total` = Σ cantidad×precioUnitario; `manoDeObraTotal`/`repuestosTotal` lo discriminan.
- **Aprobar/rechazar**: lo puede hacer el **taller** (endpoints de arriba) o el **cliente** desde el link público (§4.9). Un presupuesto **vencido o ya respondido** → `400`.
- **Re-presupuestar**: clona el presupuesto (mismos ítems) en uno nuevo PENDIENTE con validez fresca; si mandás `items` en el body, usa esos (precios nuevos). Útil cuando venció.
- **Auto-estado de la reparación** (best-effort, respeta la máquina de estados): crear ORIGINAL → `PRESUPUESTADO`; crear ADICIONAL → `ESPERANDO_ADICIONAL`; aprobar → `EN_PROCESO`; rechazar original → `LISTO_SIN_REPARAR`. Si el salto no es legal desde el estado actual, no se fuerza (no rompe).

---

### 4.12 Inventario — requiere token · **PRO**  (`/api/inventario`)
> Función PRO: con plan FREE todos estos endpoints devuelven `402`. Ver `funciones.inventario` en §4.2.

Catálogo de artículos con stock.

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST   | `/api/inventario` | ArticuloRequest | `201` ArticuloResponse |
| PUT    | `/api/inventario/{id}` | ArticuloRequest | `200` ArticuloResponse |
| GET    | `/api/inventario/{id}` | — | `200` ArticuloResponse |
| GET    | `/api/inventario?q=&page=&size=` | — | `200` Page de ArticuloResponse |
| GET    | `/api/inventario/stock-bajo` | — | `200` ArticuloResponse[] (stock ≤ mínimo) |
| GET    | `/api/inventario/precios-atrasados?q=` | — | `200` ArticuloResponse[] (ADMIN; precio < 95 % del sugerido, el más atrasado primero) |
| GET    | `/api/precios/config` | — | `200` `{dolar, dolarOficial, dolarPropio, recargo}` (ADMIN) |
| PUT    | `/api/precios/config` | `{dolarPropio, recargo}` | `200` igual que el GET (ADMIN; reemplaza ambos, null borra) |
| POST   | `/api/inventario/{id}/ajuste` | `{ "delta": 10, "motivo": "compra" }` | `200` ArticuloResponse |
| DELETE | `/api/inventario/{id}` | — | `204` (solo ADMIN) |

ArticuloRequest: `{ nombre, descripcion?, sku?, precio, costo?, stock?, stockMinimo? }`
ArticuloResponse: `{ id, nombre, descripcion, sku, precio, costo, stock, stockMinimo, activo, stockBajo }`
- El **stock no se cambia con PUT**: se mueve con `/ajuste` (delta + entrada / − salida; 400 si queda negativo).
- El stock también **baja automáticamente** al usar el artículo como repuesto en una reparación (§4.6) y se **repone** al borrar ese repuesto.
- `stockBajo:true` cuando `stock ≤ stockMinimo`; el dashboard trae el contador `articulosStockBajo`.

---

### 4.13 Cobros manuales, datos de cobro y resumen digital — requiere token · **PRO**

Esta función registra manualmente pagos que el taller recibió por fuera de OrdenFix. No inicia una
transferencia, no consulta cuentas bancarias o billeteras, no concilia acreditaciones y no genera un
comprobante fiscal. `referencia` es una nota externa informada por el taller, no una confirmación de
pago de Mercado Pago ni de otra entidad.

> Función PRO: con el entitlement `funciones.cobros:false`, todos estos endpoints devuelven `402`.
> ADMIN y USER pueden leer/registrar la operatoria; anular movimientos y modificar los datos públicos
> de cobro son acciones exclusivas de ADMIN.

#### Cobros de una reparación (`/api/reparaciones/{reparacionId}`)

| Método | Ruta | Body | Resp |
|--------|------|------|------|
| POST | `/cobros` | CobroRequest | `201` CobroResponse |
| GET | `/cobros` | — | `200` CobrosReparacion |
| POST | `/cobros/{cobroId}/anulacion` | `{ "motivo": "..." }` | `200` CobroResponse (solo ADMIN) |
| DELETE | `/cobros/{cobroId}` | — | `204` (solo ADMIN; alias legado deprecado) |
| GET | `/resumen-digital` | — | `200` ResumenDigitalOrden |
| GET | `/recibo` | — | `200` ResumenDigitalOrden (alias legado deprecado) |

CobroRequest:

```json
{
  "monto": 20000.00,
  "metodo": "TRANSFERENCIA",
  "referencia": "Operación 123456",
  "observaciones": "Seña"
}
```

- `monto`: obligatorio, mayor que cero, hasta 8 enteros y 2 decimales.
- `metodo`: `EFECTIVO | TRANSFERENCIA | TARJETA | MERCADOPAGO | OTRO`.
- `referencia`: opcional, máximo 120; se recorta y un blanco se guarda como `null`.
- `observaciones`: opcional, máximo 255; es información interna y no aparece en el resumen digital.
- El alta toma un lock sobre la reparación. Si el monto supera el pendiente, responde `409` con
  `code:"COBRO_SUPERA_SALDO"` y `details` (`reparacionId`, `total`, `cobrado`, `monto`, `pendiente`).
- Editar la mano de obra o los repuestos tampoco puede aumentar un excedente: responde `409` con
  `code:"TOTAL_MENOR_QUE_COBRADO"`. Un registro histórico ya inconsistente sí puede corregirse en
  pasos que reduzcan su excedente.

CobroResponse:

```json
{
  "id": 91,
  "reparacionId": 42,
  "monto": 20000.00,
  "metodo": "TRANSFERENCIA",
  "referencia": "Operación 123456",
  "observaciones": "Seña",
  "fecha": "2026-08-23T15:10:00",
  "estado": "ACTIVO",
  "anuladoAt": null,
  "anuladoPorNombre": null,
  "motivoAnulacion": null
}
```

`GET /cobros` devuelve los movimientos activos y anulados, más nuevos primero. Los importes derivados
consideran **sólo activos**:

```json
{
  "total": 80000.00,
  "cobrado": 20000.00,
  "saldo": 60000.00,
  "excedente": 0,
  "requiereRevision": false,
  "pagado": false,
  "cobros": [ /* CobroResponse[] */ ]
}
```

`saldo = max(total - cobrado, 0)` y `excedente = max(cobrado - total, 0)`: nunca se representa un
saldo negativo. `requiereRevision:true` identifica datos históricos con cobros activos por encima del
total actual.

La anulación canónica requiere `motivo` no vacío (máximo 255), conserva el cobro original y completa
`estado:"ANULADO"`, `anuladoAt`, `anuladoPorNombre` y `motivoAnulacion`. Repetirla responde `409` con
`code:"COBRO_YA_ANULADO"`. El `DELETE` legado es idempotente, registra el motivo técnico
`"Anulación mediante endpoint legado"` y no debe usarse en integraciones nuevas.

#### Datos opcionales para recibir pagos (`/api/taller/datos-cobro`)

| Método | Ruta | Body / respuesta | Rol |
|--------|------|------------------|-----|
| GET | `/api/taller/datos-cobro` | `200` DatosCobro | ADMIN / USER |
| PUT | `/api/taller/datos-cobro` | DatosCobroRequest → `200` DatosCobro | ADMIN |
| GET | `/api/taller/datos-cobro/qr` | `200 image/png` | ADMIN / USER |
| PUT | `/api/taller/datos-cobro/qr` | `multipart/form-data`, parte `file` → `200` DatosCobro | ADMIN |
| DELETE | `/api/taller/datos-cobro/qr` | `200` DatosCobro | ADMIN |

```json
{
  "alias": "celexpress.mp",
  "titular": "CelExpress SRL",
  "entidad": "Mercado Pago",
  "mostrarEnResumen": true,
  "qrDisponible": true,
  "qrVersion": "8de3...sha256-de-64-caracteres...1af0"
}
```

El `PUT` de metadatos **reemplaza el recurso completo**: `alias` (máx. 120), `titular` (máx. 160) y
`entidad` (máx. 120) aceptan `null`; blanco también los limpia. `mostrarEnResumen` es obligatorio. El
QR es un subrecurso separado, por lo que este `PUT` no lo modifica.

El upload acepta bytes PNG o JPEG reales de hasta **1 MiB**, máximo **1024×1024** y **1 megapíxel**;
el backend inspecciona la imagen, la vuelve a codificar como PNG y recién entonces reemplaza la vigente.
Un archivo inválido no pisa el QR anterior. Errores estables: `400 code:"QR_COBRO_INVALIDO"`,
`413 code:"ARCHIVO_DEMASIADO_GRAN"` y, al leer un QR inexistente,
`404 code:"QR_COBRO_NO_CONFIGURADO"`.

`GET /qr` devuelve `Content-Type:image/png`, `Cache-Control:private, no-store` y un `ETag` basado en el
SHA-256. `qrVersion` es ese SHA-256 y permite invalidar el blob en memoria cuando cambia; nunca es la
imagen ni una URL pública. El QR y sus metadatos siempre se resuelven desde el tenant del JWT.

#### Resumen digital de la orden

`GET /api/reparaciones/{id}/resumen-digital` es el contrato canónico. El endpoint deprecado
`GET /api/reparaciones/{id}/recibo` devuelve **exactamente el mismo JSON** durante la transición; el
frontend nuevo no debe presentar acciones de impresión ni describirlo como recibo fiscal.

```json
{
  "numeroOrden": "ORD-2026-0042",
  "codigoSeguimiento": "W45TME2L",
  "fecha": "2026-08-20T10:30:00",
  "estado": "EN_PROCESO",
  "taller": { "nombre": "CelExpress", "telefono": "1133334444" },
  "cliente": { "nombre": "Ana", "apellido": "Pérez", "telefono": "1144445555" },
  "equipo": {
    "marca": "Apple",
    "modelo": "iPhone 13",
    "descripcionProblema": "No enciende"
  },
  "detalle": {
    "repuestos": [
      { "nombre": "Pantalla", "cantidad": 1, "precioUnitario": 50000, "subtotal": 50000 }
    ],
    "manoDeObra": 30000,
    "totalRepuestos": 50000
  },
  "importes": {
    "total": 80000,
    "cobrado": 20000,
    "saldo": 60000,
    "excedente": 0,
    "requiereRevision": false,
    "pagado": false
  },
  "pagos": [
    {
      "fecha": "2026-08-23T15:10:00",
      "monto": 20000,
      "metodo": "TRANSFERENCIA",
      "referencia": "Operación 123456"
    }
  ],
  "datosCobro": {
    "alias": "celexpress.mp",
    "titular": "CelExpress SRL",
    "entidad": "Mercado Pago",
    "qrDisponible": true,
    "qrVersion": "8de3...sha256-de-64-caracteres...1af0"
  },
  "documentoFiscal": false,
  "leyenda": "Documento informativo. No es factura ni comprobante fiscal y no reemplaza los emitidos por ARCA.",
  "reparacionId": 42
}
```

- `pagos` incluye sólo cobros activos, en orden cronológico, y deliberadamente no expone IDs,
  observaciones internas ni datos de anulación.
- `datosCobro` es `null` si no hay saldo pendiente, si `mostrarEnResumen:false` o si el taller no
  configuró ningún texto ni QR. Puede contener sólo QR o sólo campos de texto.
- Para compatibilidad temporal, el JSON también incluye aliases planos del contrato anterior:
  `tallerNombre`, `tallerTelefono`, `clienteNombre`, `clienteApellido`, `clienteTelefono`,
  `equipoMarca`, `equipoModelo`, `descripcionProblema`, `repuestos`, `manoDeObra`,
  `totalRepuestos`, `total`, `cobrado`, `saldo`, `excedente`, `requiereRevision` y `pagado`.
  Integraciones nuevas deben consumir la estructura anidada.
- `documentoFiscal` siempre es `false` y la `leyenda` debe mostrarse sin reinterpretarla como factura,
  comprobante de pago o recibo legal.

#### Cobros registrados por período (ruta técnica `/api/caja`)

| Método | Ruta | Resp |
|--------|------|------|
| GET | `/api/caja?desde=YYYY-MM-DD&hasta=YYYY-MM-DD` | `200` CajaResumen |

Sin params consulta **hoy**. Devuelve `{ desde, hasta, totalCobrado, cantidad, porMetodo: {
EFECTIVO, TRANSFERENCIA, TARJETA, MERCADOPAGO, OTRO }, cobros: CobroResponse[] }` y excluye anulados.
Representa sólo lo cargado manualmente en OrdenFix dentro del período inclusivo; no contempla egresos,
gastos, comisiones ni acreditaciones reales, y no es el saldo de una cuenta o billetera.

---

### 4.14 Exportar datos — solo ADMIN  (`/api/export`)

El dueño del taller se descarga **todos sus datos** en un Excel (disponible en todos los planes).

| Método | Ruta | Resp |
|--------|------|------|
| GET | `/api/export/excel` | `200` archivo `.xlsx` (binario) |

- Devuelve un `.xlsx` con 4 hojas: **Clientes**, **Órdenes** (estado, técnico, total/cobrado/saldo, estado de pago, garantía), **Cobros** y **Presupuestos**.
- Responde con `Content-Disposition: attachment; filename="ordenfix-export-YYYY-MM-DD.xlsx"`.
- En el front: pedirlo con `responseType: 'blob'` (Axios) y disparar la descarga:

```ts
const { data } = await api.get('/api/export/excel', { responseType: 'blob' });
const url = URL.createObjectURL(data);
const a = document.createElement('a');
a.href = url;
a.download = `ordenfix-export-${new Date().toISOString().slice(0, 10)}.xlsx`;
a.click();
URL.revokeObjectURL(url);
```

- Empleado con rol USER → `403`. Botón sugerido: "Exportar mis datos" en Configuración.

---

### 4.15 Ganancias — solo ADMIN  (`/api/ganancias`)

Resumen de lo trabajado y ganado: reparaciones **entregadas** (por fecha de entrega, en hora de Argentina) de un mes o de un rango de días.

| Método | Ruta | Resp |
|--------|------|------|
| GET | `/api/ganancias` | `200` mes actual |
| GET | `/api/ganancias?mes=AAAA-MM` | `200` ese mes (desde 2020-01, no futuro) |
| GET | `/api/ganancias?desde=AAAA-MM-DD&hasta=AAAA-MM-DD` | `200` rango de días, ambos extremos incluidos |
| GET | `/api/ganancias?mes=AAAA-MM&inflacionEstimada=true` | `200` estima la inflación pendiente con la del mes anterior |

- `mes` y el rango son excluyentes; `desde` y `hasta` van siempre juntos. Empleado con rol USER → `403`.
- Reglas del rango: `desde <= hasta <= hoy` (hoy en hora de Argentina) y como máximo **366 días**.
- Respuesta (igual para mes y rango): `mes`, `desde`, `hasta`, `enCurso`, `reparaciones`, `total`, `costoRepuestos`, `ganancia`, `sinCosto[]`, `anterior`, `comparacion`, `sinComparacion`, `estimacionDisponible`.
  - Con `mes` (o sin parámetros): `desde`/`hasta` son el primer y el último día del mes; el resto no cambia.
  - Con rango: `mes` es `null`, `enCurso` es `true` si `hasta` es hoy, `anterior` y `comparacion` son `null` y `sinComparacion` es `"RANGO"` (la comparación con el mes anterior y la inflación solo existe para un mes entero).
- **Inflación estimada.** El INDEC publica la inflación de un mes recién a mitad del mes siguiente. Si el mes pedido está **cerrado**, tiene mes anterior con reparaciones, su inflación **no** está publicada y la del mes anterior **sí**, la respuesta trae `estimacionDisponible: {mes: "AAAA-MM", inflacion: <tasa del mes anterior>}` (el resto sigue igual: `comparacion: null`, `sinComparacion: "INFLACION_PENDIENTE"`). Con `inflacionEstimada=true` esa estimación se aplica: `comparacion` se calcula con esa tasa, `sinComparacion` es `null`, `estimacionDisponible` es `null` y `comparacion` trae `estimada: true` e `inflacionDe: "AAAA-MM"` (el mes de la tasa usada). `comparacion.estimada` (`false`) e `inflacionDe` (`null`) existen siempre que haya comparación. Nunca se estima el mes en curso (sigue `MES_EN_CURSO`), ni si la inflación del mes ya está publicada, ni sin tasa del mes anterior; con rango el parámetro se ignora y `estimacionDisponible` es `null`. Cuando se publique la inflación real, la misma consulta devuelve la comparación normal.
- `inflacionEstimada` solo acepta `true` o `false` (ausente = `false`); otro valor → `400` `PARAMETRO_INVALIDO`.
- Errores `400` (`code`): `RANGO_INVALIDO` (fecha mal formada, `desde` posterior a `hasta`, falta uno de los dos, o mezclado con `mes`), `RANGO_MUY_LARGO` (más de 366 días), `RANGO_FUTURO` (`hasta` posterior a hoy). Los de `mes` siguen siendo `MES_INVALIDO`, `MES_FUTURO`, `MES_MUY_ANTIGUO`.

---

## 5. Formato de error (todos los endpoints)

```json
{
  "timestamp": "2026-06-16T22:02:21.43",
  "status": 402,
  "error": "Límite del plan alcanzado",
  "message": "Alcanzaste el límite de 25 reparaciones por mes del plan FREE...",
  "path": "/api/reparaciones"
}
```

`code` y `details` se omiten cuando el error no define un contrato de negocio específico. Para
decisiones de UI usá `status` + `code`; `message` es texto mostrable, no un identificador estable.
Por ejemplo, un conflicto de cobro agrega:

```json
{
  "timestamp": "2026-08-23T15:10:00",
  "status": 409,
  "error": "Conflicto de estado",
  "message": "El monto supera el pendiente de cobro.",
  "path": "/api/reparaciones/42/cobros",
  "code": "COBRO_SUPERA_SALDO",
  "details": {
    "reparacionId": 42,
    "total": 80000,
    "cobrado": 70000,
    "monto": 20000,
    "pendiente": 10000
  }
}
```

| Código | Significado | Qué hace el front |
|--------|-------------|-------------------|
| 400 | Validación / dato inválido (incl. teléfono duplicado al crear cliente) | Mostrar `message` en el form/toast |
| 401 | Login rechazado; también firma inválida del webhook, que el frontend no invoca | No crear sesión / volver a `/login` |
| 402 | **Límite del plan / suscripción no vigente** | Modal "Pasá a PRO" con el `message` |
| 403 | Token ausente/inválido/revocado, usuario/taller desactivado o rol insuficiente | Validar sesión base; logout si falla, o "sin permisos" si la sesión sigue válida |
| 404 | No encontrado (o recurso de otro taller) | "No existe" |
| 409 | Conflicto: unicidad, transición ilegal, checkout MP o invariantes de cobro (`COBRO_SUPERA_SALDO`, `TOTAL_MENOR_QUE_COBRADO`, `COBRO_YA_ANULADO`) | Resolver por `code`, conservar el formulario y mostrar `message` |
| 413 | QR por encima de 1 MiB (`ARCHIVO_DEMASIADO_GRAN`) | Conservar el QR vigente y pedir una imagen menor |
| 429 | Demasiadas solicitudes en login, registro, recuperación, seguimiento público o webhook MP | Mostrar espera, respetar `Retry-After` y no reintentar en loop |
| 500 | Error interno (mensaje genérico) | Toast genérico "Intentá más tarde" |
| 502 | Falló MP o están pausados los nuevos checkouts | Toast con `message`; el POST de checkout se puede reintentar |
| 503 | Servicio o contrato requerido temporalmente indisponible | Bloquear la acción dependiente, respetar `Retry-After` si existe y ofrecer reintento |

Los endpoints limitados —login, registro, recuperación/verificación, seguimiento, webhook y los GET
públicos de `/api/legales/documentos`— incluyen `X-RateLimit-Limit` y `X-RateLimit-Remaining`; al
rechazar agregan `Retry-After` en segundos. El frontend no llama al webhook, pero debe respetar estos
headers en los otros endpoints públicos.

---

## 6. Freemium / límites de plan

- `estado: "TRIAL"` (aunque `plan: "FREE"`): reparaciones **ilimitadas** + funciones PRO completas.
- `plan: "FREE"` + `estado: "ACTIVA"`: tope de **25 reparaciones por mes** (configurable por env
  `FREE_MAX_REPARACIONES`) y sin inventario, funciones de cobros ni multi-empleado.
- `plan: "PRO"` + `estado: "ACTIVA"`: reparaciones **ilimitadas** + funciones PRO.
- **Cómo cuenta:** suma 1 por cada reparación **creada** (`POST /api/reparaciones` o `/ingreso-rapido`).
  - **Borrar una reparación NO baja el contador** (no se puede esquivar el límite).
  - El contador **se reinicia el día 1 de cada mes** (mes calendario).
- Suscripción `VENCIDA`/`CANCELADA`: bloquea la creación de reparaciones y no concede funciones PRO.
- Al superar el tope, crear una reparación devuelve **`402`** con un `message` accionable.
- El front lee `GET /api/suscripcion` → `reparacionesEsteMes` / `limiteReparacionesMes` (null = ilimitado)
  y `funciones` como fuente de verdad para mostrar consumo/permisos y el modal de upgrade ante un 402.
  No deduzcas los entitlements solo desde `plan`, porque durante TRIAL el plan puede ser FREE.
- Al vencer el TRIAL, el backend pasa la suscripción a `FREE/ACTIVA`; recién entonces aplica el límite
  mensual y se cierran las funciones PRO.

**Flujo de upgrade a PRO:**
1. Ante el 402 (o desde la pantalla de Plan), el usuario toca "Pasar a PRO".
2. `POST /api/pagos/suscripcion` → tomás `initPoint` y hacés `window.location.href = initPoint`.
3. El usuario paga en MercadoPago y vuelve a `MP_BACK_URL` (`/suscripcion/resultado`).
4. En esa página, re-consultás `GET /api/suscripcion` con reintentos acotados hasta ver
   `plan: "PRO"` + `estado: "ACTIVA"`. Si todavía no se confirmó, mostrás "Pago pendiente" y
   permitís volver a consultar; `plan: "FREE"` durante TRIAL no significa que el pago haya fallado.

---

## 7. Setup recomendado (React + Vite + TS + Axios)

`src/api/client.ts`:
```ts
import axios from "axios";

export const api = axios.create({
  baseURL: import.meta.env.VITE_API_URL ?? "http://localhost:8080",
});

api.interceptors.request.use((config) => {
  const token = localStorage.getItem("token");
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

api.interceptors.response.use(
  (res) => res,
  (err) => {
    if (err.response?.status === 401) {
      localStorage.removeItem("token");
      window.location.href = "/login";
    }
    // Un 403 requiere contexto: puede ser rol insuficiente o sesión revocada.
    // Validá la sesión con GET /api/suscripcion antes de desloguear globalmente.
    // Para 429, respetá Number(err.response.headers["retry-after"]).
    // err.response.data.message trae el mensaje del backend para toasts
    return Promise.reject(err);
  }
);
```

`src/api/types.ts`:
```ts
export type Plan = "FREE" | "PRO";
export type EstadoSuscripcion = "TRIAL" | "ACTIVA" | "VENCIDA" | "CANCELADA";
export type EstadoReparacion =
  | "INGRESADO" | "EN_DIAGNOSTICO" | "PRESUPUESTADO" | "EN_PROCESO"
  | "ESPERANDO_REPUESTO" | "ESPERANDO_ADICIONAL" | "NO_REPARABLE"
  | "COMPLETADO" | "LISTO_SIN_REPARAR" | "ENTREGADO" | "ABANDONADO" | "CANCELADO";
export type EstadoPago = "SIN_COBRAR" | "PARCIAL" | "PAGADO";
export type CuentaVinculada = "NINGUNA" | "ICLOUD" | "GOOGLE" | "OTRA";
export type MomentoFoto = "INGRESO" | "POST_REPARACION";
export interface Foto { url: string; momento: MomentoFoto; }
export type UserRole = "ADMIN" | "USER";

export interface AuthResponse { token: string; type: string; email: string; emailVerificado: boolean; }
export interface Perfil {
  usuario: { id: number; username: string; email: string; role: UserRole; emailVerificado: boolean };
  taller: { id: number; nombre: string; telefono: string | null };
  accesoTaller: "OPERATIVE" | "RESTRICTED";
}
export interface Suscripcion {
  plan: Plan; estado: EstadoSuscripcion;
  fechaInicio: string | null; fechaFinTrial: string | null; proximoCobro: string | null;
  reparacionesEsteMes: number; limiteReparacionesMes: number | null;
  funciones: { inventario: boolean; cobros: boolean; empleadosMultiples: boolean };
  cortesiaProHasta?: string | null;
  accesoProHasta: string | null;
  cobroRechazado: boolean | null; // null para el empleado
  margenHasta: string | null;
}
export interface Cliente {
  id: number; nombre: string; apellido: string; telefono: string; email: string | null; direccion: string | null;
  equiposCount: number; reparacionesCount: number; ultimaVisita: string | null;
}
export interface Equipo {
  id: number; marca: string; modelo: string; imei: string | null; color: string | null; descripcion: string | null;
  clienteId: number; clienteNombre: string; clienteApellido: string; clienteTelefono: string; reparacionesCount: number;
}
export interface Reparacion {
  id: number; equipoId: number; equipoMarca: string; equipoModelo: string;
  clienteId: number; clienteNombre: string; clienteApellido: string; clienteTelefono: string;
  descripcionProblema: string; estado: EstadoReparacion;
  precioEstimado: number | null; precioFinal: number | null;
  fechaIngreso: string | null; fechaEstimadaEntrega: string | null; fechaEntrega: string | null;
  codigoSeguimiento: string | null; numeroOrden: string | null;
  totalRepuestos: number; total: number;
  cobrado: number; saldo: number; excedente: number; requiereRevision: boolean; estadoPago: EstadoPago;
  mojado: boolean; trabajoEnPlaca: boolean; noTesteableAlIngreso: boolean;
  tieneBloqueoPantalla: boolean; tieneCuentaVinculada: CuentaVinculada;
  clienteConoceCredenciales: boolean; riesgoCuentaSinCredenciales: boolean;
  accesorios: string | null; condicionesIngreso: string | null; observaciones: string | null;
  tecnicoId: number | null; tecnicoNombre: string | null;
  fotos: Foto[]; fechaConformidadEntrega: string | null;
  garantiaDias: number | null; garantiaInicio: string | null; garantiaFin: string | null;
  garantiaCondiciones: string | null; garantiaVigente: boolean;
  esGarantia: boolean; reparacionOrigenId: number | null;
}
// Solo GET /api/reparaciones/{id}; nunca usar este tipo para listados, altas, PUT o PATCH.
export interface ReparacionDetalle extends Reparacion {
  patronDesbloqueo: string | null;
  pinDesbloqueo: string | null;
}
export interface Repuesto { id: number; nombre: string; descripcion: string | null; precio: number; reparacionId: number | null; reparacionEquipo: string | null; articuloId: number | null; cantidad: number; }
export type EstadoPresupuesto = "PENDIENTE" | "APROBADO" | "RECHAZADO" | "VENCIDO";
export type TipoPresupuesto = "ORIGINAL" | "ADICIONAL";
export type TipoItemPresupuesto = "MANO_DE_OBRA" | "REPUESTO";
export type CalidadRepuesto = "ORIGINAL" | "ALTERNATIVO" | "USADO_REACONDICIONADO";
export interface ItemPresupuesto {
  descripcion: string; cantidad: number; precioUnitario: number;
  tipoItem: TipoItemPresupuesto; calidad: CalidadRepuesto | null;
}
export interface Presupuesto {
  id: number; reparacionId: number; estado: EstadoPresupuesto; tipo: TipoPresupuesto;
  items: ItemPresupuesto[]; total: number; manoDeObraTotal: number; repuestosTotal: number;
  validezDias: number; validoHasta: string | null; vencido: boolean;
  observaciones: string | null; fechaRespuesta: string | null; createdAt: string;
}
export interface CheckoutResponse { preapprovalId: string; initPoint: string; }
export type MetodoPago = "EFECTIVO" | "TRANSFERENCIA" | "TARJETA" | "MERCADOPAGO" | "OTRO";
export type EstadoCobro = "ACTIVO" | "ANULADO";
export interface CobroRequest {
  monto: number; metodo: MetodoPago; referencia?: string | null; observaciones?: string | null;
}
export interface Cobro {
  id: number; reparacionId: number; monto: number; metodo: MetodoPago;
  referencia: string | null; observaciones: string | null; fecha: string | null;
  estado: EstadoCobro; anuladoAt: string | null; anuladoPorNombre: string | null;
  motivoAnulacion: string | null;
}
export interface CobrosReparacion {
  total: number; cobrado: number; saldo: number; excedente: number;
  requiereRevision: boolean; pagado: boolean; cobros: Cobro[];
}
export interface DatosCobro {
  alias: string | null; titular: string | null; entidad: string | null;
  mostrarEnResumen: boolean; qrDisponible: boolean; qrVersion: string | null;
}
export interface DatosCobroRequest {
  alias?: string | null; titular?: string | null; entidad?: string | null;
  mostrarEnResumen: boolean;
}
export interface ResumenDigitalOrden {
  numeroOrden: string | null; codigoSeguimiento: string | null; fecha: string | null;
  estado: EstadoReparacion; reparacionId: number;
  taller: { nombre: string; telefono: string | null };
  cliente: { nombre: string; apellido: string; telefono: string };
  equipo: { marca: string; modelo: string; descripcionProblema: string };
  detalle: {
    repuestos: { nombre: string; cantidad: number; precioUnitario: number; subtotal: number }[];
    manoDeObra: number; totalRepuestos: number;
  };
  importes: {
    total: number; cobrado: number; saldo: number; excedente: number;
    requiereRevision: boolean; pagado: boolean;
  };
  pagos: { fecha: string | null; monto: number; metodo: MetodoPago; referencia: string | null }[];
  datosCobro: {
    alias: string | null; titular: string | null; entidad: string | null;
    qrDisponible: boolean; qrVersion: string | null;
  } | null;
  documentoFiscal: false;
  leyenda: string;
}
export interface CajaResumen {
  desde: string; hasta: string; totalCobrado: number; cantidad: number;
  porMetodo: Record<MetodoPago, number>; cobros: Cobro[];
}
// Respuesta paginada genérica
export interface Page<T> { content: T[]; page: { size: number; number: number; totalElements: number; totalPages: number }; }
```

Ejemplos:
```ts
// login
const { data } = await api.post<AuthResponse>("/api/auth/login", { email, password });
localStorage.setItem("token", data.token);

// cambiar estado de una reparación
await api.patch(`/api/reparaciones/${id}/estado`, { estado: "EN_PROCESO" });

// detalle autenticado: único response que puede incluir PIN/patrón
const { data: detalle } = await api.get<ReparacionDetalle>(`/api/reparaciones/${id}`);

// listar por estado
const { data } = await api.get<Reparacion[]>("/api/reparaciones/estado", { params: { estado: "EN_PROCESO" } });

// iniciar upgrade a PRO (redirige a MercadoPago)
const { data } = await api.post<CheckoutResponse>("/api/pagos/suscripcion");
window.location.href = data.initPoint;
```

---

## 8. Pantallas mínimas del frontend

1. **Login** y **Registro** (onboarding del taller).
2. **Layout protegido** (sidebar: Clientes, Equipos, Reparaciones, Repuestos, Plan) con logout. Carga
   `GET /api/perfil` y muestra el nombre del taller separado del nombre del usuario.
3. **Clientes**: tabla + búsqueda + ABM; ficha con sus equipos.
4. **Equipos**: tabla + ABM (selector de cliente); ver reparaciones del equipo.
5. **Reparaciones** (pantalla estrella): tablero/lista por estado, ABM, cambio rápido de estado,
   detalle con repuestos y total (suma de precios). PIN/patrón se muestran únicamente en esta ficha
   autenticada; no los copies al estado de tablas, tarjetas ni búsquedas.
   - **Carga rápida** (`POST /api/reparaciones/ingreso-rapido`): un formulario corto (nombre + teléfono
     del cliente, marca + modelo del equipo, problema) que crea todo de una. Con el `clienteId`/`equipoId`
     que devuelve, ofrecé "completar datos" para ir a las pantallas de Cliente/Equipo.
6. **Repuestos**: ABM, asociación a reparación.
7. **Plan**: muestra `GET /api/suscripcion` (consumo + estado), comparativa FREE/PRO, botón
   "Pasar a PRO" (`POST /api/pagos/suscripcion` → redirige a MercadoPago), y maneja el 402. Durante
   TRIAL presenta las capacidades PRO activas aunque el campo `plan` sea FREE.
8. **Resultado de pago** (`/suscripcion/resultado`): página de retorno de MercadoPago que
   re-consulta `GET /api/suscripcion` hasta confirmar el plan PRO; un checkout `pending` no equivale
   a pago aprobado.
9. **Cobros** (PRO): historial manual por orden y período, anulación con motivo para ADMIN,
   configuración opcional de alias/QR y resumen digital no fiscal. No mostrar saldo de cuenta ni
   ofrecer impresión del alias legado `/recibo`.

---

## 9. Estado actual del backend y roadmap

**Listo y funcionando:**
- Auth (registro + login por email), JWT con tenant.
- **Recuperación de contraseña** por email y **verificación de email** obligatoria para operar (§4.1) — emails vía Resend.
- Multi-tenancy con aislamiento total por taller.
- CRUD de Clientes, Equipos, Reparaciones, Repuestos.
- Suscripciones freemium (FREE/PRO) con límite mensual y gating 402.
- **MercadoPago**: checkout de suscripción PRO (`POST /api/pagos/suscripcion`) + **cancelación**
  (`/cancelar`) + webhook con **firma validada**, inbox idempotente, reconciliación y validación de
  collector/aplicación/monto. *(Requiere la configuración de §10.)*
- **Carga rápida** de reparación (§4.5), **total** de reparación (mano de obra + repuestos).
- **Máquina de estados** (12 estados, transición ilegal → 409) y **estado de pago** derivado (cobrado/saldo/estadoPago).
- **Orden de trabajo ampliada**: checklist de ingreso (patrón/PIN cifrados y visibles solo en detalle
  autenticado, accesorios, condiciones), técnico asignado, observaciones internas y **fotos con momento**
  (INGRESO/POST_REPARACION).
- **Ingreso enriquecido**: flags de riesgo, bloqueo de cuenta (iCloud/FRP) con bandera roja, y `numeroOrden` correlativo por taller.
- **Conformidad de entrega** (sellada al ENTREGADO) y **garantía** (default 90 días) con **reclamo en garantía** que no consume cupo.
- **Paginación + búsqueda** en todos los listados (§4.2.bis).
- **Roles ADMIN/USER** (borrados y suscripción solo ADMIN) y **gestión de empleados** (§4.10).
- **Dashboard** (§4.8), **seguimiento público** + **link de WhatsApp** (§4.9).
- **Presupuestos** con aprobación del cliente desde el link público (§4.11).
- **Inventario** con stock, ajustes, descuento automático y aviso de stock bajo (§4.12).
- **Cobros manuales y resumen digital** (§4.13): referencia, invariantes de saldo, excedentes legacy,
  anulación auditable, datos/QR del taller y documento informativo no fiscal.
- **Exportación a Excel** (§4.14): el ADMIN descarga todos los datos del taller en un `.xlsx`.
- **Gating por plan**: inventario, cobros manuales/datos de cobro y multi-empleado son PRO
  (402 + mapa `funciones` en §4.2). Perfil y dashboard son FREE.
- **Consentimiento legal** (§4.1.a): documentos `TERMINOS`/`PRIVACIDAD` versionados, aceptación en el registro y reaceptación.
- **Salud** (`/actuator/health`) y **tests** (aislamiento de tenant, 402, firma de webhook).
- Spring Boot 4 / Java 21, migraciones con Flyway.

**Próximo (ideas a futuro):**
- **WhatsApp Business API** (envío automático real; hoy es link wa.me manual).
- Cargo por diagnóstico y seña/anticipo; recordatorio de retiro + ABANDONADO automático.
- Inventario fino (catálogo por modelo/SKU, orden a proveedor con ETA) y **reportes** (tiempo de ciclo, margen).
- Auditoría de eventos. (El login con Google ya está: ver `POST /api/auth/google`.)

---

## 10. Configuración del backend para MercadoPago (no es del front)

La integración viene **desactivada por defecto** (`mercadopago.enabled=false`): el backend arranca igual
sin tocar nada. Para operar pagos en vivo, definí estas variables **solo en el entorno/secret manager**
(nunca en el frontend ni versionadas):

| Variable | Default | Descripción |
|----------|---------|-------------|
| `MP_ENABLED` | `false` | `true` para activar las llamadas a MercadoPago |
| `MP_CHECKOUT_ENABLED` | `false` | Habilitación deliberada: en `false` frena nuevos checkouts sin apagar webhooks, cancelación ni reconciliación |
| `MP_ACCESS_TOKEN` | *(vacío)* | Access Token de MercadoPago (las de prueba también empiezan con `APP_USR-`) |
| `MP_WEBHOOK_SECRET` | *(vacío)* | Clave secreta del webhook (panel MP → Webhooks). **Obligatoria si `MP_ENABLED=true`**: con MP activo y sin secreto, el webhook rechaza todo (fail-closed). |
| `MP_COLLECTOR_ID` | *(vacío)* | ID esperado de la cuenta cobradora; obligatorio con `MP_ENABLED=true` y validado en cada checkout |
| `MP_APPLICATION_ID` | *(vacío)* | ID esperado de la aplicación MP; obligatorio con `MP_ENABLED=true` y validado en cada checkout |
| `MP_AMOUNT` | `24900` | Monto mensual de la suscripción PRO (ARS 24.900) |
| `MP_CURRENCY` | `ARS` | Moneda |
| `MP_REASON` | `OrdenFix PRO - Suscripción mensual` | Texto que ve el usuario en el checkout |
| `MP_BACK_URL` | `http://localhost:5173/suscripcion/resultado` con MP apagado | URL del front a la que vuelve el usuario; debe ser HTTPS cuando `MP_ENABLED=true` |

Con `MP_ENABLED=true`, el backend valida al arrancar que Access Token, webhook secret,
`MP_COLLECTOR_ID` y `MP_APPLICATION_ID` estén presentes y que el monto sea positivo. Collector y
application ID son datos de confianza del backend: el frontend no debe recibirlos ni enviarlos.
También exige una `MP_BACK_URL` HTTPS y la API oficial `https://api.mercadopago.com`.

Además, en el panel de MercadoPago hay que configurar la **URL de notificaciones (webhook)** apuntando a
`https://<tu-backend>/api/pagos/webhook` (en local se usa un túnel tipo ngrok). El endpoint `/api/pagos/webhook`
es público pero **valida la firma `x-signature`** con `MP_WEBHOOK_SECRET`; el resto de `/api/pagos/**` exige token.
Suscribí `subscription_preapproval`, `subscription_authorized_payment` y `payment`.

**Health check (para el deploy):** `GET /actuator/health` es público y devuelve `{"status":"UP"}`. Útil para
configurar los probes de readiness/liveness en Render/Railway. No expone otros endpoints de Actuator.

> Diseñá la navegación contemplando estas secciones futuras (Dashboard, Cobros, Inventario, Reportes)
> para no rehacer el layout más adelante.

---

## 11. Checklist de integración y validación del frontend

Usá esta lista para marcar qué está integrado en el repo del frontend.

### Entorno y sesión

- [ ] `VITE_API_URL=http://localhost:8080` en desarrollo y URL HTTPS correcta en producción.
- [ ] Limpiar cualquier token de producción guardado antes de probar contra localhost.
- [ ] Login/registro guardan `token`, `email` y `emailVerificado`; todas las rutas privadas envían Bearer.
- [ ] Los guards entienden `ROLE_ADMIN` / `ROLE_USER` o normalizan el prefijo de manera consistente.
- [ ] La carga inicial valida sesión con `GET /api/suscripcion` y distingue sesión inválida de falta de rol.
- [ ] Login rechazado (`401`) y ruta protegida con sesión inválida/rol insuficiente (`403`) tienen
      tratamiento explícito; `402`, `409`, `429` y `502` también, y `429` respeta `Retry-After`.
- [ ] Existen `/reset-password?token=...` y `/verificar-email?token=...`.

### Datos y navegación

- [ ] Listados consumen `data.content` + `data.page`; no esperan un array directo.
- [ ] Búsqueda, filtros, orden y paginación conservan el estado en la URL o store de la pantalla.
- [ ] Las bajas esperan el `204`; ante `409`/`400` mantienen la fila y muestran `message`.
- [ ] El dashboard muestra por separado estado de reparación y estado/saldo de pago.
- [ ] Descarga Excel usa respuesta `blob` y respeta el nombre del archivo.

### Perfil y cobros manuales

- [ ] La identidad visual toma `taller.nombre` de `GET /api/perfil`; no lo reemplaza por
      `usuario.username` ni confía en IDs enviados por el navegador.
- [ ] USER puede consultar/registrar cobros y ver datos de pago; sólo ADMIN ve anulación y edición de
      alias/QR, y un `403` no se interpreta como pérdida automática de sesión.
- [ ] El alta maneja `COBRO_SUPERA_SALDO`; las ediciones de orden/repuestos manejan
      `TOTAL_MENOR_QUE_COBRADO`; la UI nunca representa `saldo` como negativo.
- [ ] Anular usa `POST /cobros/{id}/anulacion` con motivo; no borra la fila ni usa el alias DELETE.
- [ ] El resumen consume `/resumen-digital`, muestra la leyenda no fiscal, omite impresión y no expone
      observaciones internas. `/recibo` se prueba sólo como compatibilidad temporal.
- [ ] Alias/QR se muestran en el resumen sólo si `datosCobro` no es `null`; el QR se descarga como blob
      autenticado y se renueva cuando cambia `qrVersion`.
- [ ] La vista por período aclara que son registros manuales activos, sin egresos ni conciliación real.

### PIN, patrón y reparación

- [ ] Listados, tarjetas, dashboard y tracking usan `Reparacion`, nunca `ReparacionDetalle`.
- [ ] Solo la ficha autenticada llama `GET /api/reparaciones/{id}` y puede mostrar PIN/patrón.
- [ ] PIN/patrón no se guardan en localStorage, analytics, logs, caché global ni mensajes de error.
- [ ] En PUT, campo omitido conserva; `""` borra; después de POST/PUT/PATCH se refresca el detalle.
- [ ] Al pasar a `ENTREGADO`, la UI elimina inmediatamente cualquier copia en memoria de esos valores.
- [ ] La UI ofrece únicamente las transiciones legales y maneja igualmente un `409` del backend.

### Plan y Mercado Pago

- [ ] Capacidades se toman de `funciones` y `limiteReparacionesMes`, no solo de `plan`.
- [ ] TRIAL se muestra como experiencia PRO ilimitada aunque `plan` sea `FREE`.
- [ ] Solo ADMIN ve iniciar/cancelar suscripción; el front nunca envía monto, moneda ni IDs de MP.
- [ ] Checkout redirige exclusivamente al `initPoint` recibido y maneja `409`/`502` sin duplicarlo.
- [ ] `/suscripcion/resultado` reconsulta el plan con reintentos acotados y contempla estado pendiente.
- [ ] Sandbox valida approved, rejected, paused, canceled, refunded, charged_back y eventos duplicados.
- [ ] Con MP activo, retorno y webhook usan URLs HTTPS públicas aunque el API local siga en HTTP;
      secretos de MP nunca existen en variables `VITE_*`.

### Consentimiento legal

- [ ] Sin documentos publicados (`GET /api/legales/documentos` devuelve `[]`) el registro no muestra casilla y
      envía el payload de siempre.
- [ ] Con documentos publicados, el registro exige aceptarlos y envía `documentosAceptados` con los ids exactos.
- [ ] `409 DOCUMENTOS_LEGALES_DESACTUALIZADOS` recarga los documentos y pide aceptar de nuevo, sin perder el resto del formulario.
- [ ] Un usuario con `GET /api/legales/pendientes` no vacío ve un gate de reaceptación que no provoca logout.
- [ ] El historial muestra la versión exacta aceptada (`GET /api/legales/aceptaciones`).

### Aceptación mínima

- [ ] Registro, login, logout, expiración/revocación y usuario desactivado.
- [ ] CRUD y búsquedas de clientes, equipos, reparaciones y repuestos con aislamiento por taller.
- [ ] Ingreso rápido, máquina de estados, presupuestos públicos, garantía y conformidad de entrega.
- [ ] FREE/ACTIVA, TRIAL, PRO/ACTIVA y PRO/VENCIDA con sus capacidades correctas.
- [ ] Tracking público no expone observaciones internas, PIN, patrón ni datos de otro cliente.
- [ ] Cobros activos/anulados, excedente legacy, permisos USER/ADMIN, QR por tenant y ambos endpoints
      del resumen digital tienen cobertura de integración.
- [ ] Flujo MP completo probado en sandbox antes de habilitar `MP_CHECKOUT_ENABLED` en producción.
