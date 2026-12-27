# Runbook de salida — Mercado Pago Suscripciones

Fecha inicial: 2026-08-20. Revisión de preparación: 2026-09-12. Revisión de precios y bajas: 2026-12-25 (V70).
Integración: suscripción sin plan asociado (`preapproval`) + facturas autorizadas + conciliación
disparada por eventos `payment`.

## Estado seguro por defecto

- En producción, mantener `MP_ENABLED=false` hasta completar las puertas de salida.
- El ensayo con cuentas de prueba usa una instancia y base dedicadas. Ver el
  [plan MP-A–MP-C](../plans/2026-09-12-mercadopago-pruebas-y-cortes.md); no encender MP
  sobre la base local habitual: también reactiva reintentos y conciliación históricos.
- El checkout también inicia apagado: `MP_CHECKOUT_ENABLED=false` es el default seguro.
- Para detener altas sin perder eventos ni conciliación, mantener `MP_ENABLED=true` y usar `MP_CHECKOUT_ENABLED=false`.
- Nunca copiar tokens o secretos al repositorio, JAR, imagen, logs, tickets o capturas.

## Configuración obligatoria

| Variable | Regla |
|---|---|
| `MP_ENABLED` | `true` solo en sandbox aprobado y luego producción |
| `MP_CHECKOUT_ENABLED` | corte independiente de nuevas altas; default `false` |
| `MP_ACCESS_TOKEN` | secreto del ambiente correcto |
| `MP_WEBHOOK_SECRET` | secreto de Webhooks de la aplicación correcta |
| `MP_COLLECTOR_ID` | User ID esperado del vendedor |
| `MP_APPLICATION_ID` | Application ID esperado |
| `MP_AMOUNT` | precio habitual de las altas nuevas; hoy `24900`. No modifica las suscripciones existentes |
| `MP_FOUNDER_AMOUNT` | precio de fundador, menor que `MP_AMOUNT`; default `14900` |
| `MP_FOUNDER_MONTHS` | meses pagados a ese precio, de 1 a 24; default `6` |
| `MP_FOUNDER_QUOTA` | cantidad de talleres; default `20`. `0` deja de ofrecerlo a talleres nuevos |
| `MP_CURRENCY` | hoy `ARS` |
| `MP_BACK_URL` | URL HTTPS del frontend del ambiente |
| `MP_CONNECT_TIMEOUT` / `MP_READ_TIMEOUT` | defaults `3s` / `8s` |
| `MP_WEBHOOK_TOLERANCE` | default `5m` |
| `MP_WEBHOOK_MAX_ATTEMPTS` | default `11`: tres reintentos en los primeros segundos y el resto cada `MP_WEBHOOK_RETRY_DELAY` |
| `MP_RECONCILIATION_DELAY` | default `6h` |
| `MP_RECONCILIATION_BATCH_SIZE` | default `100` |
| `MP_RECONCILIATION_PAUSE` | default `1s` entre suscripciones; ante un 429 el ciclo termina y el siguiente empieza por las que faltaron |

El sitio público muestra los mismos importes desde `src/config/precioPublico.ts` del frontend, sin consultar al API. Si
cambian `MP_AMOUNT` o `MP_FOUNDER_*`, actualizar ese archivo en la misma salida. Al activar los cobros, pasar
`CONTRATACION_ABIERTA` a `true`; al completarse los lugares de fundador, pasar `OFERTA_FUNDADOR_VIGENTE` a `false`.

El arranque falla de forma segura si MP está activo y faltan credenciales, IDs de cuenta, importe o timeouts válidos.

## Panel de Mercado Pago

1. Usar aplicación y cuentas de prueba separadas; verificar propietario/collector y
   Application ID. El prefijo del token no acredita que la cuenta sea de prueba.
2. Verificar el mecanismo de notificación disponible para esa aplicación y producto
   antes de configurar `https://<backend-prueba>/api/pagos/webhook`.
3. Acreditar recepción de `subscription_preapproval`, `subscription_authorized_payment`
   y `payment`; no basta con que los tópicos aparezcan seleccionados.
4. Guardar la clave secreta de esa aplicación en el gestor de secretos del ambiente.
5. Confirmar que el proxy conserva `x-signature`, `x-request-id`, query `data.id` y el cuerpo sin reescribirlos.
6. Si se activa confianza en `X-Forwarded-For`, el proxy debe eliminar el header aportado por el cliente y establecer uno propio.

**Incertidumbre a resolver en MP-B:** la guía oficial de Webhooks consultada el
2026-09-12 advierte que la configuración mediante Tus integraciones no está disponible
para Suscripciones y remite a configurar durante la creación de un pago. La misma guía
lista los tópicos de suscripción y la validación por firma. El request actual de
preapproval pendiente no envía `notification_url`. Este diagnóstico documental no
prueba un fallo de la integración: hay que verificar la opción efectiva de la aplicación
y un evento real antes de acreditar este punto. No agregar campos por suposición ni
aceptar IPN o quitar HMAC para superar la prueba.

El API puede correr en `http://localhost` para pruebas sin MP. Para sandbox, el retorno del frontend y
el webhook del backend deben exponerse mediante URLs HTTPS públicas (túnel o staging); el proveedor no
puede acceder a direcciones `localhost`. Iniciar sesión y checkout desde el mismo origen
HTTPS configurado en `MP_BACK_URL`, con ruta `/suscripcion/resultado`, para conservar
la sesión al volver. Verificar recarga directa de esa ruta y CORS del API. Si se usa
Vite mediante túnel, autorizar sólo su host exacto o usar un proxy configurado.

Referencias oficiales: [notificaciones de suscripciones](https://www.mercadopago.com.ar/developers/es/docs/subscriptions/additional-content/your-integrations/notifications), [validación de firma Webhooks](https://www.mercadopago.com.ar/developers/es/docs/subscriptions/additional-content/your-integrations/notifications/webhooks), [crear preapproval](https://www.mercadopago.com.ar/developers/es/reference/online-payments/subscriptions/create-preapproval/post) y [buscar facturas autorizadas](https://www.mercadopago.com.ar/developers/es/reference/online-payments/subscriptions/authorized-payment-search/get).

## Matriz de sandbox obligatoria

Ejecutar con usuarios y medios de pago de prueba de Mercado Pago. Guardar ID de corrida, timestamps UTC y evidencia sanitizada; nunca secretos ni datos completos de tarjetas.

| Caso | Resultado esperado |
|---|---|
| Alta pendiente | Un solo vínculo local, referencia opaca y URL HTTPS oficial |
| Doble click/concurrencia | Reutiliza checkout o responde conflicto; no crea dos vínculos vigentes |
| Respuesta con vendedor, app, referencia, importe o moneda ajenos | Rechazo sin conceder PRO |
| Firma ausente/alterada/vencida/replay | `401` o deduplicación; sin mutación de estado |
| Preapproval `authorized` | No acredita un pago; PRO exige evidencia estricta vigente del vínculo actual y ausencia de bloqueo por cierre |
| Preapproval `paused` (solo lo pausa el vendedor) | PRO sigue hasta la fecha pagada, sin margen; se puede cancelar desde Plan y volver a activar |
| Preapproval `cancelled` | Confirmación vinculada conserva el PRO ya pagado hasta su vencimiento; no elimina evidencia ni IDs históricos |
| Pago real aprobado | Factura, pago y vínculo vinculados; reembolso explícito cero y `date_approved` válido fijan un mes calendario UTC |
| Primer pago rechazado | factura/auditoría conservada; la prueba o el plan gratis siguen igual |
| Renovación rechazada | factura/auditoría conservada; PRO sigue hasta 3 días después de la fecha pagada |
| Precio de fundador | Los primeros 6 pagos aprobados a $ 14.900; luego la conciliación pide $ 24.900 y el cobro siguiente llega por ese importe |
| Cambio de `MP_AMOUNT` con suscripciones vigentes | Los cobros de quien ya contrató se siguen aceptando a su precio |
| Renovación cancelada que se vuelve a activar | Suscripción nueva con `start_date` en el último día pagado; no cobra al autorizar y los días pagados siguen aunque se abandone, se pause o se cancele |
| Checkout sin pagar y precio nuevo | Se cancela en Mercado Pago y se abre otro con el importe vigente |
| Cierre de cuenta con renovación activa | La renovación queda cancelada en Mercado Pago dentro de los minutos siguientes |
| Reintento posterior aprobado | Misma factura sin duplicado; solo evidencia estricta del vínculo actual puede establecer acceso pagado |
| Evento genérico `payment` | valida el pago remoto y dispara conciliación; nunca confía en el payload del webhook |
| Reembolso total del último cobro | PRO se corta y la renovación se cancela en Mercado Pago; si no confirma, se reintenta con el mismo aviso |
| Reembolso parcial del último cobro | PRO se corta y el evento queda preservado para revisión. **No cancela la renovación** |
| Reembolso de un cobro duplicado (otro cobro vigente a menos de 15 días) | PRO y la renovación siguen con el cobro que queda |
| Contracargo `in_process`/`settled` | entitlement cerrado |
| Contracargo `reimbursed` favorable al vendedor | Solo restaura acceso ya evidenciado y no vencido del vínculo actual, sujeto a los bloqueos de cierre; no crea otro período |
| Evento duplicado | una sola aplicación |
| Estado viejo de la misma factura | no pisa su snapshot más reciente ni reabre PRO |
| Factura vieja actualizada tarde | se audita, pero no supera un ciclo posterior por usar `last_modified` |
| Timeout/error 5xx | Alta/evento conserva idempotencia o inbox; al cancelar, confirmación y vencimiento quedan sin cambios y no se promete cese de cargos |
| Webhook perdido | conciliación recupera preapproval y facturas |
| Cancelación repetida | Confirmación terminal idempotente, sin ampliar el período pagado ni perder auditoría |

## Contrato de cancelación y período pagado

- La solicitud remota usa `status=cancelled`, como la documentación; al leer se
  acepta también `canceled` y localmente se guarda `canceled`. Solo un cuerpo 2xx
  válido, vinculado al preapproval, referencia, vendedor y aplicación esperados,
  confirma la baja. El importe no interviene: una baja nunca se rechaza por precio.
- Mercado Pago responde 400 a cualquier cambio sobre una suscripción ya cancelada.
  Por eso, si la respuesta no confirma la baja, se consulta el preapproval: si figura
  cancelado, la baja queda confirmada; si no, no se modifica el estado local.
- El plazo nace de `date_approved` del pago real aprobado, con reembolso
  explícitamente cero: un mes calendario en UTC, no 30 días. Una aprobación
  del 8 de octubre vence el 8 de noviembre; la fecha de débito programada no
  acredita ni reemplaza la aprobación. Duplicados y cambios de timestamp no
  agregan meses.
- Se captura el vínculo antes de la consulta y se revalida con bloqueo en orden
  suscripción, vínculo y factura. Vínculos históricos o reemplazados son solo
  auditoría; las restricciones del taller impiden recuperar PRO al restaurar.
- Una primera aprobación estricta del mismo vínculo actual y taller abierto
  puede establecer el período después de cancelar la renovación. No borra la
  confirmación terminal ni reactiva la programación de cobros.
- Mientras la renovación no esté cancelada, el acceso dura 3 días más que la
  fecha pagada; un cobro `rejected` no lo quita antes. Cancelada, termina en la
  fecha pagada, igual que en pausa. Reembolsos y contracargos quitan el acceso al
  momento.
- El DTO expone `accesoProHasta` (la fecha pagada), `renovacionCancelada`,
  `cobroRechazado` y `margenHasta`; `funciones` es la
  autoridad de acceso. Al llegar al vencimiento, lecturas, límites y checkout
  resuelven FREE/ACTIVA sin depender del cron ni borrar evidencia duradera.
- Un checkout sin pagar, un primer pago rechazado o una baja antes del primer pago
  no terminan la prueba ni cambian el plan gratis.
- V43 agrega cinco columnas anulables, sin defaults ni backfill. Los registros
  históricos sin aprobación verificable no reciben un período inventado; las
  migraciones V1–V42 y los perfiles anteriores no se reescriben.
- Con Mercado Pago deshabilitado y un ID remoto vinculado, cancelar responde
  502 sin modificar el PRO pagado, su vencimiento ni la confirmación nula.
- Las pruebas locales no acreditan proveedor, sandbox, producción ni cese real
  de cargos. Las puertas de salida, activación y despliegue siguen separadas.

## Precio por suscripción y precio de fundador (V70)

- El precio se guarda en `subscription_provider_links` al preparar el checkout y no
  cambia después: un trigger lo impide. V70 completa los vínculos anteriores con
  24900 ARS, el único precio que existió.
- Un vínculo de fundador guarda `amount`, `regular_amount` y `promo_months`. Ambos
  importes son cobros válidos para ese vínculo, porque Mercado Pago aplica el importe
  nuevo sólo a los cobros que todavía no generó.
- Cada conciliación cuenta los meses pagados al precio de fundador. Al completarse,
  pide el importe habitual con `PUT /preapproval/{id}`, guarda `regular_price_since`
  cuando la respuesta lo confirma y encola el aviso `PRECIO_POR_CAMBIAR` (sale sólo con
  `SUBSCRIPTION_EMAILS_ENABLED`). Si falla, lo repite en la conciliación siguiente. Un
  cobro de más al precio de fundador no quita PRO.
- El cupo cuenta talleres que pagaron ese precio y checkouts abiertos en las últimas
  48 horas. Dos altas simultáneas por el último lugar pueden entrar las dos.
- Quien cancela y vuelve conserva los meses que le quedaban, aunque el cupo esté lleno
  o en `0`. No poner `MP_FOUNDER_MONTHS=0` para apagar la oferta: usar el cupo.
- Subir el precio de suscripciones existentes no está implementado.

Suscripciones que deberían haber pasado al precio habitual y no lo confirmaron:

```sql
SELECT l.id, l.suscripcion_id, l.promo_months, COUNT(*) AS cobros_promocionales
FROM subscription_provider_links l
JOIN subscription_payments p ON p.suscripcion_id = l.suscripcion_id AND p.approved_at IS NOT NULL
JOIN subscription_provider_links pagado ON pagado.id = p.provider_link_id
  AND pagado.promo_months IS NOT NULL AND p.amount = pagado.amount
WHERE l.is_current AND l.promo_months IS NOT NULL AND l.regular_price_since IS NULL
  AND l.cancellation_confirmed_at IS NULL
GROUP BY l.id, l.suscripcion_id, l.promo_months
HAVING COUNT(*) >= l.promo_months;
```

## Cierre de cuenta

Con `MP_ENABLED=true`, una tarea revisa cada 5 minutos las renovaciones pendientes de
los talleres cerrados y las cancela en Mercado Pago. Con MP apagado quedan pendientes:
no apagarlo mientras haya suscripciones vigentes. Un checkout interrumpido antes de
recibir el ID de Mercado Pago queda pendiente de revisión manual; si el taller vuelve,
no puede contratar hasta resolverlo.

Si el titular restaura el taller dentro de los 7 días, conserva PRO hasta la fecha
pagada (y la cortesía, si tenía), sin margen y con la renovación cancelada; puede
volver a activarla desde Plan cuando la cancelación esté confirmada. Si mientras
tanto se le reembolsó el último cobro, vuelve al plan gratis.

## Verificación técnica previa

La preparación MP-A ejecutó 53 pruebas focalizadas con transporte simulado/H2; el
[acta](../plans/2026-09-12-mercadopago-pruebas-y-cortes.md#evidencia-local) conserva
comando y límites. No acredita sandbox ni reemplaza el integral siguiente, reservado
para el cierre coordinado de lanzamiento o un cambio transversal/fallo que lo justifique.

```bash
JAVA_HOME=/ruta/a/jdk-21 ./mvnw clean verify
jar tf target/mvgr-reparaciones-backend-0.0.1-SNAPSHOT.jar \
  | grep application-secret.properties
```

El primer comando debe terminar verde, incluida la prueba PostgreSQL/Testcontainers. El segundo no debe imprimir nada; `verify` también aplica una regla automática sobre el JAR.

## Observabilidad mínima

- Alertar eventos `FAILED` próximos al máximo de intentos.
- Alertar eventos `PROCESSING` recuperados por timeout: el ACK ocurre tras persistir y encolar, no
  después de esperar las consultas remotas.
- Alertar conciliaciones `FAILED` y ausencia prolongada de conciliaciones exitosas.
- Controlar divergencias entre suscripción local, preapproval y facturas autorizadas.
- Medir checkouts iniciados/completados, duplicados, cancelaciones, rechazos, refunds y chargebacks.
- Vigilar respuestas `429` del webhook y su `Retry-After`; ajustar edge/limitador solo con evidencia.
- Los logs deben conservar solo correlación y estado sanitizado; nunca token, secreto, payload completo, email, PIN o patrón.

Consultas operativas sugeridas (sin datos personales):

```sql
SELECT status, COUNT(*) FROM payment_events GROUP BY status;
SELECT last_reconciliation_status, COUNT(*)
FROM subscription_provider_links
WHERE provider = 'MERCADO_PAGO' AND is_current = TRUE
GROUP BY last_reconciliation_status;
```

## Rollback e incidente

1. Configurar `MP_CHECKOUT_ENABLED=false`; mantener `MP_ENABLED=true` para preservar eventos, bajas y conciliación.
2. No borrar filas de `payment_events`, `subscription_provider_links` ni `subscription_payments`.
3. Rotar el token/secret solo mediante el gestor de secretos y reinicio controlado.
4. Conciliar manualmente IDs afectados contra MP.
5. Si hubo cobro erróneo, coordinar reembolso/nota de crédito y comunicación; no corregirlo borrando registros.
6. Documentar causa, ventana, tenants afectados, transiciones y evidencia de reparación.

## Go / no-go

Solo habilitar producción cuando estén verdes:

- suite Java 21 + PostgreSQL + escaneo de secretos;
- matriz sandbox completa;
- HTTPS/proxy/rate limiting/alertas;
- precio y límites consistentes en contrato, UI, backend y despliegue;
- cambio de precio de fundador comprobado en el ciclo de prueba, con el cobro siguiente ya al precio
  habitual (el snapshot de precio/moneda está implementado desde V70);
- `SUBSCRIPTION_EMAILS_ENABLED=true`, para que el aviso de cambio de precio llegue antes del cobro;
- facturación/nota de crédito aprobadas por contador;
- términos, privacidad, DPA, baja y reembolsos aprobados por abogado;
- responsable de guardia y rollback ensayado.

Esta revisión del 2026-09-12 prepara el ensayo; no acredita conexión ni cobros reales.
Revisar nuevamente configuración y documentación del proveedor antes del lanzamiento.
