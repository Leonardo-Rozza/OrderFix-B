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

`photos.private.enabled=false` es el estado predeterminado. No construye el servicio, el pool ni el adapter Cloudinary; los endpoints privados devuelven 503 `FOTOS_PRIVADAS_NO_DISPONIBLES`. Apagarlo también detiene su tarea de limpieza y hace inaccesibles por esta API los archivos privados existentes, sin borrarlos. El almacenamiento y las credenciales se configuran sólo en el backend; el navegador envía bytes autenticados al backend.

Las siguientes claves deben estar presentes antes de activar. Los marcadores no son valores utilizables:

```properties
photos.private.enabled=true
photos.private.jdbc-url=jdbc:postgresql://<host>:5432/<database>?sslmode=verify-full&sslrootcert=<ruta-certificado>
photos.private.username=<rol-privado-de-fotos>
photos.private.password=<secreto-del-rol>
photos.private.retention=<duracion-ISO-8601-aprobada>
photos.private.cloudinary.cloud-name=<cloud-name>
photos.private.cloudinary.api-key=<api-key-servidor>
photos.private.cloudinary.api-secret=<api-secret-servidor>
ordenfix.legal.idempotency.keyring.<version>=<base64-canonico-de-32-bytes>
ordenfix.legal.idempotency.active-write-version=<version>
ordenfix.legal.account-metadata.keyring.<version>=<otro-base64-canonico-de-32-bytes>
ordenfix.legal.account-metadata.active-write-version=<version>
ordenfix.legal.account-metadata.retention=<duracion-ISO-8601-aprobada>
```

### Credenciales del entorno y comprobación de septiembre

`application.properties` vincula `CLOUD_NAME`, `API_KEY` y `API_SECRET` con las tres
propiedades `photos.private.cloudinary.*`. Los valores predeterminados son vacíos:
el almacenamiento deshabilitado no necesita credenciales y la activación exige que
sean válidas. Definir sólo propiedades llamadas `API_KEY=${API_KEY}` no configura
el adapter, porque éste lee los nombres canónicos de fotos privadas.

Para configurar los valores se pueden usar variables de entorno o un archivo
externo importado mediante `SPRING_CONFIG_IMPORT`, como indica el README. Un archivo
`application-secret.properties` ignorado por Git no se carga por su mera presencia;
también está excluido del JAR. Para despliegue, usar secretos del servidor. Evitar
colocar archivos con credenciales en los recursos que se empaquetan. Esta corrección
no cambia perfiles ni importa automáticamente otros secretos locales.

La comprobación de las credenciales añadidas por el titular del proyecto devolvió
HTTP 200 y `status=ok` en `GET /ping` de Cloudinary el 2026-09-12, usando el cliente
HTTPS del sistema. No se registraron valores, cabeceras de autenticación ni cuerpo
completo de respuesta. El primer intento con Python falló en la conexión y no se
considera una validación. No se subió, leyó ni eliminó ningún asset.

Esta prueba acredita autenticación de Admin API y conectividad; no acredita por sí
sola permisos efectivos de carga/borrado, privacidad de archivos, configuración de
backups ni el recorrido completo de fotos. El flag privado y los demás requisitos
de esta página conservan su estado; no se activa el servicio con sólo estas claves.

Verificación local adicional: `PrivatePhotoStorageConfigurationTest`, 9 pruebas
aprobadas con Java 21, sin fallos ni omisiones. Se comprobó que el diff versionado
no contiene ninguno de los tres valores reales y que el archivo secreto sigue
ignorado. No se modificó dicho archivo ni se copiaron sus secretos; se conserva
la carga explícita por entorno/importación. Commit sin push.

Referencia: [Cloudinary Admin API, ping](https://cloudinary.com/documentation/admin_api#ping).

### Verificación real con imágenes sintéticas — 2026-09-12

Después del ping se ejecutó `CloudinaryPrivatePhotoStorageLiveE2E` con el adapter
productivo y la misma cuenta: **2 casos aprobados (PNG/JPEG)**. Ambos comprobaron
carga autenticada, lectura de bytes originales, HTTP 401 anónimo al original y al
intento de transformación, y borrado confirmado con lectura posterior `MISSING`.
Los dos assets sintéticos quedaron eliminados; no se tocaron objetos históricos.

La prueba exige `ORDENFIX_CLOUDINARY_LIVE_CHECK=synthetic-only` y la ruta privada
`ORDENFIX_CLOUDINARY_CREDENTIALS_FILE`. Corre en un contexto que sólo construye el
almacenamiento: no inicia la app, DB, schedulers, email ni MP y no cambia sus flags.
Su nombre `*E2E` la excluye de las suites predeterminadas; debe seleccionarse
explícitamente. El [acta de almacenamiento real](../plans/2026-09-12-cloudinary-almacenamiento-real-implementation.md)
registra comandos, resultado, limpieza y límites para repetirla deliberadamente.

Esto acredita el adapter con esa cuenta, no el recorrido desplegado ni la política
de backups/CDN. El intento de transformación denegado no prueba una variante
preexistente; el adapter no crea derivados. Continúan los requisitos operativos que
siguen y la acreditación completa en staging.

### Recorrido completo local con Cloudinary — 2026-09-19

`PrivatePhotoBrowserE2E` ahora admite el modo explícito
`ORDENFIX_PHOTOS_BROWSER_CLOUDINARY=synthetic-only`, con
`ORDENFIX_CLOUDINARY_CREDENTIALS_FILE` apuntando al archivo privado. El runner frontend
`npm run test:e2e:photos-real` conserva almacenamiento local por defecto. Con las dos
variables, el mismo recorrido usa el adapter productivo y Cloudinary real; PostgreSQL
16, usuarios y roles siguen siendo de laboratorio. No importa la configuración completa.

**Cuatro casos aprobados** (escritorio/320 px × equipo nuevo/existente) acreditaron
consentimiento, carga única, recuperación de una respuesta perdida inducida, finalización,
lectura por titular/empleado, aislamiento entre talleres y borrado real. Los probes al
original y al intento de transformación respondieron 401 anónimo, con asset presente.
Las cuatro imágenes sintéticas quedaron eliminadas, sin limpieza pendiente.

El decorador de ensayo limita claves a cuatro filas de esta base y verifica ausencia
previa, bytes/identidad y limpieza exacta; no borra históricos ni prefijos. Mantiene un
journal fuera del directorio efímero de JUnit para fallos inciertos. El modo local y 17
pruebas de guardas también aprobaron. Email y MP permanecen apagados. La limpieza
programada de fotos sólo opera sobre la base descartable.

El [acta del recorrido completo](../plans/2026-09-19-fotos-cloudinary-browser-design.md)
registra comandos, resultados, limpieza y límites. Esto acredita la integración local
con el proveedor, no el rol/configuración del despliegue ni retención/backups/CDN.

El indicador admite `true` o `false` exactos. La URL debe ser PostgreSQL TCP, sin fragmento; sus únicos parámetros admitidos son `sslmode`, `sslrootcert`, `sslcert`, `sslkey` y `sslpassword`. Usuario/contraseña no van en la URL. No hay fallback a credenciales de aplicación. Cada keyring contiene entre una y ocho versiones positivas, con claves distintas de 32 bytes; HMAC y AES tampoco pueden coincidir entre sí. Mantener las versiones históricas necesarias según la política de rotación legal existente. Usar fuentes de propiedades enumerables con los nombres canónicos anteriores; no asumir que cualquier alias de variable de entorno será descubierto como entrada del keyring.

`photos.private.retention` debe representar segundos enteros, superar 15 minutos y no superar 315.360.000 segundos. Se guarda el vencimiento por intención al crearla; cambiar la configuración no recalcula filas existentes. La retención AES de metadata legal es independiente. `ordenfix.legal.idempotency.result-ttl` es opcional: predeterminado `PT25H`, mínimo 24 horas; no es el plazo de retención del archivo ni el vencimiento de la intención.

El pool privado tiene como máximo dos conexiones y no es el DataSource de JPA. Las transacciones SQL propias son `REQUIRES_NEW`/`READ_COMMITTED`; las operaciones del proveedor ocurren entre transacciones. Estos límites no constituyen una garantía de latencia total HTTP.

## Esquema, publicación y rol

El consumidor de fotos admite únicamente el esquema `public`; su configuración no admite `currentSchema`. La acreditación histórica de V29 en otros esquemas se conserva por separado y no acredita fotos V30 allí. Para el backend completo actual, aplicar las migraciones hasta V40 con la identidad de migraciones; no editar las migraciones históricas. V33 coordina las operaciones con el estado de cierre del taller, V34 agrega confirmaciones y efectos internos y V35 conserva objetivos y resultados de eliminación de fotos. El servicio de fotos exige la capacidad de constancias introducida por V35, acreditada sobre los perfiles compatibles V35–V40; los demás consumidores mantienen los contratos históricos que les corresponden. Debe existir una publicación legal vigente y coherente para `USO_CONTINUADO` y `ATESTACION_FOTOS`, con las audiencias de ADMIN y USER. La declaración FOTOS requerida se vuelve a confirmar por cada intención, sin duplicar los actos legales; cada nueva operación conserva su propio resultado idempotente y vínculo contextual sobre la persistencia legal existente.

El consumidor usa el inventario de `LegalAcceptancePrivilegeVerifier` más su extensión de fotos. Es un rol dedicado `LOGIN NOINHERIT NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS`, sin pertenencias ni propiedad de base/esquema/objetos. Necesita el inventario nominal legal previo y, adicionalmente:

- `SELECT(cierre_estado)` sobre `public.talleres`, además de las columnas nominales legales existentes. V33 lo requiere para comprobar admisión; no conceder SELECT de tabla ni lectura de `cierre_referencia`.
- `SELECT, INSERT` sobre `public.reparacion_fotos_privadas`, `public.reparacion_foto_atestaciones` y `public.reparacion_foto_eliminaciones`.
- `UPDATE(asset_id,asset_version,identificada_en,resultado,observada_en,confirmada_en)` sobre `public.reparacion_foto_eliminaciones`.
- `SELECT(id,taller_id), UPDATE(id)` sobre `public.reparaciones`, para acreditar pertenencia y tomar el lock.
- `UPDATE(estado,asset_id,asset_version,lease_id,lease_hasta,asociada_en)` sobre `public.reparacion_fotos_privadas`.
- `EXECUTE` sobre `foto_privada_insert_guard_v30()`, `foto_atestacion_insert_guard_v30()`, `foto_privada_completa_v30()` y `foto_privada_update_guard_v30()`.

No conceder DELETE/TRUNCATE sobre ninguna de esas tres tablas, UPDATE de los vínculos/manifestaciones, ni EXECUTE sobre `foto_privada_conservar_objetos_v30()`, `foto_eliminacion_guard_v35()`, `foto_eliminada_recibo_guard_v35()` o `foto_eliminacion_completa_v35()`. Este último guard se ejecuta por el trigger referencial con privilegios de su propietario; su definición exacta, search_path fijo y propietario de migraciones/tablas se acreditan. No exige conceder lectura de fotos a los consumidores históricos para borrar una reparación sin objetos pendientes. El rechazo general de funciones SECURITY DEFINER ejecutables permanece activo. Los guards V33/V34/V35 se ejecutan por trigger con su propietario; el rol de fotos no recibe EXECUTE sobre ellos ni acceso a las tres tablas de confirmaciones, operaciones y efectos de cierre. El verificador acredita ese delta y rechaza grants adicionales.

La provisión automatizada disponible hoy es **de laboratorio**: `LegalPrivatePhotoOperationsIT.prepare` compone el fixture de aceptación, publicación canónica y grants adicionales en un PostgreSQL efímero. Ese fixture revoca privilegios PUBLIC y exige un prefijo de base; **no es un instalador para bases compartidas**. La provisión de staging debe inventariar primero sus consumidores y acreditar las ACL efectivas con el verificador, sin trasladar esas revocaciones globales indiscriminadamente. El servicio verifica esquema/privilegios al ejecutar operaciones; construir el bean/pool no demuestra que ese preflight haya pasado.

## Retención, reintentos y borrado

Una intención vence 15 minutos después de crearse; admite sólo JPEG/PNG de hasta 8.000.000 bytes, con dimensiones/hash/contenido decodificado comprobados. Hay un máximo de 100 intenciones no eliminadas por reparación. El objeto recibe una identidad aleatoria persistida antes de contactar al proveedor. Un ACK perdido puede dejar el objeto real presente; se reutilizan la misma intención, clave y manifiesto para recuperarlo, sin sustituirlos por una carga nueva.

La aplicación tiene `@EnableScheduling`; con el flag activo, la tarea espera 60 segundos al arrancar y otros 60 después de terminar cada pase. Cada pase selecciona como máximo diez filas vencidas, fallidas, expiradas o pendientes de limpieza, y omite leases todavía vigentes. Un cursor en memoria por instancia recorre el orden `(confirmado_en,id)` y avanza también ante fallos; cuando no quedan candidatos posteriores vuelve al comienzo. Cada pase procesa una sola página; el regreso puede hacer una segunda consulta limitada. Reiniciar la instancia reinicia el cursor sin alterar las filas ni sus controles transaccionales. Los leases de upload/finalización vencen a los dos minutos. También se elimina el archivo asociado al alcanzar `retener_hasta`. El borrado lógico terminal conserva la intención y su vínculo de evidencia legal. Limpia la identidad del asset en la foto, pero V35 la conserva en el objetivo de eliminación cuando pudo acreditarse. No purga el ledger legal.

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

El proceso actual no expone una operación HTTP administrativa de limpieza ni métricas de la cola; captura los fallos del pase sin registrar diagnósticos del proveedor. No promete borrado en el segundo exacto de vencimiento. Los fallos permanentes conservan su identidad y vuelven a intentarse en la siguiente vuelta del cursor; no bloquean el avance hacia candidatos posteriores. No borrar filas/identidades manualmente para ocultar un fallo remoto.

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

El laboratorio de navegador conserva PostgreSQL y HTTP reales con almacenamiento local por defecto; los tests predeterminados del adapter usan un servidor controlado. Además del ensayo separado del 2026-09-12, la corrida opt-in del 2026-09-19 acreditó navegador → HTTP → PostgreSQL → Cloudinary real según la sección anterior. Queda repetir ese recorrido en staging con su rol/configuración reales: acceso por taller, lectura sólo vía backend, denegación anónima, borrado y reintento. La ruta de seguimiento anónimo y el resumen digital no deben recibir URLs ni IDs del proveedor. La ausencia del asset en Admin API no acredita destrucción de todas las copias de backup ni invalidación de cachés CDN. No activar MP ni transporte de email para acreditar este flujo.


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

`PRIVATE_PHOTO_CLEANUP_UNEXPECTED_FAILURE` es un WARN estático cuando una excepción inesperada llega al wrapper de la limpieza de fotos privadas. No contiene excepción, identificadores, payload ni MDC. La ejecución conserva sus flags, cadencia y estado durable; no agrega un reintento inmediato.

Ante esta señal, revisar la configuración habilitada, la salud del servicio y el estado persistido mediante los procedimientos existentes, sin forzar reintentos ni registrar datos privados. No representa una alerta externa configurada ni acredita el resultado de un trabajo individual. La emisión es best effort: también puede fallar si falla el logging. La ausencia del aviso no demuestra que el worker esté habilitado o sano.
