# Operación de fotos privadas

Conserva las actas de verificación de septiembre de 2026 y las instrucciones de operación vigentes. La compatibilidad actual se actualiza a V40; las pruebas históricas no acreditan por sí solas el despliegue actual.

## Compatibilidad actual

V35 incorpora constancias durables de eliminación. V36 agrega categorías de equipos
sin modificar los catálogos ni permisos de fotos; el preflight admite ambas versiones
explícitas y sus checksums. V37 agrega el borrado operativo y su desvinculación acotada de fotos ya eliminadas.
V38 incorpora la supresión de perfil, V39 amplía el catálogo de equipos y V40 agrega la identidad de operación de los cobros.
El backend completo actual se migra hasta V40; no se reescriben las migraciones anteriores.
El consumidor de fotos requiere como mínimo V35 y contempla los perfiles acreditados de V35–V40, con sus verificaciones exactas de esquema e historial.

## Estado de validación

La compatibilidad local V40 y sus límites de verificación se registran en el [cierre de reintentos de cobros](../../odd/tasks/charge-retry-recovery.md). Esto no demuestra que Railway ejecute ese artefacto ni que el rol y la configuración del entorno desplegado estén acreditados. Continúan pendientes las comprobaciones del despliegue, el recorrido integrado actual y las decisiones operativas de retención/backups/CDN descritas abajo.

## Activación y configuración

`photos.private.enabled=false` es el estado predeterminado. No construye el servicio, el pool ni el adapter de R2; los endpoints privados devuelven 503 `FOTOS_PRIVADAS_NO_DISPONIBLES`. Apagarlo también detiene su limpieza y hace inaccesibles por esta API los archivos privados existentes, sin borrarlos. El almacenamiento y las credenciales se configuran sólo en el backend; el navegador envía bytes autenticados al backend.

Desde V45 el servicio usa el `DataSource` principal de la aplicación: no hay pool ni rol propios, ni
claves de cifrado, ni dependencia del módulo de consentimiento. Claves necesarias para activar:

```properties
photos.private.enabled=true
photos.private.r2.account-id=<id-de-cuenta>
photos.private.r2.bucket=<bucket-privado>
photos.private.r2.access-key-id=<access-key-id>
photos.private.r2.secret-access-key=<secret-access-key>
# Opcional (default P1825D, mayor a 15 minutos)
photos.private.retention=<duracion-ISO-8601>
```

La atestación ("Confirmo que el cliente autorizó registrar fotos de su equipo.") se envía como
`atestacion.confirmada=true` junto con un `Idempotency-Key` UUID y se guarda en la fila de la foto
(`atestacion_confirmada_en`, actor en `user_id`). La reutilización de una clave con otro contenido
responde 409 `IDEMPOTENCY_KEY_REUTILIZADA`; sin confirmación responde 422 `ATESTACION_REQUERIDA`.

### Variables de Railway para activar

En el servicio del backend:

| Variable | Valor |
|----------|-------|
| `PHOTOS_PRIVATE_ENABLED` | `true` (exacto, en minúsculas) |
| `R2_ACCOUNT_ID` | ID de la cuenta de Cloudflare (32 caracteres hexadecimales) |
| `R2_BUCKET` | nombre del bucket |
| `R2_ACCESS_KEY_ID` | Access Key ID del token |
| `R2_SECRET_ACCESS_KEY` | Secret Access Key del token |
| `PHOTOS_PRIVATE_RETENTION` | opcional; duración ISO-8601, default `P1825D` |

Los valores van sin comillas. `PHOTOS_PRIVATE_ENABLED` resuelve a `photos.private.enabled` por el
enlace relajado de Spring (cubierto por `PrivatePhotoConfigurationTest`). Con el flag activo y alguna
credencial vacía, la aplicación no arranca.

### Alta en Cloudflare

1. R2 → crear un bucket con almacenamiento estándar. No activar el acceso público (`r2.dev`) ni
   conectarle un dominio: las fotos salen sólo por el backend. No agregar CORS ni reglas de ciclo de vida.
2. R2 → tokens de API → crear un token con permiso **Object Read & Write**, limitado a ese bucket.
   El secreto se muestra una sola vez; va directo a las variables de Railway.
3. Cargar las variables, publicar y hacer el recorrido real: sacar, ver y eliminar una foto.

El adapter usa el endpoint general `https://<cuenta>.r2.cloudflarestorage.com`. Un bucket creado con
jurisdicción (UE, FedRAMP) usa otro endpoint y no funciona con esta configuración.

### Cómo guarda y borra

- Cada carga usa `If-None-Match: *`: R2 rechaza de forma atómica pisar una clave existente. Un reintento
  recupera la foto ya guardada, y la finalización vuelve a leerla y compara su SHA-256.
- R2 no versiona objetos. Cada carga guarda como metadata una identidad aleatoria y su fecha
  (`x-amz-meta-asset`, `x-amz-meta-uploaded`), que son `asset_id` y `asset_version` en la base. Un objeto
  sin esa metadata se rechaza.
- Una foto sólo se considera ausente si R2 responde `NoSuchKey`. Un bucket inexistente, un permiso
  denegado o una caída son errores y conservan el trabajo pendiente.
- El borrado comprueba la identidad, elimina y confirma la ausencia con otra consulta. R2 no ofrece
  borrado condicional; las claves son aleatorias y no se reutilizan.

### Verificación

Local, 2026-12-22: recorrido completo desde la app contra un doble de R2 que valida la firma por su
cuenta: carga, lectura, borrado, servicio caído y respuesta perdida después de guardar. **R2 real todavía
no se probó**; queda para cuando existan el bucket y el token.

Las actas de septiembre de 2026 en `docs/plans/` corresponden al adapter anterior de Cloudinary, retirado
antes de activar fotos en producción. No acreditan este almacenamiento.

El indicador admite `true` o `false` exactos. La URL debe ser PostgreSQL TCP, sin fragmento; sus únicos parámetros admitidos son `sslmode`, `sslrootcert`, `sslcert`, `sslkey` y `sslpassword`. Usuario/contraseña no van en la URL. No hay fallback a credenciales de aplicación. Cada keyring contiene entre una y ocho versiones positivas, con claves distintas de 32 bytes; HMAC y AES tampoco pueden coincidir entre sí. Mantener las versiones históricas necesarias según la política de rotación legal existente. Usar fuentes de propiedades enumerables con los nombres canónicos anteriores; no asumir que cualquier alias de variable de entorno será descubierto como entrada del keyring.

`photos.private.retention` debe representar segundos enteros, superar 15 minutos y no superar 315.360.000 segundos. Se guarda el vencimiento por intención al crearla; cambiar la configuración no recalcula filas existentes.

El pool privado tiene como máximo dos conexiones y no es el DataSource de JPA. Las transacciones SQL propias son `REQUIRES_NEW`/`READ_COMMITTED`; las operaciones del proveedor ocurren entre transacciones. Estos límites no constituyen una garantía de latencia total HTTP.

## Esquema y roles de base

Desde V45 las fotos usan el rol y el `DataSource` principales de la aplicación; no existe un rol dedicado
ni un inventario de privilegios propio. El esquema debe ser `public` y el guard de inserción de V30/V45
exige transacción `READ COMMITTED` (función `legal_exigir_read_committed`, que V47 conserva por eso). V33
coordina las operaciones con el estado de cierre del taller. Las migraciones históricas no se editan.
La acreditación del despliegue real (rol, backups, CDN) sigue pendiente.

## Retención, reintentos y borrado

Una intención vence 15 minutos después de crearse; admite sólo JPEG/PNG de hasta 8.000.000 bytes, con dimensiones/hash/contenido decodificado comprobados. Hay un máximo de 100 intenciones no eliminadas por reparación. El objeto recibe una identidad aleatoria persistida antes de contactar al proveedor. Un ACK perdido puede dejar el objeto real presente; se reutilizan la misma intención, clave y manifiesto para recuperarlo, sin sustituirlos por una carga nueva.

La limpieza corre a demanda, sin sondeo periódico, para que un servicio inactivo pueda suspenderse (misma planificación compartida con el ZIP de exportación). Hace un pase 60 segundos después de arrancar, que recupera lo que un reinicio o una suspensión dejó pendiente, y después planifica un solo pase para el próximo momento que surge de los datos: vencimiento de una intención, fin de un lease o fin de la retención (con un segundo de margen, reloj de la base). Sin filas pendientes no planifica nada. Crear una intención planifica un pase a los 15 minutos; un borrado que falla después de confirmar su objetivo, a los 60 segundos. Con el servicio suspendido no se ejecuta nada: el trabajo vencido se procesa en el siguiente arranque.

Cada pase selecciona como máximo diez filas vencidas, fallidas, expiradas o pendientes de limpieza, y omite leases todavía vigentes. Un cursor en memoria por instancia recorre el orden `(confirmado_en,id)` y avanza también ante fallos; cuando no quedan candidatos posteriores vuelve al comienzo. Mientras queden candidatos por delante, o la vuelta haya limpiado algo, el siguiente pase llega en 5 segundos. Una vuelta completa sin limpiar nada espera 60 segundos y duplica la espera en cada vuelta igual, hasta 6 horas; cualquier limpieza la reinicia y la espera nunca demora una fila que vence antes. Cada pase procesa una sola página; el regreso puede hacer una segunda consulta limitada. Reiniciar la instancia reinicia el cursor y las esperas sin alterar las filas ni sus controles transaccionales. Los leases de upload/finalización vencen a los dos minutos. También se elimina el archivo asociado al alcanzar `retener_hasta`. El borrado lógico terminal conserva la intención y su vínculo de evidencia legal. Limpia la identidad del asset en la foto, pero V35 la conserva en el objetivo de eliminación cuando pudo acreditarse. No purga el ledger legal.

DELETE y cleanup confirman un objetivo durable antes de cualquier borrado remoto.
Si se descubre un objeto cuya identidad no se había guardado, se acreditan clave,
MIME, bytes y SHA y se confirma esa identidad antes del DELETE. Se reutiliza el mismo
asset en reintentos; el proveedor se invoca fuera de las transacciones SQL.

Un 204 significa finalización local (o replay de una foto ya eliminada). El registro
V35 distingue `IDENTIDAD_ELIMINADA`, con identidad conocida y ausencia confirmada por
el adaptador, de `AUSENCIA_OBSERVADA_SIN_IDENTIDAD`, que sólo observa una clave ausente
sin afirmar que nunca hubo una carga. Esta última no acredita borrado integral y
requiere revisión ante cargas inciertas/tardías. `PENDIENTE` conserva el objetivo
para reintentar después de un error remoto o de confirmación SQL. El resultado y
ELIMINADA se confirman juntos; un replay terminal no cambia fechas ni evidencia.
Las fotos históricas ELIMINADA no reciben constancias retrospectivas. El inventario
de cierre separa confirmadas, ausencias, pendientes y fotos sin recibo; tampoco
certifica backups, CDN, fotos legacy o eliminación de todo el taller.

Un fallo conserva `LIMPIEZA_PENDIENTE` y el objetivo con su identidad para reintentar. El borrado de la reparación se bloquea mientras haya objetos pendientes y devuelve 409 `FOTOS_PRIVADAS_PENDIENTES`, indicando que primero deben eliminarse sus fotos.

El proceso actual no expone una operación HTTP administrativa de limpieza ni métricas de la cola; captura los fallos del pase sin registrar diagnósticos del proveedor. No promete borrado en el segundo exacto de vencimiento. Los fallos permanentes conservan su identidad y vuelven a intentarse en vueltas posteriores del cursor, con la espera creciente descrita arriba; no bloquean el avance hacia candidatos posteriores. No borrar filas/identidades manualmente para ocultar un fallo remoto.

Un taller restringido deja de admitir nuevas intenciones, lectura y finalización de
fotos. La limpieza conserva su ejecución y los límites de los guards anteriores.
Si una carga estaba en curso al cerrar, la clave persistida y el lease permiten
recuperar el objeto después; un rechazo de finalización no demuestra borrado remoto.
B no inicia una eliminación general de fotos por el mero estado de cierre.

## Legacy y acreditación pendiente

Decisión del titular del proyecto, 2026-09-12: las cuentas y datos históricos
existentes son de prueba y pueden descartarse. Se preparará una limpieza del
conjunto identificado en lugar de una migración legacy: base/cuentas y objetos
concretos del proveedor, preservando esquemas y migraciones congelados. Todavía
no se ejecutó esa limpieza. Borrar cuentas o referencias de base no demuestra
borrado remoto, y esta decisión no fija la retención de futuros datos de clientes.


Con el flag activo, crear/actualizar una reparación no puede introducir URLs legacy nuevas, duplicarlas ni cambiarles el momento. Se preserva la lectura de URLs ya existentes y su eliminación de la lista; no hay migración automática ni privatización/borrado remoto de esos objetos históricos. Con el flag apagado, permanece el comportamiento legacy anterior: el flag no es una medida para cerrar las referencias antiguas en el proveedor.

El laboratorio de navegador conserva PostgreSQL y HTTP reales con almacenamiento local por defecto; los tests predeterminados del adapter usan un servidor controlado. Queda hacer el recorrido en el entorno desplegado, con R2 y su configuración reales: acceso por taller, lectura sólo vía backend, denegación anónima, borrado y reintento. La ruta de seguimiento anónimo y el resumen digital no deben recibir URLs ni IDs del proveedor. La ausencia del objeto en R2 no acredita la destrucción de copias internas del proveedor. No activar MP ni transporte de email para acreditar este flujo.


### Compatibilidad con borrado operativo V37

V37 conserva las guardas V30/V35 y agrega una excepción limitada a la FK opcional
`reparacion_id` de una foto ELIMINADA con recibo IDENTIDAD_ELIMINADA. Sólo procede en
el lote de borrado autorizado del cierre, con identidad y objetivos comprobados.
La intención, `reparacion_original_id`, atestación y recibo se conservan; no se
convierten en evidencia de eliminación de la cuenta o de respaldos remotos.
El rol de fotos no recibe acceso a las tablas/función de borrado operativo. Los
nuevos guards se ejecutan mediante triggers con su propietario, y se acreditan
con huellas V37 separadas de los contratos anteriores.

## Señal de fallo inesperado del worker

`PRIVATE_PHOTO_CLEANUP_UNEXPECTED_FAILURE` es un WARN estático cuando una excepción inesperada llega al wrapper de la limpieza de fotos privadas. No contiene excepción, identificadores, payload ni MDC. La ejecución conserva sus flags y estado durable; no agrega un reintento inmediato: el siguiente pase se planifica con la espera creciente.

Ante esta señal, revisar la configuración habilitada, la salud del servicio y el estado persistido mediante los procedimientos existentes, sin forzar reintentos ni registrar datos privados. No representa una alerta externa configurada ni acredita el resultado de un trabajo individual. La emisión es best effort: también puede fallar si falla el logging. La ausencia del aviso no demuestra que el worker esté habilitado o sano.
