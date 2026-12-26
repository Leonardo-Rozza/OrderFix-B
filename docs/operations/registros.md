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

## Avisos de errores (Sentry)

Los registros responden cuando alguien pregunta; Sentry avisa solo. Está apagado hasta cargar las variables: pasos en
[activar Sentry](activar-sentry-y-probar-mercado-pago.md).

| | Servidor (`ordenfix-api`) | Web (`ordenfix-web`) |
| --- | --- | --- |
| Qué se avisa | Líneas `error`. De una librería, solo si trae una excepción | Pantallas que se rompen, respuestas 500 o más y un corte de conexión por carga |
| Qué no | `warn`: se reintenta o se respondió bien | Rechazos esperados (4xx) y extensiones del navegador |
| Tope por hora | 5 por falla, 30 en total | 3 por falla, 20 en total, en cada pestaña |
| Quién | Números de taller y de persona | Número de taller |

- **Buscar en los registros:** el aviso trae `supportCode`; con ese código se usa la consulta de arriba.
- **Los topes** cuidan los 5.000 avisos mensuales. Por eso Sentry dice que algo falla, no cuántas veces: eso está en los registros.
- **Datos:** el servidor manda solo los campos elegidos en `FailureReport`, con los mismos filtros que el registro. La web quita del
  aviso búsquedas, emails, teléfonos, clics y consola (`src/lib/sentrySanitize.ts`). El filtro reconoce formas, no nombres de personas.
- **No avisa** si el servidor está caído, si un trabajo programado no corrió ni si se mostró un dato ajeno.

## Configuración

Los registros no necesitan variables en Railway.

- `LOG_FORMAT=` (vacía) vuelve al texto plano; sirve para leer la consola en desarrollo.
- `LOG_LEVEL=DEBUG` muestra más detalle. No usar en producción.
- `SENTRY_DSN` enciende los avisos; `SENTRY_TEST_FAILURE=true` manda una falla de prueba en cada arranque.
- `RAILWAY_GIT_COMMIT_SHA` y `RAILWAY_ENVIRONMENT_NAME` las informa Railway en cada publicación.

## Agregar un registro

- Un `log.error` también llega a Sentry: usarlo solo si alguien tiene que mirarlo.
- Falla inesperada de un pedido: no hace falta nada, `GlobalExceptionHandler` y `RequestLogFilter` la anotan.
- Falla que se atrapa y se sigue: registrar `FailureCause.of(failure)` en el texto, nunca la excepción.
- Falla que se convierte en "no disponible": `HiddenFailure.note("Qué se estaba haciendo", failure)`.
