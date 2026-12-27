# Activar Sentry y probar Mercado Pago

Paso a paso para hacer juntos. Orden: Sentry, Mercado Pago y, otro día, [ARTEX](prueba-seguridad.md). Documentación leída el
2026-12-26. Las claves las carga siempre el titular: nunca por chat, en capturas ni en el repositorio.

## Qué cubre cada cosa

| Herramienta | Responde a |
| --- | --- |
| Registros (activos) | Qué pasó con este código de ayuda |
| Sentry | Está fallando algo ahora, dónde y a cuántos talleres |
| Prueba de Mercado Pago | Cobra, renueva y da de baja bien |
| ARTEX y las pruebas de aislamiento | Un taller puede ver datos de otro |

Sentry no detecta una fuga de datos: si la aplicación entrega algo de más sin fallar, no hay error que avisar. Tampoco avisa
que el servidor está caído; eso es la comprobación externa de la etapa L3.

## Parte 1: Sentry

El código está preparado en las ramas `feat/sentry-servidor` y `feat/sentry-web`. Sin las variables de abajo no envía nada. Qué
informa y qué no: [registros](registros.md#avisos-de-errores-sentry).

### Cuenta (titular)

1. Crear la cuenta en sentry.io con el plan gratis (*Developer*). Las cuentas nuevas arrancan con 14 días del plan Business y
   después pasan solas al gratis. Si pide una tarjeta, frenar: la documentación no lo aclara.
2. En *Data Storage Location* elegir **EU (Frankfurt)**. [No se puede cambiar después](https://docs.sentry.io/organization/data-storage-location/).
   Se prefiere la Unión Europea por la protección de datos personales; confirmarlo en la revisión legal. Los datos de la cuenta
   y algunos datos de los proyectos pueden guardarse igual en Estados Unidos.
3. Crear dos proyectos con estos nombres exactos: `ordenfix-web` (plataforma React) y `ordenfix-api` (Java o Spring Boot). Saltear las
   instrucciones de instalación que muestra Sentry: ya está hecho.
4. En *Organization Settings → Security & Privacy*, dejar encendido *Data Scrubbing* e impedir que se guarden direcciones IP.
5. Crear un token de organización (*Organization Tokens*) para subir los mapas del código.

### Variables (titular)

Cargarlas **antes de publicar**, así alcanza con una sola publicación. No relanzar una compilación vieja de la web con el DSN
cargado: ese código enviaría el email del usuario.

| Dónde | Variable | Valor |
| --- | --- | --- |
| Cloudflare, variables de compilación | `VITE_SENTRY_DSN` | DSN de `ordenfix-web` (*Client Keys*) |
| Cloudflare, variables de compilación | `SENTRY_ORG` | Nombre corto de la organización, el que aparece en la dirección de Sentry |
| Cloudflare, variables de compilación, como secreto | `SENTRY_AUTH_TOKEN` | El token del paso 5 |
| Railway | `SENTRY_DSN` | DSN de `ordenfix-api` |
| Railway, solo para la prueba | `SENTRY_TEST_FAILURE` | `true` |

El DSN [no es secreto](https://docs.sentry.io/concepts/key-terms/dsn-explainer/), porque solo permite enviar errores. El token sí.

### Comprobación (juntos)

1. Publicar primero el servidor y después la web, con el visto bueno del titular.
2. **Servidor:** al arrancar llega `Prueba de Sentry` al proyecto `ordenfix-api`, con la versión publicada y entorno `production`. Quitar
   `SENTRY_TEST_FAILURE`.
3. **Web:** con la sesión iniciada, abrir la consola del navegador y ejecutar:

   ```js
   setTimeout(() => { throw new Error('Prueba de Sentry') })
   ```

   Llega a `ordenfix-web` con el número de taller y la versión. Un bloqueador de publicidad puede impedir el envío: probar sin él.
4. En los dos avisos revisar que no figuren nombre, teléfono, email ni dirección IP.
5. En la compilación de Cloudflare no tiene que aparecer `No se subieron los mapas a Sentry`. Si aparece, la página se publica igual, pero
   los errores muestran el código comprimido: revisar el token y `SENTRY_ORG`.
6. Confirmar que Sentry avisa por email ante un problema nuevo.

El código de ayuda solo aparece cuando falla un pedido real, por eso no está en estas dos pruebas. Se comprobó en la Mac.

Para apagarlo: borrar `SENTRY_DSN` en Railway y `VITE_SENTRY_DSN` en Cloudflare, y volver a compilar la web.

El plan gratis incluye [5.000 errores por mes, 30 días y un usuario](https://sentry.io/pricing/).

## Parte 2: Mercado Pago

**No toca producción ni usa dinero real.** Corre en la Mac, con una base aparte y una dirección HTTPS temporal, porque Mercado Pago
no puede avisar a `localhost`. Falta instalar el programa del túnel (`cloudflared`), con el visto bueno del titular.

### Cuentas (titular)

El 2026-09-12 se verificó una credencial de una cuenta de prueba argentina: primero mirar qué cuentas ya existen.

1. Entrar a [Tus integraciones](https://www.mercadopago.com.ar/developers/panel/app) con la cuenta propia y abrir **Cuentas de prueba**.
2. Tiene que haber dos, las dos de Argentina: una **Vendedor** y una **Comprador** con saldo ficticio. Crear la que falte.
3. En una ventana de incógnito, entrar con el usuario y la contraseña del **vendedor de prueba**. Si pide un código por email,
   usar el de 6 dígitos que figura junto a la cuenta.
4. Ahí, en Tus integraciones, **Crear aplicación**: `OrdenFix suscripciones prueba`.
5. En esa aplicación abrir **Credenciales de producción**. Es correcto: Mercado Pago
   [no emite credenciales de prueba para suscripciones](https://www.mercadopago.com.ar/developers/es/docs/subscriptions/integration-test)
   y pide las de producción **del vendedor de prueba**. Antes de copiar, comprobar que la sesión sea la de prueba y no la propia.
6. Copiar `ops/mercado-pago-ensayo/claves.ejemplo` como `claves.env` en la misma carpeta (git lo ignora) y cargar ahí el Access Token,
   el número de aplicación y el User ID del vendedor de prueba. No pegarlos en el chat ni en capturas.

### Avisos (juntos)

En la aplicación del vendedor de prueba: **Webhooks → Configurar notificaciones**, con la dirección temporal terminada en
`/api/pagos/webhook`, tanto en modo pruebas como en modo producción. Marcar **Planes y suscripciones** y **Pagos**, guardar y cargar
la clave secreta en el mismo archivo. **Cada modo tiene su propia clave: va la de modo producción**, porque las suscripciones de prueba
usan las credenciales de producción del vendedor. Con la de modo pruebas todos los avisos se rechazan con 401. El evento de pagos figura
como **Pagos (legacy)**.

La documentación se contradice: una página dice que este panel no sirve para suscripciones y otra lo pide. Solo la prueba lo
aclara. Si los avisos no llegan, la conciliación tiene que recuperar el pago igual; eso también se prueba.

### Cómo se levanta

`ops/mercado-pago-ensayo/run.sh` crea una base propia y vacía en Docker, abre el túnel, publica la web y el servidor bajo esa única
dirección y la muestra. La dirección cambia cada vez que se levanta: hay que actualizarla en Webhooks. `--sin-mp` revisa las piezas
sin Mercado Pago ni túnel. En `.local/` quedan los registros; `avisos.log` dice qué avisos llegaron, y crear el archivo
`.local/sin-avisos` los corta para el caso 4. La conciliación corre cada 3 minutos en lugar de cada 6 horas.

### Qué se prueba

El taller inventado lleva como email de contacto el del comprador de prueba. Se paga con las
[tarjetas de prueba](https://www.mercadopago.com.ar/developers/es/docs/your-integrations/test/cards): el nombre del titular decide
el resultado (`APRO` aprueba, `FUND` rechaza por fondos). No está documentado que los rechazos funcionen igual en suscripciones.

1. Abrir el pago y no pagar: el plan no cambia.
2. Primer pago rechazado: conserva la prueba o el plan gratis.
3. Pago aprobado de $ 14.900: queda PRO, con su fecha.
4. Apagar la recepción de avisos: el pago se recupera solo.
5. Pausar: se corta PRO y se puede cancelar.
6. Cancelar: sigue PRO hasta la fecha pagada y no vuelve a cobrar.
7. Cerrar la cuenta con la suscripción activa: la renovación se cancela en Mercado Pago.

**No se ve el mismo día:** la renovación y el paso de $ 14.900 a $ 24.900, porque el cobro es mensual. Para verlos en días haría
falta una frecuencia diaria exclusiva del ensayo; hoy el código la tiene fija en un mes.

La lista completa está en el [runbook de salida](../runbooks/mercadopago-release.md). Al terminar: cancelar las suscripciones de
prueba, cerrar el túnel y borrar el archivo con las claves.
