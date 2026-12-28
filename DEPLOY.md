# OrdenFix — Guía de despliegue (backend)

Backend Spring Boot 4 / Java 21 + PostgreSQL. La app trae un `Dockerfile`, así que cualquier
plataforma que corra contenedores la levanta. Flyway crea/actualiza el esquema solo al arrancar.

---

## 1. Variables de entorno

Todas se configuran como variables de entorno en el panel del hosting. Las que no tienen default
son **obligatorias**. Para desarrollo local también se admite un archivo externo, fuera del
repositorio y con permisos restringidos, mediante
`SPRING_CONFIG_IMPORT=optional:file:/ruta/segura/ordenfix-secrets.properties`.

Nunca guardes secretos dentro de `src/main/resources`: el build excluye explícitamente
`application-secret.properties`; la fase `verify` y el build Docker inspeccionan el JAR y fallan si
aparece configuración secreta o local.

### Aplicación, base, autenticación y cifrado

| Variable | Obligatoria | Ejemplo / Default | Para qué |
|----------|:--:|------|----------|
| `DB_URL` | ✅ | `jdbc:postgresql://host:5432/ordenfix` | Conexión JDBC a Postgres |
| `DB_USERNAME` | ✅ | `ordenfix` | Usuario de la DB |
| `DB_PASSWORD` | ✅ | `••••••` | Password de la DB |
| `DB_MAX_LIFETIME_MS` | ⬜ | `300000` | Vida máxima de una conexión del pool (Hikari); Railway cierra conexiones inactivas, por eso es corta. Debe ser mayor que `DB_KEEPALIVE_TIME_MS` |
| `DB_KEEPALIVE_TIME_MS` | ⬜ | `60000` | Intervalo de keepalive de conexiones inactivas; debe ser menor que `DB_MAX_LIFETIME_MS` (0 lo desactiva) |
| `JWT_SECRET` | ✅ | mínimo 32 bytes | Firma HS256. Generar con `openssl rand -base64 48`; la app no inicia con un secreto débil |
| `JWT_ISSUER` | ✅ | `ordenfix` | Emisor esperado de los access tokens |
| `JWT_AUDIENCE` | ⬜ | `ordenfix-api` | Audiencia que acepta esta API |
| `SESSION_IDLE_TIMEOUT` | ⬜ | `PT30M` | Inactividad tras la cual vence el access token si no se renueva con `POST /api/auth/refresh` (duración ISO-8601). Debe ser positiva y <= `SESSION_MAX_LIFETIME` |
| `SESSION_MAX_LIFETIME` | ⬜ | `PT12H` | Vida máxima de una sesión desde el login; pasada esta, el refresh responde `401 SESION_VENCIDA` (duración ISO-8601) |
| `JWT_CLOCK_SKEW_SECONDS` | ⬜ | `30` | Tolerancia para `iat`/`nbf`/`exp`; rango 0–300 s |
| `DEVICE_CREDENTIALS_ENCRYPTION_KEY` | ✅ | Base64 de exactamente 32 bytes | Clave AES-256-GCM para PIN y patrón de desbloqueo |
| `ADMIN_USER` | ✅ | `admin` | Nombre visible del admin inicial |
| `ADMIN_PASSWORD` | ✅ | `••••••` | Password del admin inicial |
| `ADMIN_EMAIL` | ✅ | `admin@tudominio.com` | Login del admin inicial |
| `APP_PUBLIC_URL` | ⬜ | `http://localhost:5173` | Base de links públicos enviados por email/WhatsApp; usar HTTPS en producción |
| `CORS_ORIGINS` | ⬜ | dominios separados por coma | Orígenes exactos permitidos para el frontend |
| `PORT` | ⬜ | `8080` | Puerto HTTP del proceso |
| `LOG_LEVEL` | ⬜ | `INFO` | Nivel de log de la aplicación |

**Sesión deslizante: despliegue coordinado.** Los access tokens ahora exigen los claims `sid` y
`auth_time`. Al desplegar este cambio por primera vez:

- Todas las sesiones abiertas dejan de valer y cada usuario vuelve a iniciar sesión una vez.
- Las reautenticaciones de exportación o de cierre que estaban en curso se invalidan, porque se
  ligaban al hash del token y ahora se ligan al hash de `sid`. Hay que repetirlas.
- Backend y frontend se publican juntos. Un frontend que no llama a `POST /api/auth/refresh`
  pierde la sesión cada `SESSION_IDLE_TIMEOUT`, aunque el usuario esté trabajando.
- `JWT_EXPIRATION` ya no se lee. Se puede borrar del hosting.

Generá la clave de credenciales de dispositivos una sola vez y guardala en el secret manager del
hosting:

```bash
openssl rand -base64 32
```

El resultado decodifica a 32 bytes exactos. Debe conservarse estable entre reinicios, réplicas y
deploys. Si se pierde o se cambia sin un proceso de rotación, los PIN/patrones ya cifrados no se
pueden recuperar. No la guardes en Git, en la imagen ni en logs.

### Mercado Pago

| Variable | Obligatoria | Default | Para qué |
|----------|:--:|---------|----------|
| `MP_ENABLED` | ⬜ | `false` | Activa API, webhooks, cancelación, reintentos y conciliación |
| `MP_CHECKOUT_ENABLED` | ⬜ | `false` | Habilitación deliberada de nuevos checkouts; en `false` mantiene webhooks, bajas y conciliación |
| `MP_ACCESS_TOKEN` | ✅ si MP está activo | — | Access token de producción |
| `MP_WEBHOOK_SECRET` | ✅ si MP está activo | — | Firma HMAC del webhook; sin ella la app falla al iniciar |
| `MP_COLLECTOR_ID` | ✅ si MP está activo | — | ID numérico positivo de la cuenta vendedora esperada |
| `MP_APPLICATION_ID` | ✅ si MP está activo | — | ID numérico positivo de la aplicación esperada |
| `MP_API_URL` | ⬜ | `https://api.mercadopago.com` | Endpoint oficial; producción rechaza otro host/esquema |
| `MP_REASON` | ⬜ | `OrdenFix PRO - Suscripción mensual` | Descripción visible del plan |
| `MP_AMOUNT` | ⬜ | `24900` | Monto mensual |
| `MP_CURRENCY` | ⬜ | `ARS` | Moneda ISO de tres letras |
| `MP_BACK_URL` | ✅ si MP está activo | — | Retorno HTTPS al frontend |
| `MP_CONNECT_TIMEOUT` | ⬜ | `3s` | Timeout de conexión a la API |
| `MP_READ_TIMEOUT` | ⬜ | `8s` | Timeout de lectura de la API |
| `MP_WEBHOOK_TOLERANCE` | ⬜ | `5m` | Ventana anti-replay de la firma |
| `MP_WEBHOOK_PROCESSING_TIMEOUT` | ⬜ | `1m` | Tiempo para considerar abandonado un procesamiento |
| `MP_WEBHOOK_MAX_ATTEMPTS` | ⬜ | `11` | Máximo de intentos persistidos por evento |
| `MP_WEBHOOK_RETRY_DELAY` | ⬜ | `5m` | Intervalo del worker de reintentos |
| `MP_RECONCILIATION_DELAY` | ⬜ | `6h` | Intervalo entre conciliaciones con MP |
| `MP_RECONCILIATION_INITIAL_DELAY` | ⬜ | `5m` | Espera después del arranque antes de conciliar |
| `MP_RECONCILIATION_BATCH_SIZE` | ⬜ | `100` | Suscripciones por ciclo; rango 1–1000 |
| `MP_RECONCILIATION_PAUSE` | ⬜ | `1s` | Espera entre suscripciones de un mismo ciclo; máximo 10 s |
| `MP_RECONCILIATION_MAX_PAYMENT_PAGES` | ⬜ | `5` | Páginas de pagos por suscripción; rango 1–20 |

### Inicio de sesión con Google

| Variable | Default | Alcance |
|----------|---------|---------|
| `GOOGLE_AUTH_ENABLED` | `true` | Con `false`, `POST /api/auth/google` responde 404 (el front oculta el botón) |
| `GOOGLE_CLIENT_ID` | el client ID web de OrdenFix | Audiencia (`aud`/`azp`) que se exige al access token. Es público; no hay client secret. Habilitado y vacío, el backend no arranca |

El backend verifica cada access token llamando a Google (`https://oauth2.googleapis.com/tokeninfo` y
`https://openidconnect.googleapis.com/v1/userinfo`, timeouts de 3 s de conexión y 5 s de lectura): necesita salida a
internet hacia `oauth2.googleapis.com` y `openidconnect.googleapis.com`. Si Google no responde, el endpoint contesta
`503 GOOGLE_NO_RESPONDE`. Las URLs son propiedades (`google.auth.tokeninfo-url`, `google.auth.userinfo-url`) sólo para tests.

### Rate limiting y proxy

| Variable | Default | Alcance |
|----------|---------|---------|
| `RATE_LIMIT_ENABLED` | `true` | Activa el limitador local por instancia |
| `TRUSTED_PROXY_CIDRS` | _(vacío)_ | CIDR (IPv4/IPv6, separados por comas) de los proxies que pueden enviar `X-Forwarded-For`; vacío = solo el peer del socket |
| `EDGE_SHARED_SECRET` | _(vacío)_ | Clave que Cloudflare agrega a cada pedido, de 32 caracteres o más. Con ella el servidor cree la IP que informa Cloudflare. Ver [guía](docs/operations/api-detras-de-cloudflare.md) |
| `EDGE_REQUIRED` | `false` | En `true` rechaza con 403 los pedidos sin esa clave, salvo `/actuator/health` |
| `TRUST_FORWARDED_HEADERS` | _(obsoleta)_ | Ya no tiene efecto; si está en `true` se registra un WARN. Usá `TRUSTED_PROXY_CIDRS` |
| `RATE_LIMIT_LOGIN_REQUESTS` / `RATE_LIMIT_LOGIN_WINDOW` | `10` / `1m` | Login |
| `RATE_LIMIT_GOOGLE_REQUESTS` / `RATE_LIMIT_GOOGLE_WINDOW` | `10` / `1m` | Entrar o registrarse con Google (`POST /api/auth/google`) |
| `RATE_LIMIT_REGISTER_REQUESTS` / `RATE_LIMIT_REGISTER_WINDOW` | `5` / `1h` | Registro |
| `RATE_LIMIT_ACCOUNT_REQUESTS` / `RATE_LIMIT_ACCOUNT_WINDOW` | `5` / `15m` | Reset/verificación de cuenta |
| `RATE_LIMIT_TRACKING_READ_REQUESTS` / `RATE_LIMIT_TRACKING_READ_WINDOW` | `60` / `1m` | Lectura de seguimiento público |
| `RATE_LIMIT_TRACKING_ACTION_REQUESTS` / `RATE_LIMIT_TRACKING_ACTION_WINDOW` | `10` / `10m` | Aprobación/rechazo público |
| `RATE_LIMIT_MP_WEBHOOK_REQUESTS` / `RATE_LIMIT_MP_WEBHOOK_WINDOW` | `300` / `1m` | Webhook de Mercado Pago |
| `RATE_LIMIT_CONSUMER_REQUESTS` / `RATE_LIMIT_CONSUMER_WINDOW` | `5` / `1h` | Pedidos públicos de baja y arrepentimiento |

El limitador vive en memoria: con varias réplicas, complementalo con un límite compartido en el
load balancer/WAF/API gateway. `X-Forwarded-For` solo se interpreta si el peer del socket está dentro
de `TRUSTED_PROXY_CIDRS`; en ese caso se recorre de derecha a izquierda omitiendo los proxies
confiables y el primer salto no confiable es el cliente. Un valor inválido hace fallar el arranque.
Si queda vacío, todos los clientes detrás del proxy comparten el bucket de la IP del proxy.

Sugerencia para Railway: `TRUSTED_PROXY_CIDRS=10.0.0.0/8,100.64.0.0/10,172.16.0.0/12,192.168.0.0/16,fd00::/8`.
Verificá primero qué IP de peer usa Railway en tu servicio (por ejemplo, registrando temporalmente
`getRemoteAddr()`) antes de confiar en un rango.

### Email, plan y runtime

Ver [Email transaccional](docs/operations/email.md) para arranque local, evidencia de
configuración HTTPS e historial del dominio `orden-fix.com.ar`. La clave va en backend, nunca en `VITE_*`.
Los tres recorridos usan `https://api.resend.com/emails`, sin fallback SMTP ni reintento
automático: conexión hasta 5 s y plazo completo de envío/respuesta hasta 10 s.

| Variable | Obligatoria | Default | Para qué |
|----------|:--:|---------|----------|
| `MAIL_ENABLED` | ⬜ | `false` | Habilita emails reales; desactivado no registra destinatario ni contenido |
| `API_KEY_RESEND` | ✅ si mail está activo | — | Clave de envío HTTPS; `MAIL_PASSWORD` no la reemplaza |
| `MAIL_FROM` | ⬜ | `OrdenFix <onboarding@resend.dev>` | Remitente; usar dominio verificado en producción. Valor **sin comillas** (formato `Nombre <email@dominio>`): con comillas la app no inicia si `MAIL_ENABLED=true` |
| `APP_PUBLIC_URL` | ✅ para enlaces públicos | `http://localhost:5173` | Origen HTTPS del frontend desplegado, sin ruta, query ni fragmento |
| `FREE_MAX_REPARACIONES` | ⬜ | `25` | Tope mensual del plan FREE |
| `APP_BUSINESS_ZONE` | ⬜ | `America/Argentina/Buenos_Aires` | Zona IANA que define el día calendario de ingreso, entrega y garantía (un ingreso a las 23:30 de Argentina es del día en curso, no del siguiente en UTC). Los instantes se guardan siempre en UTC |

En Railway, cargar `API_KEY_RESEND` explícitamente en el servicio backend: una variable
`MAIL_PASSWORD` existente no configura HTTPS. Mantener `MAIL_ENABLED=false` hasta validar
el entorno y autorizar un envío propio. Reparaciones y cierre conservan sus opt-ins
independientes; ver la guía antes de activarlos. No se requiere host, puerto ni usuario SMTP.

Opt-ins por canal (todos requieren además `MAIL_ENABLED=true` y `API_KEY_RESEND`):

| Variable | Default | Para qué |
|----------|---------|----------|
| `ORDENFIX_REPARACIONES_EMAIL_ENABLED` | `false` | Captura eventos "equipo listo" para avisar al cliente |
| `ORDENFIX_REPARACIONES_EMAIL_DELIVERYENABLED` | `false` | Registra el transporte HTTPS de esos avisos |
| `ORDENFIX_REPARACIONES_EMAIL_SCHEDULERENABLED` | `false` | Agenda el worker que los envía |
| `CONSUMER_REQUEST_EMAIL` | `contacto@orden-fix.com.ar` | Buzón que recibe cada pedido de baja o arrepentimiento |
| `ORDENFIX_CLOSURE_NOTIFICATIONS_ENABLED` | `false` | Registra el adaptador de avisos de cierre de cuenta |
| `ORDENFIX_CLOSURE_NOTIFICATIONS_SCHEDULED` | `false` | Agenda el envío de avisos de cierre |

Los tres primeros no tienen placeholder en `application.properties`: Spring los toma por
binding relajado de variables de entorno (`ordenfix.reparaciones.email.delivery-enabled` →
`ORDENFIX_REPARACIONES_EMAIL_DELIVERYENABLED`, sin guiones). Verificación y reset de
contraseña sólo necesitan `MAIL_ENABLED`, `API_KEY_RESEND` y `MAIL_FROM`.
Health saludable o aceptación del proveedor no demuestran recepción en una casilla.

### Fotos privadas de reparaciones

Apagadas por defecto: con `PHOTOS_PRIVATE_ENABLED` sin definir, los endpoints de fotos responden
503 `FOTOS_PRIVADAS_NO_DISPONIBLES`. Usan la misma base y el mismo usuario de base que el resto de la
app (sin pool, rol ni claves de cifrado propios; no dependen del módulo de consentimiento). La atestación del
cliente es una casilla que se guarda en la propia foto.

| Variable | Obligatoria | Default | Para qué |
|----------|:--:|---------|----------|
| `PHOTOS_PRIVATE_ENABLED` | ✅ para activar | `false` | Habilita el servicio y su tarea de limpieza (`photos.private.enabled`) |
| `R2_ACCOUNT_ID` | ✅ si está activo | — | Cloudflare: ID de la cuenta (32 caracteres) |
| `R2_BUCKET` | ✅ si está activo | — | Nombre del bucket privado de fotos |
| `R2_ACCESS_KEY_ID` | ✅ si está activo | — | Token de R2: Access Key ID |
| `R2_SECRET_ACCESS_KEY` | ✅ si está activo | — | Token de R2: Secret Access Key |
| `PHOTOS_PRIVATE_RETENTION` | ⬜ | `P1825D` | Retención ISO-8601 de cada foto (mayor a 15 min); vencida, la limpieza la elimina |

Con el flag en `true` y las cuatro variables `R2_*` vacías, la app arranca con las fotos apagadas y lo avisa en el
log. Si falta sólo alguna o es inválida, no arranca.

Apagar el flag no borra los archivos existentes: sólo los vuelve inaccesibles por la API.
El alta del bucket y del token está en [Operación de fotos privadas](docs/operations/private-photos.md).

> **Importante:** Java necesita ~512 MB de RAM. Evitá instancias de 256 MB.

---

## 2. Base de datos (Postgres)

**PostgreSQL 18.7 (Debian/glibc)**, la misma versión que usan los tests; ver la sección 2.1.
Opciones gratis (conviene que ofrezcan 18):
- **Neon** (https://neon.tech) — serverless, ~0,5 GB free, se apaga sola.
- **Supabase** (https://supabase.com) — 500 MB free.

Creá la base y copiá la cadena de conexión en formato JDBC:
`jdbc:postgresql://<host>:<port>/<database>?sslmode=require` (Neon/Supabase requieren SSL).
Usuario y password van en `DB_USERNAME` / `DB_PASSWORD`.

> No hace falta crear tablas: **Flyway** aplica las migraciones V1…V47 en orden en el primer arranque.

### 2.1 Política de versión de PostgreSQL

- **Versión probada: PostgreSQL 18.7 sobre Debian/glibc** (en producción,
  `PostgreSQL 18.7 (Debian 18.7-1.pgdg13+5)`, glibc 2.41). Las migraciones y las pruebas de integración
  corren sobre ella.
- **No hay huellas del catálogo.** El preflight de los checkpoints de recuperación
  (`RecoveryReadSchemaPreflight`) exige PostgreSQL 16 o superior, la configuración de sesión esperada y que
  todas las migraciones incluidas en la app estén aplicadas con éxito. Una actualización menor no lo bloquea.
- **Producción usa un tag exacto.** Fijá la imagen del servicio Postgres de Railway en `18.7`, nunca en
  un tag flotante (`18`, `latest`) ni en una variante Alpine/musl: cambiar de libc altera las collations.
- **Los tests usan la misma imagen.** `src/test/java/.../TestPostgres.java` (`IMAGE = "postgres:18.7"`)
  es la única referencia de imagen de Testcontainers; CI (`ci.yml` y `ci-heavy.yml`) corre sobre ella.
- **Para actualizar PostgreSQL**, primero cambiá `TestPostgres.IMAGE`, corré `./mvnw -o -B clean verify` y
  actualizá esta sección; recién después mové el tag de Railway.
- **Datos.** Hoy los datos de Railway son de prueba y pueden recrearse; con datos reales, un cambio de
  versión mayor requiere además un plan de `pg_dump`/`pg_restore` verificado antes de mover el tag.

---

## 3. Opción A — Railway (todo en un lugar, ~US$5/mes)

1. New Project → **Deploy from GitHub repo** (detecta el `Dockerfile`).
2. Add → **Database → PostgreSQL** (te da las credenciales). Fijá su imagen en el tag exacto `18.7`
   (sección 2.1).
3. En el servicio del backend → **Variables**: cargá las de la sección 1
   (apuntando `DB_URL/USERNAME/PASSWORD` a la Postgres de Railway).
4. Railway expone el puerto automáticamente (la app escucha en 8080).
5. Deploy. El healthcheck puede apuntar a `/actuator/health`.

## 4. Opción B — Render + Neon (free para validar)

1. Postgres en **Neon** (sección 2).
2. En Render → **New → Web Service → Build from a Dockerfile** (repo de GitHub).
3. Instance type: al menos **512 MB**. Health check path: `/actuator/health`.
4. **Environment**: cargá todas las variables (la `DB_*` apunta a Neon).
5. Deploy.
> El free de Render **se duerme** tras inactividad (arranque en frío lento en Java). Para algo
> "en serio", usá un tier pago o Railway.

## 5. Opción C — Koyeb / Fly.io + Neon

Igual que Render: contenedor desde el `Dockerfile`, Postgres en Neon, variables de la sección 1,
health check en `/actuator/health`.

---

## 6. Frontend y CORS

- En el frontend seteá `VITE_API_URL` apuntando a la URL pública del backend.
- En el backend agregá el dominio del front a `CORS_ORIGINS` (coma-separado). Sin esto, el navegador
  bloquea las llamadas.

---

## 7. MercadoPago en producción (si vas a cobrar)

1. Activá las **credenciales de producción** en el panel de MercadoPago.
2. Cargá `MP_ACCESS_TOKEN`, `MP_WEBHOOK_SECRET`, `MP_COLLECTOR_ID`, `MP_APPLICATION_ID` y una
   `MP_BACK_URL` HTTPS. El monto productivo actual es `MP_AMOUNT=24900` en `ARS`.
3. Para un alta gradual, desplegá primero con `MP_ENABLED=true` y `MP_CHECKOUT_ENABLED=false`: así
   funcionan webhooks, bajas y conciliación, pero nadie puede crear un checkout nuevo.
4. Configurá la **URL de notificaciones (webhook)** → `https://<tu-backend>/api/pagos/webhook` y
   verificá que la clave secreta corresponda exactamente a esa aplicación. Suscribí los tópicos
   `subscription_preapproval`, `subscription_authorized_payment` y `payment`.
5. Validá IDs, retorno HTTPS e idempotencia con credenciales de prueba; recién después activá
   `MP_CHECKOUT_ENABLED=true`.
6. Ante una incidencia de cobro, bajá solo `MP_CHECKOUT_ENABLED=false`. No desactives
   `MP_ENABLED` si todavía necesitás procesar webhooks, cancelaciones o conciliación.

El API y frontend pueden seguir usando `http://localhost` para desarrollo sin MP. Para probar MP
activo, tanto `MP_BACK_URL` como el endpoint de webhook deben ser URLs HTTPS públicas: usá un túnel
o un ambiente de staging; Mercado Pago no puede llamar a `localhost`.

---

### 7.1 PRO de cortesía (sin pago)

Se otorga y se revoca solo por SQL (migración V63). `cortesia_pro_hasta` es el último día incluido (fecha
argentina); `cortesia_pro_motivo` es interno y la API nunca lo expone. Mientras dure, un taller operativo
tiene acceso PRO y puede escribir, sin importar su plan/estado; al vencer vuelve a lo que diga su suscripción
guardada. No toca ningún campo de MercadoPago ni lo borra el cron de trials.

```sql
-- 1. Encontrar el taller a partir del email de un usuario
SELECT taller_id FROM users WHERE email = 'persona@ejemplo.com';

-- 2. Otorgar (o extender)
UPDATE suscripciones
   SET cortesia_pro_hasta = DATE '2027-06-30', cortesia_pro_motivo = 'beta tester'
 WHERE taller_id = 123;

-- 3. Revocar
UPDATE suscripciones SET cortesia_pro_hasta = NULL, cortesia_pro_motivo = NULL WHERE taller_id = 123;

-- 4. Ver quién tiene cortesía
SELECT taller_id, cortesia_pro_hasta, cortesia_pro_motivo FROM suscripciones WHERE cortesia_pro_hasta IS NOT NULL;
```

---

## 8. Verificación post-deploy

- `GET https://<tu-backend>/actuator/health` → `{"status":"UP"}`.
- En los logs, Flyway debe decir `Successfully applied N migrations` y `Started MvgrReparacionesBackendApplication`.
- Probá `POST /api/auth/register` para crear un taller y luego `POST /api/auth/login`.
- Confirmá que las respuestas limitadas devuelvan `429` y `Retry-After`, y que el proxy entregue la
  IP real conforme a `TRUSTED_PROXY_CIDRS`.
- Con MP activo, verificá en logs que el worker de reintentos y la conciliación arranquen sin errores;
  no registres access tokens, firmas ni cuerpos de webhook.

---

## 9. Build y verificación local/CI

Requiere **JDK 21** y Docker activo. `clean verify` ejecuta la suite normal, el integration test real
de migraciones sobre `postgres:18.7` (la misma versión que producción, sección 2.1) mediante Testcontainers, `Flyway + JPA validate`, genera el
JAR y comprueba que no incluya archivos de secretos.

```bash
export JAVA_HOME=<ruta-a-un-JDK-21>
java -version               # debe informar 21
docker info                 # Testcontainers necesita un daemon accesible
./mvnw clean verify
```

La primera corrida puede descargar la imagen `postgres:18.7`. `PostgresMigrationIT` exige Docker,
no puede quedar omitido y comprueba explícitamente V17–V20; si el daemon no está disponible,
`clean verify` debe fallar.

Solo después de un `clean verify` exitoso generá/levantá el artefacto o la imagen:

```bash
java -jar target/*.jar      # alternativa local: ./mvnw spring-boot:run
docker build -t ordenfix-backend .
```

CI ejecuta ambos gates: verifica Maven sobre PostgreSQL y después construye la imagen del mismo SHA.
Promové esa imagen por digest entre ambientes; no la reconstruyas para producción.

El contrato de la API para el frontend está en **`FRONTEND_INTEGRATION.md`**.
