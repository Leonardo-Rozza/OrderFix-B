# Copia diaria de la base

Todos los días a las 4 de la mañana (hora argentina) un servicio aparte de Railway copia la base, comprueba que la copia
tenga talleres, la cifra y la guarda en Cloudflare R2. Después se apaga. Se guardan los últimos 30 días.

- **La clave:** el servicio solo puede cifrar. Para abrir una copia hace falta la clave privada, que está únicamente en tu
  gestor de contraseñas. **Si se pierde, las copias no se pueden abrir.**
- **Qué no incluye:** las fotos (están en su propio bucket) ni las variables de Railway. Guardá también
  `DEVICE_CREDENTIALS_ENCRYPTION_KEY`: sin ella los PIN y patrones de una copia no se pueden leer.
- **Qué se puede perder:** lo que se cargó desde la última copia, hasta un día.

## Prepararlo (una sola vez)

1. **La clave.** Con Docker abierto, en la carpeta del servidor:

   ```bash
   docker build -t ordenfix-copia-diaria ops/copia-diaria
   ```

   ```bash
   docker run --rm --network none ordenfix-copia-diaria age-keygen
   ```

   Guardá las tres líneas en el gestor de contraseñas. La que empieza con `age1` es la pública y va a Railway. La que
   empieza con `AGE-SECRET-KEY-` es la privada: no va a Railway, ni a un chat, ni a un archivo que quede en la computadora.
2. **El bucket.** Cloudflare → R2 → crear `ordenfix-copias`, sin acceso público. En **Settings**:
   - **Object Lifecycle Rules**: borrar los objetos a los 30 días.
   - **Bucket lock rules**: retener 7 días. Así nadie puede borrar ni pisar las últimas copias, ni con la clave del servicio.
3. **La clave del bucket.** R2 → API tokens → crear una con **Object Read & Write**, solo para `ordenfix-copias`. No usar la
   de las fotos.
4. **El servicio.** Railway → mismo proyecto → nuevo servicio desde el repositorio del servidor. Antes de publicarlo, en
   **Settings**:
   - Root Directory: `/ops/copia-diaria`
   - Watch Paths: `/ops/copia-diaria/**`, para que no se vuelva a armar con cada cambio del servidor
   - Cron Schedule: `0 7 * * *` (Railway usa la hora UTC)
   - Restart Policy: `Never`
   - Sin dominio público
5. **Las variables** de ese servicio:

   | Variable | Valor |
   |---|---|
   | `PGHOST` | `${{Postgres.PGHOST}}` |
   | `PGPORT` | `${{Postgres.PGPORT}}` |
   | `PGUSER` | `${{Postgres.PGUSER}}` |
   | `PGPASSWORD` | `${{Postgres.PGPASSWORD}}` |
   | `PGDATABASE` | `${{Postgres.PGDATABASE}}` |
   | `COPIA_CLAVE_PUBLICA` | la que empieza con `age1` |
   | `R2_ENDPOINT` | `https://<id de la cuenta>.r2.cloudflarestorage.com` |
   | `R2_BUCKET` | `ordenfix-copias` |
   | `R2_ACCESS_KEY_ID` y `R2_SECRET_ACCESS_KEY` | las del paso 3 |
   | `SENTRY_CRONS` (opcional) | la dirección de avisos por HTTP de un monitor de Sentry → Crons |

   `Postgres` es el nombre del servicio de la base: si se llama distinto, cambiarlo.
6. **La primera copia.** Ejecutarlo una vez a mano. En los registros tiene que aparecer `COPIA_LISTA`, y en el bucket, un
   archivo dentro de `diaria/`.

## Comprobar que una copia sirve

Hacerlo con la primera y después cada tres meses. Descargar una copia del bucket, poner la clave privada en un archivo
temporal y correr:

```bash
ops/copia-diaria/probar-copia.sh ~/Downloads/<copia>.dump.age ~/Downloads/clave.txt
```

La restaura en memoria y sin internet, muestra cuántos talleres, clientes y reparaciones tiene, y no deja nada. Al
terminar, borrar los dos archivos: la copia tiene datos reales.

## Si falla

- `COPIA_FALLO paso=…` en los registros dice en qué parte se cortó. Una copia fallida no toca las anteriores.
- Con `SENTRY_CRONS`, Sentry avisa si falla y también si un día la copia no llega.
- Si se actualiza PostgreSQL en Railway, cambiar antes la versión del `Dockerfile`: no se puede copiar una base más nueva.

## Si hay que volver a una copia

Nunca encima de la base actual: se restaura en una base nueva y se compara antes de cambiar. La copia vieja no sabe qué
talleres se dieron de baja ni qué emails salieron después, por eso el servidor no se conecta a ella hasta revisarla. Seguir
[Recuperación de backups](../runbooks/cierre-recuperacion-backup.md).

## Probar los cambios

`ops/copia-diaria/prueba.sh` recorre todo con datos inventados: necesita Docker y no usa ningún servicio real.
