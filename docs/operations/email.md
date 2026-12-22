# Email transaccional — Resend y dominio OrdenFix

## Estado actual del código — HTTPS

Los tres recorridos usan el cliente compartido `ResendEmailClient` mediante HTTPS:
verificación/recuperación de cuenta, reparación completada y cierre/restauración.
No hay fallback SMTP. El endpoint de producción es fijo: `https://api.resend.com/emails`.
Los envíos y los opt-ins independientes permanecen apagados por defecto.

Esta migración local no acredita el despliegue de esta rama, las variables actuales
de Railway, el estado actual del dominio en Resend ni recepción en casillas reales.
Las pruebas históricas de entrega SMTP que siguen no son pruebas de entrega HTTPS.

## Evidencia histórica — SMTP y dominio, 2026-09-12

**Corte B, 2026-09-12:** `cuenta.orden-fix.com.ar` está Verified en Resend,
región São Paulo (`sa-east-1`). Los tres registros pedidos por el proveedor se
publicaron manualmente en Vercel y respondieron en DNS público. El usuario autorizó
expresamente esos registros y un único envío de prueba a su propia casilla.

- El remitente local es `OrdenFix <notificaciones@cuenta.orden-fix.com.ar>`.
  Se modificó únicamente `MAIL_FROM` en el archivo privado ignorado; claves y otras
  propiedades se preservaron. No se cambió la configuración de un backend desplegado.
- El adaptador Java real obtuvo una única aceptación SMTP observada, sin arrancar
  la app, DB o Flyway. Resend registró **Sent y Delivered**, 2026-09-12 10:12 -03:00,
  para el mensaje `78e024f6-261e-4269-a464-05f2f9472706`.
  El titular confirmó que recibió el correo el 2026-09-12. No especificó la carpeta
  de recepción; no se infiere Recibidos ni Spam.
- No se configuró dominio de tracking, no se habilitó recepción de correo ni se dio
  acceso automático a Resend sobre Vercel. El enlace backend → Resend exige STARTTLS;
  la política Resend → servidor receptor conserva el valor `Opportunistic` observado
  en el panel. No se acredita TLS obligatorio en ese segundo tramo para todo destino.
- Vercel muestra `orden-fix.com.ar` conectado al proyecto `order-fix`, redirigiendo a
  `www.orden-fix.com.ar`, también conectado; certificados administrados por Vercel.
  Esto acredita la configuración del panel, no el repositorio/rama desplegado ni el
  funcionamiento del frontend/backend de este plan en esa URL. No hubo deploy.

En el corte A se comprobó la nueva clave con SMTP AUTH/NOOP sin enviar correos, se
corrigió `MAIL_PASSWORD=${API_KEY_RESEND}` y se aprobaron 61 tests focalizados. La clave
conserva permiso de envío; no se amplió a Full access. La evidencia de DNS, remitente
y mensaje está en el [cierre del corte B](../plans/2026-09-12-email-dominio-entrega-implementation.md).

## Arranque local

`SPRING_CONFIG_IMPORT` es una variable de entorno del proceso, no una línea que deba
copiarse dentro de `application.properties`. El archivo de secretos está excluido de
los recursos del build y no se importa automáticamente durante pruebas o producción.

Desde la raíz del backend, con Java 21 configurado:

```sh
./scripts/run-local.sh
```

El launcher importa el `src/main/resources/application-secret.properties` local ya
existente sólo para `spring-boot:run`. No inicia nada al compilar ni al probar. Si el
archivo falta o no es legible, falla antes de Maven. Para guardar la configuración
fuera del repositorio, se puede indicar una ruta, incluyendo rutas con espacios:

```sh
./scripts/run-local.sh /ruta/privada/ordenfix-secrets.properties
```

En un IDE se configura la variable `SPRING_CONFIG_IMPORT=file:/ruta/privada/ordenfix-secrets.properties`
en la ejecución de la aplicación. No se versiona una ruta absoluta de esta máquina.
El arranque usa la base y los servicios configurados en ese archivo, igual que el
arranque habitual; este corte no ejecuta la aplicación con credenciales reales.

## Contrato de configuración

| Propiedad externa | Uso |
| --- | --- |
| `MAIL_ENABLED` | `false` por defecto; `true` permite el transporte, sujeto a las demás barreras. |
| `API_KEY_RESEND` | Credencial de envío HTTPS directa, requerida para preparar un mensaje real. |
| `MAIL_FROM` | Identidad autorizada por Resend; producción necesita un dominio verificado. Se carga **sin comillas**, con el formato `Nombre <email@dominio>`; con `MAIL_ENABLED=true` un valor inválido (comillas, vacío, varias direcciones) impide el arranque. |
| `APP_PUBLIC_URL` | Origen HTTPS del frontend desplegado, sin credenciales, ruta, query ni fragmento. Local: `http://localhost:5173`. |
| `EMAIL_DAILY_ATTEMPT_LIMIT` / `EMAIL_RECIPIENT_COOLDOWN_SECONDS` | `80` / `60`; límites compartidos que no activan envíos. |

`MAIL_PASSWORD`, `MAIL_HOST`, `MAIL_PORT` y `MAIL_USERNAME` ya no configuran el
transporte. No se interpreta `MAIL_PASSWORD=${API_KEY_RESEND}` como sustituto de
la variable `API_KEY_RESEND`: la clave debe estar disponible con su propio nombre
en el backend. No copiarla a `VITE_*`, Git, logs ni capturas de configuración.

El cliente usa POST con Bearer auth, texto/HTML UTF-8, sin redirecciones ni
reintentos automáticos. La conexión está acotada a 5 s y el plazo completo de
petición y lectura de respuesta a 10 s; la respuesta se limita a 16 KiB. La
preparación ocurre antes de consumir el permiso final. Los envíos se ejecutan
fuera de las transacciones SQL; la admisión, las plantillas y las respuestas
públicas genéricas conservan su contrato. Un resultado ambiguo no autoriza un
reenvío automático. Aceptación del proveedor no significa entrega a la casilla.

### Diagnóstico de fallos de preparación

Cuando el mensaje no pasa la validación local, el log indica sólo la parte inválida
(nunca la dirección, el asunto ni el cuerpo):

| Log `No se pudo enviar el email transaccional (…)` | Causa probable |
| --- | --- |
| `mensaje ausente` | El código invocó el envío sin mensaje (defecto del llamador, no de configuración). |
| `remitente inválido` | `MAIL_FROM` mal formado; el caso típico son comillas literales en la variable (`"OrdenFix <x@y>"`). Corregirla sin comillas. |
| `destinatario inválido` | El email del destinatario no es una única dirección válida. |
| `asunto inválido` | Asunto vacío o con caracteres de control. |
| `contenido inválido` | Cuerpo HTML vacío o no serializable. |

Otros valores entre paréntesis son el nombre de una excepción inesperada.

### Preparar Railway sin activar envíos

1. Confirmar qué rama/artefacto está desplegado y cargar `API_KEY_RESEND`, `MAIL_FROM`
   y `APP_PUBLIC_URL` en el servicio **backend**, sin exponer sus valores.
2. Mantener `MAIL_ENABLED=false` y los flags de reparación/cierre desactivados hasta
   autorizar la activación y una prueba con cuenta propia. La captura de reparación,
   delivery y scheduler son opt-ins separados; cierre separa notificaciones y scheduler.
3. En un corte autorizado, comprobar aceptación y luego recepción/enlaces reales.
   Un HTTP genérico de recuperación o un health saludable no acredita envío. El
   indicador SMTP de health se mantiene desactivado defensivamente; no prueba HTTPS.

Si no sale correo, revisar primero la versión desplegada, las barreras y la
presencia de `API_KEY_RESEND` con su nombre exacto, sin imprimir su valor. Después,
revisar solamente códigos/outcomes sanitizados y el panel del proveedor bajo
una autorización separada. No forzar estados inciertos ni usar un reenvío real
como diagnóstico automático. No se han inspeccionado variables de Railway en este corte.

## Etapas anteriores y límites de su evidencia

Las secciones históricas siguientes conservan las pruebas, contratos y decisiones
de cada corte. Sus referencias a SMTP, MIME, `JavaMailSender` o adaptadores todavía
pendientes describen aquella etapa; el transporte vigente es HTTPS según el
contrato anterior y H1–H5 al final. No reinterpretar aceptación SMTP histórica
como entrega HTTPS ni como verificación actual de DNS o del despliegue.

## Enlaces de cuenta — validación local 2026-10-03

La verificación y recuperación usan el mismo constructor puro. `APP_PUBLIC_URL`
requiere un origen HTTPS sin credenciales, ruta, query ni fragmento; admite una
`/` final y la normaliza antes de agregar `/verificar-email` o `/reset-password`.
HTTP sólo admite localhost, 127.0.0.1 y [::1] para laboratorio. Los tokens deben
ser no vacíos y usar exclusivamente el alfabeto URL-safe existente.

Un origen o token inválido no envía el enlace ni registra sus valores. La
verificación conserva `DELIVERY_FAILED`; recuperación registra solamente
`INVALID_ACCOUNT_LINK`, mantiene la respuesta genérica y el commit del token,
y no agenda el envío. No cambia emisión, reemplazo, vigencia, uso único,
anti-enumeración ni callbacks poscommit. El escape HTML sigue en la plantilla.

`MAIL_ENABLED=false` conserva el bloqueo de SMTP y la cuarentena conserva su
barrera de arranque; esta unidad no agrega revocación dinámica de una instancia
ya iniciada. Las pruebas usan repositorios, transacciones y correo sintéticos:
no acreditan entrega real, configuración Railway/Vercel ni Email C desplegado.

## Presentación de los correos — 2026-09-19

`AccountEmailTemplate` comparte el formato de verificación/alta y recuperación:
marca OrdenFix, botón principal, vigencia, aviso ante una solicitud no reconocida
y enlace completo alternativo. HTML usa tablas y estilos inline, tipografía de
sistema y ningún recurso remoto. SMTP envía `multipart/alternative` con texto y
HTML UTF-8, sin adjuntos. El asunto y el remitente configurado se conservan.

El alta del titular y del empleado usa la confirmación de email; no dispara un
segundo correo de bienvenida. La contraseña del empleado sigue siendo definida
por el titular, nunca incluida en el mensaje. El botón de recuperación lleva al
formulario: abrir el email o el enlace no cambia la contraseña por sí mismo.
Los plazos actuales son 48 horas para verificar y una hora para recuperar; el
render recibe el plazo del emisor. Reenviar conserva el reemplazo de tokens previo.

Nombre y enlace se escapan al renderizar HTML. Las dos representaciones contienen
el mismo enlace de un solo uso y no se registran en logs. La entrega sigue después
del commit, con los mismos límites y respuesta genérica ante fallos.

La [validación local del formato](../plans/2026-09-19-emails-cuenta-formato-design.md)
incluye MIME y previews de navegador con datos sintéticos. Antes de cerrar Email C,
comprobar los mensajes recibidos y sus enlaces en los clientes de correo elegidos,
incluido móvil. Un preview de HTML no acredita el render del cliente receptor.

La [recuperación integrada local](../plans/2026-09-19-recuperacion-password-integracion-local-design.md)
también quedó acreditada con navegador y PostgreSQL 16: solicitud genérica, CTA del
HTML real, reemplazo/uso único del enlace, revocación de la sesión anterior e ingreso
con la nueva clave. Usa un buzón sintético y no entrega correos a proveedores;
Email C conserva la validación del recorrido desplegado.

## Entrega real desde local — 2026-09-19

La [prueba de alta y recuperación](../plans/2026-09-19-email-entrega-recorridos-local-design.md)
quedó aprobada con dos envíos autorizados por el titular. Ambos llegaron a Recibidos
en Gmail, con SPF/DKIM aprobados y HTML/texto alternativo; se revisó su formato en
Gmail web. Los enlaces extraídos de esos mensajes verificaron la cuenta descartable
y permitieron cambiar la clave e ingresar de nuevo en la app local.

El laboratorio utilizó PostgreSQL descartable y terminó detenido, sin tocar la base
habitual ni cambiar secretos o DNS. Los enlaces están consumidos y el entorno fue
eliminado. Esto completa la entrega real desde local; Email C sigue requiriendo el
recorrido desplegado con HTTPS y comprobación desde otro dispositivo.

## Dominio configurado y siguiente entorno

El dominio de envío ya configurado es `cuenta.orden-fix.com.ar`, con remitente
`OrdenFix <notificaciones@cuenta.orden-fix.com.ar>`. Los registros de su zona Vercel son:

| Nombre relativo a orden-fix.com.ar | Tipo | Valor | TTL / prioridad |
| --- | --- | --- | --- |
| `resend._domainkey.cuenta` | TXT | Clave pública DKIM emitida por Resend; huella en el cierre B | 60 |
| `send.cuenta` | TXT | `v=spf1 include:amazonses.com ~all` | 60 |
| `send.cuenta` | MX | `feedback-smtp.sa-east-1.amazonses.com.` | 60 / 10 |

El MX pertenece al Return-Path de rebotes; no crea una casilla atendida. No se modificó
el MX raíz, DMARC, registros web, nameservers ni configuración de otros dominios.

Para el **corte C**:

1. Identificar el despliegue real de frontend y backend y comprobar que corresponde a
   estas ramas/cambios. El proyecto `order-fix` y su redirección ya existen: no duplicarlos
   ni asumir que su versión desplegada coincide con la versión local sin comprobarlo.
2. Configurar en el servicio backend del entorno `MAIL_ENABLED`, la clave de envío y
   el mismo `MAIL_FROM` verificado. No copiar secretos a Vercel/Vite ni a Git.
3. Alinear el origen HTTPS realmente usado con `APP_PUBLIC_URL` y `CORS_ORIGINS`;
   configurar `VITE_API_BASE_URL` con la API HTTPS del entorno. La redirección actual
   apunta a `www`, pero no se reemplaza la URL local por una URL pública sin probar el
   recorrido desplegado. `CorsConfig` consume la variable; no requiere editar Java.
4. Probar registro/verificación, reenvío y recuperación hasta consumir enlaces reales,
   con cuenta propia de prueba y permisos para esos envíos. La prueba del corte B usó
   texto sintético sin enlaces ni tokens, y no valida esos recorridos.

El correo de soporte y los canales de privacidad/legal requieren una recepción atendida;
verificar un remitente transaccional no crea ese circuito. Su definición y la identidad
registral siguen diferidas hasta después de MP y Email, por decisión del usuario.

## Cortes restantes

- **Email A:** configuración local, SMTP seguro y regresión de cuenta. Evidencia en el
  [plan del corte](../plans/2026-09-12-email-transaccional-implementation.md).
- **Email B cerrado:** dominio, DNS, entrega al servidor receptor y recepción confirmada por el titular.
- **Email C:** recorrido con frontend y backend de staging, enlaces HTTPS y operación del envío.

## Referencias oficiales consultadas

- [Resend SMTP](https://resend.com/docs/send-with-smtp).
- [Dominios y subdominios](https://resend.com/docs/dashboard/domains/introduction).
- [Registros Resend en Vercel](https://resend.com/docs/knowledge-base/vercel).
- [Errores y permiso de envío](https://www.resend.com/docs/api-reference/errors).
- [Agregar dominio al proyecto Vercel](https://vercel.com/docs/domains/working-with-domains/add-a-domain).


## Avisos de cierre y restauración — opt-in local

El [corte de avisos](../plans/2026-09-19-cierre-avisos-email-design.md) conecta la cola
V34 al mismo `JavaMailSender` y remitente. Conserva el comportamiento best effort del
alta/recuperación; los avisos usan un adaptador con resultado explícito. Sin cambios
SQL, colas nuevas, endpoint o envío real durante este corte.

| Configuración | Predeterminado | Efecto |
| --- | --- | --- |
| `MAIL_ENABLED` | `false` | Permite transporte de correo; también debe estar activo para los avisos. |
| `ORDENFIX_CLOSURE_NOTIFICATIONS_ENABLED` | `false` | Registra el adaptador de avisos. |
| `ORDENFIX_CLOSURE_NOTIFICATIONS_SCHEDULED` | `false` | Con los dos anteriores activos, agenda sólo avisos cada 60 s tras 60 s iniciales. |

Las propiedades internas son `ordenfix.cuenta.cierre.notifications-enabled` y
`ordenfix.cuenta.cierre.notifications-scheduled`. El worker manual interno
`runNextNotification()` tampoco procesa cancelaciones de renovación. Sin puerto de
notificación no reclama filas ni consume intentos. El scheduler procesa como máximo
dos efectos por ronda/instancia y evita superposición local; la cola coordina otras
instancias. Desactivar los flags impide nuevos reclamos, no cancela un SMTP en curso.
No habilitar estos flags sobre datos restaurados sin completar la cuarentena y la
conciliación del [runbook de recuperación](../runbooks/cierre-recuperacion-backup.md).

El destinatario se resuelve del titular ADMIN activo/verificado del taller y del
historial exacto de la operación. Dos lecturas REQUIRES_NEW/READ_COMMITTED comprueban
identidad y lease antes del envío, sin bloquear filas durante SMTP. La dirección debe
ser única, sin listas/grupos/nombre visible ni caracteres de control. Los cambios del
titular posteriores a la última lectura no son atómicos con el transporte; no existe
una transacción distribuida SMTP/SQL. No se copian destinatarios/cuerpos a la cola.

`APP_PUBLIC_URL` para estos avisos debe ser un origen HTTPS sin usuario, ruta, query
ni fragmento; se acepta `/` final. HTTP sólo admite localhost/127.0.0.1/[::1] para
laboratorio. El único enlace agrega `/cuenta` y requiere sesión del titular, sin token.
Las plantillas HTML/texto describen operaciones históricas, fechas de Argentina y
remiten a Cuenta para el estado actual. No prometen borrado total ni reactivación de
suscripciones. Un cierre anterior a una restauración puede enviarse después: su
fecha y redacción no afirman que el taller siga cerrado.

| Estado durable | Interpretación |
| --- | --- |
| `PENDIENTE` | No enviado todavía o fallo conocido antes de llamar SMTP; reintento con backoff y mismo efecto. |
| `EN_CURSO` | Un worker conserva un lease de 120 s; no iniciar otro envío. |
| `CONFIRMADO` | SMTP retornó aceptación y el ACK SQL se confirmó dentro del lease. No acredita Recibidos. |
| `INCIERTO` | Posible envío, lease vencida, identidad inválida o intentos agotados; requiere revisión y no se reenvía automáticamente. |

Cualquier excepción a partir de `JavaMailSender.send` es incierta, aun si parece un
rechazo de transporte. Si SMTP aceptó pero se pierde el ACK SQL, el efecto vence a
INCIERTO. Los timeouts SMTP de 5/10/10 s siguen siendo por operación, no una garantía
sobre duración total. No forzar PENDIENTE ni invocar el adaptador suelto para resolver
avisos inciertos: conservar evidencia y revisar con el proveedor en un corte posterior.
No hay logs con correo, cuerpo, SQL, token o causa del proveedor.

Esta implementación sigue desactivada. La aceptación SMTP local sintética no prueba
entrega de estas plantillas en un buzón real; esa comprobación se reserva para la
activación autorizada y el recorrido desplegado de Email C.

## Captura de reparación completada (E1)

`ordenfix.reparaciones.email.enabled=false` por defecto. Con una configuración sintética
explícita, PUT y PATCH capturan una fila de `reparacion_email_eventos` sólo cuando una
reparación existente cambia a `COMPLETADO`. El bloqueo de reparación y la restricción
única impiden duplicar el evento; una repetición del mismo estado no agrega trabajo.
No se capturan altas ya completadas, datos históricos, presupuestos ni devoluciones
sin reparación. Sin email del cliente queda `SIN_EMAIL`; con email queda `PENDIENTE`.

La fila contiene referencias y metadata, no destinatario, mensaje ni código público.
Evento y reparación usan la misma transacción: un rollback o fallo de persistencia
no deja una captura parcial. El borrado de la reparación elimina su metadata por FK.
No hay dispatcher, reintento, endpoint de estado ni envío SMTP en esta unidad.
La bandera no autoriza activar `MAIL_ENABLED`, cambiar proveedores o enviar correos.
Los permisos y las pruebas locales no acreditan entrega ni despliegue.

## Plantilla y transporte de reparación completada (E2-S)

La plantilla HTML/texto enlaza al seguimiento público existente, donde se consulta
el estado actual y el presupuesto. No incluye importes, datos del cliente, imágenes
externas ni nuevos tokens. El enlace es un secreto de acceso: no se debe compartir,
registrar ni persistir en metadata de envío. Las representaciones del contenido y
del payload transitorio están redactadas.

`ordenfix.reparaciones.email.delivery-enabled=false` por defecto. El adaptador sólo
se registra con este flag, `ordenfix.reparaciones.email.enabled` y `mail.enabled`
explícitamente activos. Además comprueba los tres flags, cuarentena (sólo el valor
exacto `false` permite transporte) y ausencia de transacción antes de resolver SMTP;
repite la comprobación antes de enviar. La barrera de inicio por recuperación no
cambia. El origen público debe ser HTTPS sin credenciales, ruta, query ni fragmento;
HTTP sólo admite localhost/127.0.0.1/[::1] para pruebas locales. El código ocupa un
único segmento seguro del enlace existente, con longitud máxima de 20 caracteres.

| Resultado interno | Interpretación |
| --- | --- |
| `DISABLED` | No se intentó enviar: flag, cuarentena o transacción bloquean el transporte. |
| `PRE_SEND_FAILURE` | Fallo conocido antes de llamar a SMTP. No acredita envío ni autoriza reintento sin el worker durable. |
| `ACCEPTED` | SMTP retornó normalmente; no acredita entrega al buzón ni ACK SQL. |
| `UNCERTAIN` | La llamada de envío lanzó una excepción; puede haber sido aceptada y no debe reenviarse a ciegas. |

Esta unidad no reclama eventos, resuelve clientes, agenda avisos, expone endpoints
ni se invoca desde la reparación. El futuro worker durable debe validar taller,
destinatario, estado y lease contra datos actuales antes de invocar el puerto;
debe tratar la incertidumbre de envío/ACK sin reenvío automático. Habilitar flags
no implementa ese worker ni autoriza correos reales. Los tests sólo observan MIME
en memoria y `JavaMailSender` simulado, sin SMTP real, DB o arranque de aplicación.
La compatibilidad V41, cola/recuperación, API/UI y validación de entrega/despliegue
siguen pendientes. Esta unidad no acredita preparación para producción.


## Metadata de entrega de reparación completada (E2-M)

V42 agrega a la captura existente los estados `EN_CURSO`, `ACEPTADO`, `FALLO_PREVIO`
e `INCIERTO`, conservando `PENDIENTE` y `SIN_EMAIL`. Los intentos están acotados a
0–10; un envío en curso necesita un token y una vigencia de lease, y únicamente
`ACEPTADO` admite una fecha de aceptación. SMTP aceptado no significa entrega en
la casilla del cliente. La metadata no contiene destinatario, cuerpo, código de
seguimiento ni errores del proveedor.

Los eventos V41 existentes conservan identidad, estado y fecha original. La
migración inicializa su disponibilidad y actualización desde `created_at`; los
valores predeterminados mantienen compatible el INSERT de captura original.
Los índices se crean antes del relleno para evitar variaciones de catálogo por
cadenas HOT. No se generan avisos a partir de reparaciones históricas.

La admisión verifica el delta V42 y la historia ordenada con V42 como última
migración; los perfiles V41 e históricos permanecen congelados. La recuperación
acredita por separado catálogos PostgreSQL 16 C/en_US migrados y restaurados.
Una lease vencida o un ACK incierto no autoriza reenvío automático: el futuro
worker debe conservar la incertidumbre y nunca reconstruir `PENDIENTE` a ciegas.

Esta unidad no incorpora worker, scheduler, endpoint de estado/reintento ni UI,
no cambia verificaciones de cuenta y no activa SMTP. La captura y el transporte
siguen desactivados de forma predeterminada; los envíos reales y las pruebas
del recorrido desplegado requieren autorización y configuración independientes.

## Worker durable de reparación completada (E2-W)

El worker interno procesa como máximo un intento por llamada a `runNext()`. No
incorpora scheduler, endpoint ni activación: capture, mail y delivery conservan sus
valores predeterminados `false`. Sin transporte, con cuarentena distinta del valor
literal `false` o con una transacción activa del llamador, no reclama ni envía.
Las referencias al «futuro worker» en los cortes anteriores describen el alcance
histórico de esas unidades, no una garantía de activación del recorrido completo.

Cada claim se confirma en una transacción nueva READ_COMMITTED de hasta 5 s antes
de resolver el destinatario actual. La admisión del taller precede al bloqueo del
evento; se examinan hasta 20 candidatos y se omiten filas bloqueadas. Se comprueban
las relaciones actuales entre taller, reparación, equipo y cliente, taller activo
abierto y reparación `COMPLETADO`. El intento aumenta una vez, con máximo 10 y lease
de 120 s. El reloj autoritativo es PostgreSQL, después de cualquier espera de lock.
Un commit cuyo resultado es desconocido impide SMTP aunque la fila haya persistido.

El puerto requiere un permiso sin bypass: se consulta antes de resolver el sender
y después de construir MIME, inmediatamente antes de enviar. Cada consulta vuelve
a validar estado, token, lease, relaciones, destinatario y código preparados contra
datos actuales. Un permiso falso, una excepción o un commit desconocido no envían.
El destinatario y código sólo viven en memoria; no se agregan a metadata, binds
SQL, logs ni representaciones de objetos. SMTP no conserva transacciones SQL ni
locks del taller o de la reparación. La última lectura no es atómica con cambios
posteriores o con SMTP: no existe garantía de envío exactamente una vez.

| Estado durable | Interpretación del worker |
| --- | --- |
| `PENDIENTE` | Captura disponible que aún no comenzó un intento. |
| `SIN_EMAIL` | Falta el email actual; no se envía ni se reencola automáticamente. |
| `EN_CURSO` | Intento con lease; otro worker no lo vuelve a enviar. |
| `ACEPTADO` | SMTP aceptó y el ACK SQL se confirmó con token y lease vigentes; no acredita entrega al buzón. |
| `FALLO_PREVIO` | Fallo conocido anterior a SMTP: disponibilidad con backoff, sin repetir en la misma llamada. |
| `INCIERTO` | Envío ambiguo o lease vencida; nunca se reenvía automáticamente. |

El backoff comienza en 30 s y duplica por intento hasta 1 h. Al llegar a 10 intentos
la fila deja de ser elegible; no se inventa un éxito ni se resetea el contador.
La recuperación transforma hasta 20 leases vencidas por llamada en `INCIERTO` y
limpia el token, sin restaurar `PENDIENTE`. El ACK bloquea primero la fila y después
comprueba tiempo PostgreSQL fresco y token; no sobrescribe leases reemplazadas.
Si el ACK falla después de SMTP, no hay resend ni ACK compensatorio: puede haberse
confirmado o quedar en curso hasta su recuperación conservadora.

Las pruebas de esta unidad usan PostgreSQL descartable, commits físicos con fallas
inyectadas y transportes/MIME simulados. No arrancan el backend protegido ni usan
SMTP real. La API de estado y reintento se documenta en la sección siguiente;
el scheduler opt-in se documenta después de la API. La UI y la verificación
coordinada del recorrido desplegado siguen pendientes. Activar flags, proveedor
o envíos reales requiere una autorización independiente.

## Estado y reintento seguro de reparación — API local

La superficie autenticada usa los permisos existentes del titular (`ADMIN`) y
empleado (`USER`), la cuenta verificada y el taller operativo actual:

- `GET /api/reparaciones/{id}/notificacion-email` consulta sin modificar eventos,
  recuperar leases ni enviar correo.
- `POST /api/reparaciones/{id}/notificacion-email/reintentos` exige un cuerpo de
  **cero bytes** y ninguna query. No permite indicar destinatario, contenido ni
  enlace; solo puede volver a dejar pendiente el evento existente.

Ambas respuestas exitosas contienen únicamente `estado` y `reintentable`, con
`Cache-Control: no-store, private`. Una reparación ausente o de otro taller devuelve
el mismo error 404. La autorización del servidor es la única fuente para habilitar
un reintento; consultar el estado nunca autoriza un envío por sí mismo.

El estado persistido se conserva incluso con las barreras de envío deshabilitadas,
con una reparación ya entregada o con relaciones actuales incoherentes. En esos
casos `reintentable` es falso. Solo si no existe un evento se deriva
`DESHABILITADO` cuando las barreras están deshabilitadas, o `NO_EVENTO` cuando están
habilitadas. No se reconstruyen eventos históricos. `ACEPTADO` sigue significando
aceptación SMTP, no recepción en la casilla del cliente.

Se admite reencolar un `SIN_EMAIL` con email actual válido, o un `FALLO_PREVIO`
vencido, siempre bajo el límite de diez intentos y con relaciones coherentes de
reparación, equipo, cliente y taller. Se preservan contador y disponibilidad;
no se acorta el backoff. Repetir la solicitud es un no-op seguro una vez pendiente.
No se reencolan `EN_CURSO`, `ACEPTADO` ni `INCIERTO`, aun cuando un lease haya
vencido. Un resultado ambiguo exige evaluación, no un reenvío automático.

La transacción READ_COMMITTED comienza antes de la admisión del taller. El POST
admite primero el taller, bloquea reparación y evento en ese orden, y vuelve a
consultar estado, relaciones, email y reloj de PostgreSQL después de los bloqueos.
Un rollback conserva el evento anterior. El endpoint no invoca al worker ni al
transporte: la validación del email es local y los datos del cliente no forman
parte de la respuesta, de los metadatos durables ni de los logs de esta unidad.

La verificación local usa PostgreSQL/Flyway, JWT y filtros reales, con transporte
mock y planificadores desactivados. No acredita SMTP real, entrega en casillas,
Railway/Vercel ni el recorrido desplegado. Las opciones de envío conservan sus
valores predeterminados deshabilitados. El scheduler opt-in se documenta a
continuación; la interfaz y la validación coordinada de publicación siguen
siendo unidades separadas.

## Planificador opt-in de reparación completada — E2-G

El planificador invoca `worker.runNext()` una vez por ejecución. Por defecto está
deshabilitado: `ordenfix.reparaciones.email.scheduler-enabled=false`. Registrarlo
requiere habilitar también captura, delivery y `mail.enabled`, con cuarentena
ausente o exactamente `false`. Otros valores, incluido `FALSE`, o problemas de
resolución impiden registrarlo. Sin estas barreras no se resuelve la demora ni
se requieren el worker o el transporte para este componente.

`ordenfix.reparaciones.email.scheduler-delay-ms=30000` controla tanto la demora
inicial como la pausa después de finalizar cada ejecución. Se admite un entero
positivo en milisegundos; cero, negativos, valores inválidos o no resolubles
impiden el arranque cuando el planificador está habilitado, con un error fijo
sin valor original ni causa. La configuración se valida una vez al construir
el componente; no se ofrece recarga dinámica de estas opciones.

Se utiliza el planificador global existente, sin pool, cola, transacción ni
ejecución asíncrona adicionales. La tarea síncrona de demora fija no se solapa
consigo misma. Otros procesos pueden trabajar simultáneamente y siguen sujetos
a los claims, leases y permisos durables existentes. La pausa comienza al
terminar el intento: no establece un plazo máximo de notificación ni acredita
aceptación SMTP o entrega al buzón.

Una excepción `RuntimeException` interrumpe solamente esa ejecución y produce una
advertencia constante, sin excepción, causa ni datos del evento o del proveedor.
La siguiente ejecución normal puede continuar; no hay bucle, lote ni reintento
inmediato. El planificador no reinterpreta resultados, compensa ACK inciertos,
restaura eventos ni modifica las reglas de disponibilidad del worker. No captura
`Error`; el envoltorio de Spring sí maneja `Throwable`, por lo que esta unidad no
garantiza propagación de errores fatales fuera del framework.

Las pruebas usan un planificador Spring local y worker simulado, con latches
acotados para observar ticks, continuidad y ausencia de solapamiento. Los tests
de persistencia usan PostgreSQL descartable y transporte simulado. No prueban
SMTP real, recepción en casillas ni el recorrido desplegado. Los flags públicos
siguen apagados; activar proveedor, correo real o despliegue requiere autorización
independiente. La interfaz y la verificación coordinada de publicación permanecen
pendientes.

## Migración HTTPS: cliente compartido (H1)

`ResendEmailClient` prepara y valida el mensaje sin acceder a la red; el adaptador
de negocio debe consumir su permiso después de preparar y antes de enviar. El
cliente utiliza un único POST a `https://api.resend.com/emails`, con Bearer auth,
texto/HTML UTF-8, sin redirecciones ni reintentos. La respuesta se limita a 16 KiB
y el plazo total, incluida la lectura del cuerpo, es de 10 segundos como máximo.
Una respuesta sin un identificador válido o cualquier resultado ambiguo conserva
`UNCERTAIN`; la aceptación del proveedor no demuestra entrega al buzón. Las pruebas
usan exclusivamente HTTP local o un transporte simulado. Esta primera unidad aún
no conecta los adaptadores de cuentas, reparaciones ni cierre; no habilita correo
ni cambia la configuración o el despliegue actuales.

## Migración HTTPS: cuentas (H2)

El envío de verificación y recuperación de contraseña ahora usa
`ResendEmailSender` y el cliente HTTPS compartido. `API_KEY_RESEND` configura
esa integración directamente: `MAIL_PASSWORD` ya no afecta los correos de cuenta.
`MAIL_ENABLED` sigue apagado por defecto; el remitente y las plantillas no cambian.
La preparación ocurre antes de consumir el permiso, y una respuesta ambigua no
provoca reintentos ni cambios de token. Los adaptadores de reparaciones y cierre
todavía conservan SMTP hasta sus respectivas unidades; esta etapa no retira su
configuración ni habilita envíos, acceso al proveedor o despliegues reales.

## Migración HTTPS: reparación completada (H3)

`ResendRepairReadyEmailTransport` utiliza el cliente HTTPS compartido para los
avisos de reparación completada, sin alterar las plantillas ni el enlace de
seguimiento. Conserva la autorización antes de preparar y nuevamente después de
reservar la admisión; solo consume el permiso después de validar el mensaje y
confirmar que no hay una transacción del llamador activa. Los flags y la
cuarentena mantienen sus valores y controles existentes. Una respuesta ambigua
permanece `UNCERTAIN` y no provoca un reenvío automático. Las pruebas físicas
usan PostgreSQL local y transporte simulado; no acreditan entrega a una casilla.
Los avisos de cierre aún conservan SMTP hasta H4; no se habilitan envíos ni se
modifica la configuración desplegada en esta etapa.

## Migración HTTPS: cierre y restauración (H4)

`ClosureResendNotificationAdapter` usa el cliente HTTPS compartido para los
avisos de cierre y restauración, incluidos los cierres históricos válidos.
Conserva las plantillas, los flags y la identidad de la operación. Después de
reservar la admisión vuelve a consultar al titular, el evento y su lease antes
de consumir el permiso; el envío ocurre fuera de las transacciones de base de
datos. Un resultado ambiguo permanece `UNCERTAIN`, sin reenvío automático ni
confirmación SQL fabricada. `API_KEY_RESEND` configura el proveedor; aceptar el
mensaje no acredita recepción en una casilla. La prueba de transporte usa HTTP
solo en loopback y credenciales sintéticas, sin un endpoint configurable en
producción. La limpieza de configuración SMTP y la validación final quedan para
H5; esta etapa no habilita correo ni modifica el despliegue.

## Migración HTTPS: configuración (H5)

Las propiedades públicas ya no configuran `spring.mail.*` ni crean un sender SMTP.
Se conservan la clave directa `API_KEY_RESEND`, `MAIL_FROM`, `APP_PUBLIC_URL`, los
límites 80/60 y todas las barreras apagadas por defecto. La dependencia de mail se
retiene para validación local `InternetAddress`, no como un transporte alternativo.
Las pruebas de configuración no siguen imports privados ni usan claves reales.
Activar el proveedor, desplegar y comprobar entrega en una casilla son pasos
separados; esta limpieza no los ejecuta ni los acredita.

## Avisos del plan al dueño del taller

`SUBSCRIPTION_EMAILS_ENABLED=false` por defecto (`ordenfix.suscripciones.email.enabled`).
Sólo actúa con el flag, `MAIL_ENABLED=true` y sin cuarentena de recuperación; si falta
alguno no se captura, no se recorre ni se envía nada.

Cada aviso es una fila de `suscripcion_email_eventos`, creada en la misma transacción que
cambia la suscripción y única por taller, tipo y clave. No guarda destinatario ni cuerpo.
Sólo se avisan hechos de los últimos 7 días, así que volver a conciliar facturas viejas no
envía nada, y encender el flag no anuncia la historia.

| Tipo | Cuándo |
| --- | --- |
| `PRO_ACTIVADO` / `PAGO_RECIBIDO` / `PRO_RECUPERADO` | Cobro aprobado: el primero, uno posterior sin problemas, o uno después de un rechazo o de haber perdido PRO. |
| `COBRO_RECHAZADO` | Un cobro vigente pasa a rechazado (uno por factura). |
| `RENOVACION_CANCELADA` | Primera confirmación de la baja con el mes pago en curso. |
| `PRO_POR_TERMINAR` / `PRO_TERMINADO` / `PRUEBA_POR_TERMINAR` | Recorrido al arrancar y todos los días a las 10:00 (`app.business-zone`). |

El envío usa un worker bajo demanda, sin consultas periódicas: corre al confirmar una
captura, al vencer un reintento o un lease, y una vez después de arrancar. Antes de enviar
se vuelve a comprobar que el aviso siga siendo cierto; si no, queda `DESCARTADO`.

| Estado | Significado |
| --- | --- |
| `ACEPTADO` | El proveedor aceptó el pedido; no acredita entrega en la casilla. |
| `FALLO_PREVIO` | No salió (cooldown, cupo diario, fallo de preparación). Se reintenta con espera de 60 s a 6 h, hasta 10 intentos. |
| `INCIERTO` | Pudo haber salido. No se reenvía. |
| `SIN_EMAIL` | El taller no tiene dueño activo con email (verificado, en el aviso de prueba). |
| `DESCARTADO` | Dejó de ser cierto, o el taller está cerrado o en cierre. |
