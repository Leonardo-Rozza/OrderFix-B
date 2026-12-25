# Registros del servidor

Cada evento del servidor es una línea JSON. Sirve para responder, a partir de un código corto, qué falló, en qué
taller, en qué versión y por qué, sin guardar datos de los clientes.

## Buscar una falla por su código

Cuando el servidor falla (500 o más), la web muestra `Código de ayuda: K7QM-2XRP`. Con ese código:

1. Railway → el servicio del backend → **Observability** → **Logs**.
2. Escribir la consulta y presionar Ctrl/Cmd + Enter:

   ```text
   logs{@supportCode="K7QM-2XRP"}
   ```

3. Aparecen todas las líneas de ese pedido. La que trae `cause` dice por qué falló.

El código lo crea siempre el servidor y también viaja en el encabezado `X-Support-Code` de todas las respuestas, incluso
las correctas. Los registros duran lo que permite el plan de Railway (7 días en Hobby, 30 en Pro): conviene buscar el
código el mismo día.

## Otras consultas útiles

| Qué se busca | Consulta |
| --- | --- |
| Errores que necesitan atención | `logs{level=error}` |
| Todo lo que hizo un taller | `logs{@workshopId=12}` |
| Pedidos con falla del servidor en una ruta | `logs{level=warn "/api/ventas"}` |
| Un rechazo puntual | `logs{@errorCode=STOCK_INSUFICIENTE}` |
| Eventos de Mercado Pago sin procesar | `logs{level=error "agotó sus intentos"}` |

## Qué significa cada campo

| Campo | Contenido |
| --- | --- |
| `timestamp` | Momento del evento, en UTC (Argentina es tres horas menos) |
| `level` | `error`: hay que mirarlo. `warn`: algo no salió, pero se reintenta o se respondió bien. `info`: normal |
| `message` | Qué pasó, en una frase |
| `supportCode` | Pedido al que pertenece. Los trabajos programados no tienen |
| `workshopId`, `userId` | Números internos del taller y de la persona. Nunca el nombre ni el email |
| `method`, `route`, `status`, `durationMs` | Resumen con el que cierra cada pedido |
| `errorCode` | Código de un rechazo esperado, como `STOCK_INSUFICIENTE` |
| `cause` | Clases de la falla y lugar del código: `DuplicateKeyException < PSQLException[23505] en ClienteService.crear:88` |
| `stack` | Recorrido completo, solo en fallas inesperadas |
| `version` | Primeros 7 caracteres del commit publicado; `local` fuera de Railway |

En `cause`, la falla original queda a la derecha. El número entre corchetes es el estado de PostgreSQL o la respuesta del
servicio externo (`[401]`: credencial rechazada). Después de `origen:` aparece la falla que un proceso privado ocultó.

## Qué no se guarda

No se registran nombres, teléfonos, emails, PIN, patrones, contraseñas, tokens ni códigos de seguimiento:

- La ruta se anota como patrón (`/api/seguimiento/{codigo}`), nunca la dirección completa.
- El texto original de una excepción se omite, porque puede repetir una fila de un cliente. Solo se conserva en fallas
  que describen el código o el arranque.
- Todo mensaje pasa por `LogRedactor`, que reemplaza lo que tiene forma de email, teléfono, clave o token.

El filtro reconoce formas, no nombres de personas. Al agregar un registro nuevo no se deben incluir textos escritos por
los usuarios (motivos, notas, nombres): se anotan el identificador y qué ocurrió.

## Configuración

No hay variables nuevas para cargar en Railway.

- `LOG_FORMAT=` (vacía) vuelve al texto plano; sirve para leer la consola en desarrollo.
- `LOG_LEVEL=DEBUG` muestra más detalle. No usar en producción.
- `RAILWAY_GIT_COMMIT_SHA` la informa Railway en cada publicación.

## Agregar un registro

- Falla inesperada de un pedido: no hace falta nada, `GlobalExceptionHandler` y `RequestLogFilter` la anotan.
- Falla que se atrapa y se sigue: registrar `FailureCause.of(failure)` en el texto, nunca la excepción.
- Falla que se convierte en "no disponible": `HiddenFailure.note("Qué se estaba haciendo", failure)`.
