# La API detrás de Cloudflare

Hoy la web pasa por Cloudflare, pero el navegador llama directo a Railway. Con este cambio los pedidos van a
`https://api.orden-fix.com.ar`, pasan por Cloudflare y el servidor rechaza a quien quiera saltearlo. Documentación leída el 2026-12-27.
Las claves las carga siempre el titular: nunca por chat, en capturas ni en el repositorio.

## Cómo funciona

1. Cloudflare agrega a cada pedido una clave secreta en el encabezado `X-OrdenFix-Edge`.
2. Si la clave coincide con `EDGE_SHARED_SECRET`, el servidor cree la IP del visitante que informa Cloudflare y responde con
   `X-Edge-Verified: true`.
3. Con `EDGE_REQUIRED=true`, un pedido sin la clave recibe 403. Queda libre solo `/actuator/health`, que Railway consulta por dentro.

Los rangos de IP de Cloudflare no alcanzan: [cualquier cliente de Cloudflare sale por ellos](https://developers.cloudflare.com/fundamentals/reference/http-headers/).

## Pasos

Hasta el paso 6 nadie nota nada: la web sigue usando la dirección de Railway.

1. **Publicar el servidor** con este código. Sin las variables nuevas no cambia nada.
2. **Dominio en Railway:** servicio del backend → *Settings → Networking → Custom Domain* → `api.orden-fix.com.ar`, con el mismo puerto que
   la dirección actual. Railway muestra [un CNAME y un TXT](https://docs.railway.com/networking/domains/working-with-domains).
3. **DNS en Cloudflare:** crear los dos registros tal como los muestra Railway. El CNAME en **DNS only** (nube gris) hasta que Railway muestre
   el dominio activo. Así emite su certificado sin obstáculos.
4. **Reglas en Cloudflare**, antes de prender la nube:
   - *Rules → Overview → Create rule → Configuration Rule*: hostname igual a `api.orden-fix.com.ar`, SSL en **Full**. Railway aclara que Full
     (Strict) no funciona bien, y Flexible provoca redirecciones sin fin.
   - *Rules → Overview → Create rule → Request Header Transform Rule*: mismo hostname, **Set static**, encabezado `X-OrdenFix-Edge` y la clave.
     La clave se genera con `openssl rand -hex 32` y se carga igual en Railway como `EDGE_SHARED_SECRET`.
5. **Prender la nube naranja** del CNAME `api` y comprobar (abajo).
6. **Cambiar la web:** `VITE_API_BASE_URL=https://api.orden-fix.com.ar` en las variables de compilación de Cloudflare y volver a compilar.
   Entrar con contraseña y con Google, y guardar una foto.
7. **Cerrar la puerta directa:** `EDGE_REQUIRED=true` en Railway. **Recién cuando Vercel esté apagado** (desde el 2026-12-30): la copia de
   Vercel todavía llama a la dirección de Railway y dejaría de andar.
8. En Mercado Pago, la dirección de los avisos es `https://api.orden-fix.com.ar/api/pagos/webhook`.

## Comprobación

```bash
curl -sI https://api.orden-fix.com.ar/actuator/health
```

Tiene que responder 200, con `server: cloudflare` y `x-edge-verified: true`. Si falta el segundo, la clave no coincide o la regla no se aplica.

Después del paso 7, la dirección de Railway responde 200 en `/actuator/health` y 403 en el resto:

```bash
curl -s -o /dev/null -w '%{http_code}\n' https://orderfix-b-production.up.railway.app/api/legales/documentos
```

## Cuidados

- **Bot Fight Mode apagado.** [No se puede exceptuar una ruta](https://developers.cloudflare.com/bots/get-started/bot-fight-mode/) y frenaría los avisos
  de Mercado Pago.
- Cloudflare corta un pedido a los [125 segundos](https://developers.cloudflare.com/fundamentals/reference/connection-limits/) sin respuesta.
- Para cambiar la clave: `EDGE_REQUIRED=false`, cambiarla en los dos lados, comprobar y volver a `true`.

## Volver atrás

1. `EDGE_REQUIRED=false` en Railway, si estaba en `true`.
2. `VITE_API_BASE_URL` con la dirección de Railway y volver a compilar la web.

No borrar la dirección de Railway: es la vuelta atrás.
