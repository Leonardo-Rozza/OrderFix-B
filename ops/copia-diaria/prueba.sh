#!/bin/bash
# The whole way with invented data: copy, encrypt, upload, open and restore; and each failure has to be noticed.
# Needs Docker. Leaves nothing behind.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; repo="$(cd "$here/../.." && pwd)"
id="copia-prueba-$$"; work="$(mktemp -d)"; mkdir "$work/s3"; chmod 777 "$work/s3"
trap 'docker rm -f "$id-db" "$id-s3" >/dev/null 2>&1 || true; docker network rm "$id" >/dev/null 2>&1 || true; rm -rf "$work"' EXIT
fail() { echo "FALLA: $1" >&2; exit 1; }
ok() { echo "ok  $1"; }

docker build -q -t ordenfix-copia-diaria "$here" >/dev/null
docker run --rm ordenfix-copia-diaria age-keygen > "$work/clave.txt" 2>/dev/null
public="$(sed -n 's/^# public key: //p' "$work/clave.txt")"
docker network create "$id" >/dev/null
docker run -d --name "$id-db" --network "$id" -e POSTGRES_PASSWORD=prueba -v "$repo/src/main/resources/db/migration:/migraciones:ro" postgres:18.7 >/dev/null
docker run -d --name "$id-s3" --network "$id" -v "$here/prueba:/codigo:ro" -v "$work/s3:/datos" node:24-slim node /codigo/s3.mjs /datos >/dev/null
export PGPASSWORD=prueba
for _ in $(seq 60); do docker exec -e PGPASSWORD "$id-db" psql -h 127.0.0.1 -U postgres -qAtc 'select 1' >/dev/null 2>&1 && break; sleep 0.5; done
sql() { docker exec -i -e PGPASSWORD "$id-db" psql -h 127.0.0.1 -U postgres -v ON_ERROR_STOP=1 -qAt "$@"; }
# The real schema, applied in order by hand: Flyway is not needed to try a copy.
{
  echo 'CREATE TABLE flyway_schema_history(installed_rank int primary key, version varchar(50), success boolean not null);'
  for file in $(ls "$repo/src/main/resources/db/migration" | sort -t V -k2 -n); do
    v="${file%%__*}"; v="${v#V}"
    if grep -qi 'CONCURRENTLY' "$repo/src/main/resources/db/migration/$file"; then open=""; close=""; else open="BEGIN;"; close="COMMIT;"; fi
    printf '%s\n\\i /migraciones/%s\n%s\nRESET ALL;\n' "$open" "$file" "$close"
    echo "INSERT INTO flyway_schema_history VALUES($v,'$v',true);"
  done
} | sql >/dev/null 2>"$work/error" || { tail -5 "$work/error" >&2; fail "el esquema"; }

copy() { docker run --rm --network "$id" -e PGHOST="$id-db" -e PGUSER=postgres -e PGPASSWORD=prueba -e PGDATABASE=postgres -e COPIA_CLAVE_PUBLICA="$public" \
  -e R2_ENDPOINT="http://$id-s3:9000" -e R2_BUCKET=copias -e R2_ACCESS_KEY_ID=x -e R2_SECRET_ACCESS_KEY=secreto-inventado \
  -e SENTRY_CRONS="http://$id-s3:9000/avisos" "$@" ordenfix-copia-diaria > "$work/salida" 2>&1; }
files() { find "$work/s3" -name '*.age' | wc -l | tr -d ' '; }

copy && fail "una base sin talleres no puede contar como copia"
[ "$(files)" = 0 ] || fail "subió una copia vacía"; ok "sin talleres no sube nada y falla"

sql -c "INSERT INTO talleres(nombre,activo) VALUES('Ñandú \"Reparaciones\"; DROP',true),('Otro',true)" \
    -c "INSERT INTO clientes(nombre,apellido,telefono,taller_id) SELECT 'Cliente 🙂 '||n,'O''Higgins','11'||n,1 FROM generate_series(1,500) n"
copy || { cat "$work/salida" >&2; fail "la copia"; }
[ "$(files)" = 1 ] || fail "no llegó el archivo"; ok "copia subida"
file="$(find "$work/s3" -name '*.age')"
head -c 21 "$file" | grep -q '^age-encryption.org/v1' || fail "no está cifrada"
if grep -aq 'Reparaciones\|PGDMP' "$file"; then fail "se lee algo sin la clave"; fi; ok "sin la clave no se lee nada"
if grep -q 'secreto-inventado\|prueba' "$work/salida"; then fail "la salida muestra un secreto"; fi; ok "la salida no muestra claves"

"$here/probar-copia.sh" "$file" "$work/clave.txt" > "$work/restaurada" 2>&1 || { cat "$work/restaurada" >&2; fail "restaurar"; }
grep -Eq '\| +2 \| +0 \| +500 \|' "$work/restaurada" || { cat "$work/restaurada" >&2; fail "faltan datos"; }; ok "restaurada con sus 2 talleres y 500 clientes"
docker run --rm ordenfix-copia-diaria age-keygen > "$work/otra.txt" 2>/dev/null
if "$here/probar-copia.sh" "$file" "$work/otra.txt" >/dev/null 2>&1; then fail "se abrió con otra clave"; fi; ok "con otra clave no se abre"
head -c "$(( $(wc -c < "$file") / 2 ))" "$file" > "$work/cortada.age"
if "$here/probar-copia.sh" "$work/cortada.age" "$work/clave.txt" >/dev/null 2>&1; then fail "aceptó una copia cortada"; fi; ok "una copia cortada se rechaza"

touch "$work/s3/RECHAZAR"; copy && fail "subida rechazada sin error"; rm "$work/s3/RECHAZAR"
grep -q 'COPIA_FALLO paso=subir' "$work/salida" || fail "no dice en qué paso falló"; ok "si no se puede subir, falla y dice dónde"
copy -e PGPASSWORD=mala && fail "contraseña mala sin error"; ok "si no entra a la base, falla"
copy -e COPIA_CLAVE_PUBLICA= && fail "sin clave pública sin error"; ok "sin una variable, no empieza"
[ "$(grep -c '"status":"error"' "$work/s3/avisos")" = 3 ] && [ "$(grep -c '"status":"ok"' "$work/s3/avisos")" = 1 ] || { cat "$work/s3/avisos"; fail "avisos"; }
ok "avisa cada resultado"
copy -e SENTRY_CRONS=http://no-existe.invalid/ || fail "un aviso caído frenó la copia"; ok "si el aviso no anda, la copia se hace igual"
echo "Todo bien."
