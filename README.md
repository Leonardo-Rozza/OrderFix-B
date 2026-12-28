# OrdenFix — Backend

SaaS **multi-taller** para la gestión integral de talleres de reparación de celulares/dispositivos:
clientes, equipos, órdenes de reparación, presupuestos, repuestos, inventario con stock, cobros manuales,
seguimiento público para el cliente y suscripción **freemium (FREE/PRO)** con cobro por MercadoPago.

> 📚 Documentación relacionada:
> - **`FRONTEND_INTEGRATION.md`** — contrato completo de la API (request/response exactos, tipos TS).
> - **`DEPLOY.md`** — guía de despliegue y variables de entorno.
> - [Email transaccional](docs/operations/email.md) — Resend, arranque local explícito, DNS y cortes pendientes.
> - [Fotos privadas](docs/operations/private-photos.md) — configuración de servidor, rol restringido,
>   confirmación contextual, retención y borrado; activación apagada y proveedor real pendiente.
>   El [plan y sus pruebas](docs/plans/2026-09-09-fotos-privadas-implementation.md) describe el recorrido.
> - **`docs/runbooks/mercadopago-release.md`** — sandbox, operación y go/no-go de suscripciones.
> - **`docs/runbooks/cobros-consistencia.md`** — auditoría tenant-aware y saneamiento de cobros
>   manuales históricos.
> - **`docs/legal/READINESS-PLAN-AR.md`** — plan legal/fiscal argentino previo a vender (obligaciones de publicación vigentes).
> - [Consentimiento legal](FRONTEND_INTEGRATION.md#41a-documentos-legales-y-consentimiento--apilegales) — documentos `TERMINOS`/`PRIVACIDAD`, aceptación en el registro y reaceptación.

---

## Stack

- **Java 21**, **Spring Boot 4.0.6**
- **Spring Security 7** + **JWT** (auth0 java-jwt, HMAC-SHA256) — stateless
- **Spring Data JPA** / Hibernate 7 sobre **PostgreSQL**
- **Flyway** (dueño del esquema; Hibernate solo valida)
- **MapStruct** (DTO ↔ entidad) + **Lombok**
- **MercadoPago** (suscripción PRO vía preapproval, con webhook firmado) — vía `RestClient`
- **springdoc-openapi** (Swagger) y **Spring Boot Actuator** (`/actuator/health`)
- Build: Maven wrapper (`./mvnw`)

---

## Conceptos clave (cómo funciona)

### Multi-tenancy (aislamiento por taller)
Cada cuenta es un **Taller** (tenant). El `tallerId` viaja dentro del JWT; un filtro lo deja en un
`TenantContext` por request después de contrastarlo contra el usuario activo en la base, y **todas
las queries filtran por taller**. Un taller nunca ve ni toca
datos de otro (hay tests que lo garantizan). El frontend nunca manda `tallerId`.

### Autenticación
- `POST /api/auth/register` crea taller + usuario admin + suscripción en TRIAL y devuelve un JWT.
- `POST /api/auth/login` devuelve el JWT (`iss`, `aud`, `sub`=email, `exp`, `iat`, `nbf`, `jti`,
  `role`, `tallerId`, `tokenVersion`, `sid`, `auth_time`). `sid` identifica la sesión y se conserva al
  renovar; `auth_time` es el instante del login (epoch seconds). El token vence tras
  `SESSION_IDLE_TIMEOUT` (30 min por defecto) sin renovarse y ninguna sesión supera
  `SESSION_MAX_LIFETIME` (12 h por defecto) desde el login; el cliente debe respetar `exp`. `role` usa exactamente `ROLE_ADMIN` o `ROLE_USER`; tenant y versión
  se contrastan contra DB.
- `POST /api/auth/refresh` (requiere Bearer válido, sin body) renueva la sesión activa: devuelve el mismo
  cuerpo que login con un token nuevo (mismos `sid` y `auth_time`, `exp` = mínimo entre ahora + inactividad
  y `auth_time` + vida máxima). Pasada la vida máxima responde `401` con `code: SESION_VENCIDA`; sin token
  válido o con token revocado, `403`. Funciona también con email sin verificar o cuenta en cierre.
- Header en cada request: `Authorization: Bearer <token>`.
- Roles: **ADMIN** (titular único del taller) y **USER** (empleado). Un empleado nunca puede crear o
  recibir otro ADMIN desde `/api/usuarios`; operaciones sensibles (borrados, suscripción, gestión de
  usuarios) son solo ADMIN vía `@PreAuthorize`.

### Freemium (FREE vs PRO)
- **FREE**: hasta **25 reparaciones/mes** (configurable por `FREE_MAX_REPARACIONES`).
  El consumo se lleva con un **contador mensual** en la suscripción que **no baja al borrar** y se
  **reinicia el día 1**. Superar el tope → `402`.
- **PRO**: reparaciones ilimitadas + funciones exclusivas: **inventario**, **cobros/resumen digital** y
  **más de 1 empleado**. Al usarlas sin PRO → `402`.
- **TRIAL** concede temporalmente el mismo entitlement que PRO y no consume el tope FREE. Un plan
  PRO pausado, vencido o cancelado no mantiene funciones abiertas por el solo nombre del plan.
- `GET /api/suscripcion` expone el plan, el consumo y un mapa `funciones` para que el front
  habilite/oculte secciones. Los datos de facturación llegan solo al ADMIN; al empleado, en `null`.

### Suscripción PRO (MercadoPago)
- `POST /api/pagos/suscripcion` crea/reutiliza de forma idempotente un preapproval y devuelve el
  `initPoint` validado (el front redirige).
- `POST /api/pagos/webhook` (público) recibe `subscription_preapproval`,
  `subscription_authorized_payment` y `payment`, **valida la firma HMAC** y reconcilia el estado
  contra la API de Mercado Pago. `POST /api/pagos/suscripcion/cancelar` confirma primero la baja
  remota y recién entonces pasa a FREE.
- Los eventos se deduplican y persisten antes del ACK; el trabajo remoto se despacha fuera del hilo
  HTTP. Hay reintentos, auditoría de facturas, dos relojes para evitar eventos fuera de orden,
  defensa contra replay, control de cuenta/importe/moneda y conciliación periódica.
- Integración y checkout vienen desactivados por defecto. Requiere `MP_ENABLED`, token, secreto de
  webhook, collector/application IDs y configuración de precio. Solo después del sandbox se activa
  `MP_CHECKOUT_ENABLED=true`; volverlo a `false` corta altas sin detener eventos, cancelaciones ni
  conciliación.

### Seguimiento público
Cada reparación tiene un **código** público. `GET /api/seguimiento/{codigo}` (sin login) muestra el
estado al cliente y le permite **aprobar/rechazar el presupuesto**. También hay un generador de link
de **WhatsApp** para avisar al cliente.

### Listados (paginados, denormalizados)
Los listados devuelven una **página** (`{ content, page }`) con `?q=`, `?page=`, `?size=`, `?sort=`.
Vienen **autocontenidos**: p. ej. cada reparación trae equipo + cliente; cada equipo/cliente trae sus
contadores. Sin N+1 (join fetch + agregados por página).

---

## Modelo de dominio

```
Taller (cuenta / tenant)
 ├── Usuarios (ADMIN / USER, login por email)
 ├── Suscripción (FREE|PRO · TRIAL|ACTIVA|VENCIDA|CANCELADA · contador mensual)
 ├── Clientes
 │    └── Equipos
 │         └── Reparaciones (estado + estado de pago, nº de orden, orden de trabajo, flags de riesgo, técnico, fotos, código de seguimiento)
 │              ├── Repuestos (opcionalmente ligados a un Artículo de inventario)
 │              ├── Presupuestos (ítems, estado, aprobación del cliente)
 │              └── Cobros manuales (activos o anulados con auditoría)
 └── Inventario: Artículos (stock, stock mínimo)
```

**Enums:** `EstadoReparacion` (INGRESADO, EN_DIAGNOSTICO, PRESUPUESTADO, EN_PROCESO, ESPERANDO_REPUESTO,
ESPERANDO_ADICIONAL, NO_REPARABLE, COMPLETADO, LISTO_SIN_REPARAR, ENTREGADO, ABANDONADO, CANCELADO — con
**máquina de transiciones**: un salto ilegal devuelve `409`) · `EstadoPago` (SIN_COBRAR, PARCIAL, PAGADO —
**derivado** de cobrado vs total, no se almacena) ·
`PlanType` (FREE, PRO) · `EstadoSuscripcion` (TRIAL, ACTIVA, VENCIDA, CANCELADA) ·
`EstadoPresupuesto` (PENDIENTE, APROBADO, RECHAZADO, VENCIDO — derivado) · `TipoPresupuesto` (ORIGINAL,
ADICIONAL) · `TipoItemPresupuesto` (MANO_DE_OBRA, REPUESTO) · `CalidadRepuesto` (ORIGINAL, ALTERNATIVO,
USADO_REACONDICIONADO) · `MetodoPago` (EFECTIVO, TRANSFERENCIA, TARJETA,
MERCADOPAGO, OTRO) · `UserRole` (ADMIN, USER) · `CuentaVinculada` (NINGUNA, ICLOUD, GOOGLE, OTRA — bloqueo de cuenta del equipo) ·
`MomentoFoto` (INGRESO, POST_REPARACION).

---

## API (resumen)

Base URL local: `http://localhost:8080`. HTTP es válido para el API durante desarrollo; con Mercado
Pago activo, el retorno y el webhook deben usar URLs HTTPS públicas mediante un túnel o staging.
Detalle de cada request/response en `FRONTEND_INTEGRATION.md`.
**PRO** = requiere plan PRO (si no, 402). **ADMIN** = requiere rol ADMIN (si no, 403).
La operatoria y las lecturas privadas requieren email verificado; si está pendiente devuelven
`403 EMAIL_NO_VERIFICADO`. `GET /api/perfil` publica `usuario.emailVerificado` y sigue disponible,
junto con verificación/reenvío y las excepciones de cuenta detalladas en `FRONTEND_INTEGRATION.md`.
Los empleados nuevos también deben confirmar su email. El estado de los usuarios existentes se conserva.

| Área | Endpoints | Notas |
|------|-----------|-------|
| **Auth** (público) | `POST /api/auth/register` · `POST /api/auth/login` | Devuelven `{ token, type, email, emailVerificado }` |
| **Perfil** | `GET /api/perfil` | Identidad del usuario y del taller autenticados; no requiere PRO |
| **Suscripción** | `GET /api/suscripcion` | Plan, consumo del mes y mapa `funciones` |
| **Clientes** | `POST` · `PUT/{id}` · `GET/{id}` · `GET` (paginado `?q=`) · `DELETE/{id}` (ADMIN) | Item con `equiposCount`, `reparacionesCount`, `ultimaVisita` |
| **Equipos** | `POST` · `PUT/{id}` · `GET/{id}` · `GET` (paginado) · `GET /cliente/{id}` · `DELETE/{id}` (ADMIN) | Item con cliente + `reparacionesCount` |
| **Reparaciones** | `POST` · `POST /ingreso-rapido` · `POST /{id}/garantia` · `PUT/{id}` · `PATCH /{id}/estado` · `GET/{id}` · `GET` (`?q=&estado=&page=`) · `GET /equipo/{id}` · `GET /{id}/whatsapp` · `DELETE/{id}` (ADMIN) | `ingreso-rapido` crea cliente+equipo+reparación de una. Patrón/PIN se cifran en reposo, solo aparecen en el detalle autenticado y se eliminan al entregar, cancelar o abandonar. |
| **Presupuestos** | `POST /api/reparaciones/{id}/presupuestos` · `GET` · `POST /{pid}/aprobar` · `/rechazar` · `/represupuestar` | Ítems discriminados (mano de obra/repuesto + calidad), validez/vencimiento, tipo ORIGINAL/ADICIONAL; mueve el estado de la reparación |
| **Repuestos** | `POST` · `PUT/{id}` · `GET/{id}` · `GET` (paginado) · `GET /reparacion/{id}` · `DELETE/{id}` (ADMIN) | Con `articuloId` descuenta stock del inventario |
| **Inventario** (PRO) | `POST` · `PUT/{id}` · `GET/{id}` · `GET` (paginado) · `GET /stock-bajo` · `GET /precios-atrasados` (ADMIN) · `POST /{id}/ajuste` · `DELETE/{id}` (ADMIN) | Catálogo con stock, ajustes y aviso de stock bajo; costo en pesos o dólares y precio sugerido (ADMIN) |
| **Cobros** (PRO) | `POST /api/reparaciones/{id}/cobros` · `GET /cobros` · `POST /cobros/{cobroId}/anulacion` (ADMIN) · `GET /resumen-digital` | Registro manual; total/cobrado/saldo/excedente; anulación auditable; resumen informativo no fiscal. `DELETE /cobros/{cobroId}` y `GET /recibo` son alias deprecados |
| **Datos de cobro** (PRO) | `GET/PUT /api/taller/datos-cobro` · `GET/PUT/DELETE /qr` | Alias/titular/entidad y QR opcionales; escrituras solo ADMIN |
| **Cobros por período** (PRO) | `GET /api/caja?desde=&hasta=` | Sólo cobros manuales activos, con desglose por método; no es saldo bancario ni conciliación |
| **Dashboard** | `GET /api/dashboard` | Conteos por estado, consumo, stock bajo, últimas 5 reparaciones |
| **Usuarios/Empleados** (ADMIN) | `POST` · `GET` · `GET/{id}` · `PATCH/{id}` | Más de 1 empleado es PRO |
| **Seguimiento** (público) | `GET /api/seguimiento/{codigo}` · `POST /{codigo}/presupuesto/aprobar` · `POST /.../rechazar` | Sin login, por código |
| **Pagos** | `POST /api/pagos/suscripcion` (ADMIN) · `POST /api/pagos/suscripcion/cancelar` (ADMIN) · `POST /api/pagos/webhook` (público) | MercadoPago |
| **Salud** (público) | `GET /actuator/health` | Para readiness/liveness del deploy |

### Formato de error (uniforme)
```json
{ "timestamp": "...", "status": 402, "error": "Límite del plan alcanzado", "message": "...", "path": "/api/..." }
```
Códigos: `400` validación · `401` login rechazado o firma MP inválida · `402` límite/función PRO ·
`403` JWT ausente/inválido/revocado, rol insuficiente o email pendiente (`EMAIL_NO_VERIFICADO`) ·
`404` no encontrado (o de otro taller) · `409` conflicto (dependencias, unicidad o transición no permitida) ·
`429` límite temporal · `502/503` proveedor externo no disponible.

El `429` protege login, registro, recuperación/verificación, seguimiento público y webhook; incluye
`Retry-After`. Las rutas protegidas usan actualmente `403` también cuando falta o falla el JWT.

---

## Base de datos (migraciones Flyway)

| Versión | Qué agrega |
|---------|-----------|
| V1 | Esquema inicial (clientes, equipos, reparaciones, repuestos) |
| V2 | Multi-tenancy (talleres) + suscripciones |
| V3 | Login por email |
| V4 | `taller_id` obligatorio y unicidad por taller |
| V5 | Auditoría de reparaciones |
| V6 | Código de seguimiento público |
| V7 | Orden de trabajo ampliada (+ tabla `reparacion_fotos`) |
| V8 | Presupuestos (+ `presupuesto_items`) |
| V9 | Inventario (`articulos` + link en repuestos) |
| V10 | Cobros |
| V11 | Contador de consumo mensual en la suscripción |
| V12 | Ingreso enriquecido (flags de riesgo, bloqueo de cuenta) + número de orden por taller |
| V13 | Presupuesto pro (tipo, validez/vencimiento, mano de obra vs repuesto + calidad) |
| V14 | Fotos con momento (ingreso/post) + conformidad de entrega |
| V15 | Garantía del trabajo (días/inicio/fin/condiciones) + reclamo vinculado al original |
| V16 | Reset de contraseña y verificación de email |
| V17 | FKs restrictivas para preservar historial operativo/contable |
| V18 | Inbox, vínculos, facturas y conciliación auditable de Mercado Pago |
| V19 | Versión de token para revocar sesiones al cambiar credenciales |
| V20 | Cifrado y migración de patrón/PIN de dispositivos |
| V21 | Checks monetarios `NOT VALID`: protegen escrituras nuevas sin bloquear inconsistencias históricas |
| V22 | Referencia externa opcional en cobros manuales |
| V23 | Anulación auditable de cobros, sin borrado del movimiento original |
| V24 | Alias, titular, entidad y visibilidad de datos de cobro por taller |
| V25 | QR raster normalizado, aislado 1:1 por taller |
| V26 | Tenant/roles válidos y un único ADMIN titular por taller |
| V27–V29 | Registro legal anterior; eliminado por V47 |
| V30 | Intenciones de fotos privadas, confirmación contextual canónica, leases, retención y protección del borrado de reparaciones |
| V45 | Fotos privadas sin dependencia del registro legal anterior |
| V46 | Consentimiento legal: documentos publicados y aceptaciones append-only |
| V47 | Elimina el registro legal anterior; se cancela sin borrar nada si contiene aceptaciones |

---

## Correr en local

Requiere **JDK 21** y una **PostgreSQL**. Las credenciales/secretos van en
variables de entorno (ver `DEPLOY.md` para la lista completa). Como alternativa local, se puede
indicar un archivo de configuración externo, fuera del repositorio y con permisos restringidos:

```bash
export JAVA_HOME=<ruta-a-un-JDK-21>
export SPRING_CONFIG_IMPORT=optional:file:/ruta/segura/ordenfix-secrets.properties
./mvnw spring-boot:run        # levanta en http://localhost:8080
```

Si ya existe el archivo local ignorado, `./scripts/run-local.sh` lo importa sólo para
arrancar; también admite `./scripts/run-local.sh /ruta/privada/config.properties`.
`SPRING_CONFIG_IMPORT` se configura en el entorno del proceso o del IDE, no como una
línea dentro de `application.properties`. Ver [Email](docs/operations/email.md).

Para nueva configuración, preferí secretos fuera de `src/main/resources`. El build excluye explícitamente
`application-secret.properties`; `./mvnw clean verify` y el build Docker fallan si el recurso
aparece en el JAR.
`JWT_SECRET` debe tener al menos 32 bytes; `JWT_AUDIENCE` identifica a esta API y por defecto es
`ordenfix-api`. `JWT_CLOCK_SKEW_SECONDS` controla la tolerancia de reloj (30 s, máximo 300 s).
La clave `DEVICE_CREDENTIALS_ENCRYPTION_KEY` es independiente, codificada en Base64 y de 32 bytes; debe
mantenerse disponible durante la migración de credenciales existentes.

Flyway crea/actualiza el esquema solo. Swagger viene apagado; con `API_DOCS_ENABLED=true` queda en `/swagger-ui.html` (detrás de auth).

### Verificación

- `./mvnw test` ejecuta la regresión rápida sobre H2.
- `./mvnw clean verify` agrega PostgreSQL real con Testcontainers, valida todas las migraciones
  Flyway y falla si el JAR contiene el recurso prohibido de secretos. Requiere Docker activo.

---

## Tests

```bash
export JAVA_HOME=<ruta-a-un-JDK-21>
./mvnw test
```

La suite combina integración MockMvc/H2, contratos de Mercado Pago, criptografía, seguridad JWT,
integridad de bajas y PostgreSQL/Testcontainers. Los flujos extienden `support/IntegrationTestBase`:
- **Aplicación** — carga del contexto completo (H2).
- **TenantIsolationTests** (3) — un taller no ve/borra clientes, equipos ni reparaciones de otro.
- **AuthTests** (5) — registro, login, credenciales inválidas (401), email duplicado (400), sin token (403).
- **ReparacionFlowTests** (6) — ingreso rápido + reúso de cliente, denormalización, búsqueda, cambio de estado (DTO + inválido), orden ampliada, paginación.
- **EstadoTransicionTests** (4) — máquina de estados: camino legal completo, salto ilegal → 409, mismo estado idempotente, terminal sin salida.
- **EstadoPagoTests** — estado de pago derivado, saldo no negativo, excedentes legacy y FREE sin cobros.
- **IngresoEnriquecidoTests** (2) — número de orden correlativo por taller y bandera roja de cuenta sin credenciales.
- **ReparacionDeleteTests** (2) — al borrar limpia presupuestos (cascade) y repone stock; bloquea si hay cobros.
- **PresupuestoFlowTests** (2) — crear + aprobar/rechazar desde el link público.
- **PresupuestoProTests** (3) — totales discriminados (mano de obra/repuesto + calidad), auto-estado, aprobación del taller, re-presupuestar y vencido.
- **EntregaYFotosTests** (2) — fotos con momento (default INGRESO) y conformidad de entrega sellada al pasar a ENTREGADO.
- **GarantiaTests** (2) — garantía fijada al entregar (default 90 días) y reclamo en garantía vinculado al original.
- **InventarioStockTests** (3) — descuento/reposición de stock, stock insuficiente (400), stock bajo + dashboard.
- **CobroCajaReciboTests** — cobros parciales, referencia, excedente, anulación auditable, resumen
  digital/alias legado y cobros por período.
- **DatosCobroTests / QrCobroTests** — permisos ADMIN/USER, aislamiento por tenant,
  reemplazo completo, normalización raster y contrato binario del QR.
- **PlanGatingTests** (3) — FREE → 402 en funciones PRO, mapa `funciones`, multi-empleado.
- **RolTests** — titular único, roles inmutables, permisos USER/ADMIN y revocación al desactivar.
- **PlanLimitTests** (2) — superar el tope FREE devuelve 402; el reclamo en garantía no consume cupo.
- **MercadoPagoSignature/Contract/PersistenceTests** — firma, replay, contrato HTTP, idempotencia,
  inbox, reintento, estados, facturas, eventos fuera de orden y conciliación.
- **JwtUtils/JwtSecurityIntegrationTests** — claims, audience, tenant contrastado y revocación.
- **IntegridadBajasTests** — cliente/equipo con historial no se borran ni alteran stock/caja.
- **DeviceCredentialSecurityTests** — cifrado, no exposición, detalle autenticado y borrado al entregar.
- **PostgresMigrationIT** — migraciones Flyway V1..actual y validación Hibernate sobre PostgreSQL.
- **PresupuestoVencidoTest** (3) — lógica pura de vencimiento (PENDIENTE expirado → VENCIDO; aprobado nunca vence).

---

## Estructura

> **Reglas de código:** ver [CONVENTIONS.md](CONVENTIONS.md). El backend migra módulo por módulo a un
> paquete por funcionalidad; el árbol de abajo muestra el estado de transición.

```
src/main/java/com/leonardorozza/mvgrreparacionesbackend/
├── config/            # Security, CORS, JWT filter, tenant, MercadoPago, Web (paginación), auditoría
├── reparaciones/      # migrado: http/ (controller + DTOs), persistence/, servicios, mapper y dominio
├── clientes/          # migrado, misma forma
├── equipos/           # migrado, misma forma
├── controller/        # Endpoints REST (módulos aún sin migrar)
├── service/           # Lógica + impl/ + dto/ (módulos aún sin migrar)
├── persistence/       # entity/ (+ enums) y repository/ (módulos aún sin migrar)
├── exceptions/        # GlobalExceptionHandler + excepciones de dominio
└── utils/             # mapper MapStruct de Repuestos (se reemplaza al migrarlo) + jwt
src/main/resources/db/migration/   # Flyway V1..V49
```

## Consentimiento legal

`/api/legales` publica los documentos vigentes (`TERMINOS`, `PRIVACIDAD`) y registra la evidencia de
aceptación (tablas `legal_document` y `legal_acceptance`, migración V46). `/api/auth/register` acepta
`documentosAceptados`; con documentos publicados exige exactamente los vigentes y guarda la evidencia en
la misma transacción que la cuenta. No hay flags ni roles de base de datos adicionales. El contrato está
en la [guía de integración](FRONTEND_INTEGRATION.md#41a-documentos-legales-y-consentimiento--apilegales).
V47 eliminó el registro legal anterior (publicaciones, requisitos, lotes e idempotencia).

## Recorridos de navegador en laboratorio local

`JourneysBrowserE2E` (sufijo `E2E`, fuera de las suites Maven habituales) recorre con Playwright la
aplicación Spring Boot HTTP real sobre PostgreSQL efímero. Se ejecuta con selección explícita, requiere
Java 21, Docker y dependencias npm, y es dueña de su contenedor descartable: no usarla sobre bases
existentes. No acredita staging, HTTPS/proxy ni preparación del despliegue. La antigua prueba
`LegalRegistrationBrowserE2E` se eliminó junto con el registro legal anterior.
