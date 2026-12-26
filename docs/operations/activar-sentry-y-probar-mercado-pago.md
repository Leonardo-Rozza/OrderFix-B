# Activar Sentry y probar Mercado Pago

Paso a paso para hacer juntos. Orden: Sentry, Mercado Pago y, otro día, [ARTEX](prueba-seguridad.md). Documentación leída el
2026-12-26. Las claves las carga siempre el titular: nunca por chat, en capturas ni en el repositorio.

## Qué cubre cada cosa

| Herramienta | Responde a |
| --- | --- |
| Registros (activos) | Qué pasó con este código de ayuda |
| Sentry | Está fallando algo ahora, dónde y cuántas veces |
| Prueba de Mercado Pago | Cobra, renueva y da de baja bien |
| ARTEX y las pruebas de aislamiento | Un taller puede ver datos de otro |

Sentry no detecta una fuga de datos: si la aplicación entrega algo de más sin fallar, no hay error que avisar. Tampoco avisa
que el servidor está caído; eso es la comprobación externa de la etapa L3.

## Parte 1: Sentry

**Antes de cargar cualquier dirección (DSN):** el código tiene que estar listo. Hoy la web enviaría el email del usuario; tiene
que enviar solo el número interno.

Titular de la cuenta:

1. Crear la cuenta en sentry.io con el plan gratis (*Developer*). Las cuentas nuevas arrancan con 14 días del plan Business y
   después pasan solas al gratis. Si pide una tarjeta, frenar: la documentación no lo aclara.
2. En *Data Storage Location* elegir **EU (Frankfurt)**. [No se puede cambiar después](https://docs.sentry.io/organization/data-storage-location/).
   Se prefiere la Unión Europea por la protección de datos personales; confirmarlo en la revisión legal. Los datos de la cuenta
   y algunos datos de los proyectos pueden guardarse igual en Estados Unidos.
3. Crear dos proyectos: `ordenfix-web` (React) y `ordenfix-api` (Spring Boot).
4. En *Organization Settings → Security & Privacy*, dejar encendido *Data Scrubbing* e impedir que se guarden direcciones IP.
5. Copiar el DSN de cada proyecto (*Client Keys*) y cargarlo:
   - `VITE_SENTRY_DSN` en las variables de compilación de Cloudflare;
   - `SENTRY_DSN` en Railway.

   [No es secreto](https://docs.sentry.io/concepts/key-terms/dsn-explainer/), porque solo permite enviar errores.
6. El token para subir los mapas del código sí es secreto: va solo en las variables de compilación de Cloudflare.

Después, juntos: publicar, provocar un error a propósito en la web y otro en el servidor, y comprobar que llegan con la pantalla,
la versión y el código de ayuda, sin nombre, teléfono ni email.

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
6. Cargar en el archivo local que se prepare para el ensayo: Access Token, número de aplicación y User ID del vendedor.

### Avisos (juntos)

En la aplicación del vendedor de prueba: **Webhooks → Configurar notificaciones**, con la dirección temporal terminada en
`/api/pagos/webhook`, tanto en modo pruebas como en modo producción. Marcar **Planes y suscripciones** y **Pagos**, guardar y cargar
la clave secreta en el mismo archivo.

La documentación se contradice: una página dice que este panel no sirve para suscripciones y otra lo pide. Solo la prueba lo
aclara. Si los avisos no llegan, la conciliación tiene que recuperar el pago igual; eso también se prueba.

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
