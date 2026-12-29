#!/bin/bash
# Copies the database, checks the copy, encrypts it and leaves it in R2. Runs once and exits: Railway starts it every day.
# It only has the public key, so whoever takes over this service cannot open earlier copies.
set -Eeuo pipefail
umask 077

for name in PGHOST PGUSER PGPASSWORD PGDATABASE COPIA_CLAVE_PUBLICA R2_ENDPOINT R2_BUCKET R2_ACCESS_KEY_ID R2_SECRET_ACCESS_KEY; do
  if [ -z "${!name:-}" ]; then echo "COPIA_FALLO falta la variable $name" >&2; exit 1; fi
done
export PGCONNECT_TIMEOUT="${PGCONNECT_TIMEOUT:-20}"

work="$(mktemp -d)"
step="empezar"
# Sentry warns when a copy fails, and also when the day's copy never arrives. A problem with Sentry never stops a copy.
notify() {
  [ -n "${SENTRY_CRONS:-}" ] || return 0
  curl -fsS -m 10 -o /dev/null -X POST "$SENTRY_CRONS" -H 'Content-Type: application/json' --data-raw \
    "{\"status\":\"$1\",\"monitor_config\":{\"schedule\":{\"type\":\"crontab\",\"value\":\"${COPIA_HORARIO:-0 7 * * *}\"},\"timezone\":\"UTC\",\"checkin_margin\":60,\"max_runtime\":30}}" \
    2>/dev/null || echo "COPIA_AVISO no se pudo avisar a Sentry" >&2
}
finish() {
  local code=$?
  rm -rf "$work"
  if [ "$code" -ne 0 ]; then echo "COPIA_FALLO paso=$step" >&2; notify error; fi
}
trap finish EXIT

step="copiar"
pg_dump --format=custom --no-password --lock-wait-timeout=60000 --file="$work/copia.dump"

step="comprobar"
pg_restore --list "$work/copia.dump" > "$work/indice"
grep -q 'TABLE DATA public flyway_schema_history ' "$work/indice"
# A copy of an emptied database is a valid file and useless: without a single workshop it does not count.
workshops="$(pg_restore --data-only --schema=public --table=talleres --file=- "$work/copia.dump" | awk '/^COPY /{on=1;next} /^\\\.$/{on=0} on{n++} END{print n+0}')"
if [ "$workshops" -eq 0 ]; then echo "La copia no tiene talleres" >&2; exit 1; fi

step="cifrar"
name="ordenfix-$(date -u +%Y-%m-%dT%H%M%SZ).dump.age"
age --encrypt --recipient "$COPIA_CLAVE_PUBLICA" --output "$work/$name" "$work/copia.dump"
rm "$work/copia.dump"

step="subir"
export RCLONE_CONFIG=/dev/null RCLONE_CONFIG_R2_TYPE=s3 RCLONE_CONFIG_R2_PROVIDER="${R2_PROVIDER:-Cloudflare}" RCLONE_CONFIG_R2_REGION=auto \
  RCLONE_CONFIG_R2_ACL=private RCLONE_CONFIG_R2_NO_CHECK_BUCKET=true RCLONE_CONFIG_R2_ENDPOINT="$R2_ENDPOINT" \
  RCLONE_CONFIG_R2_ACCESS_KEY_ID="$R2_ACCESS_KEY_ID" RCLONE_CONFIG_R2_SECRET_ACCESS_KEY="$R2_SECRET_ACCESS_KEY"
# rclone compares size and checksum after uploading.
rclone copyto --retries 3 --timeout 60s "$work/$name" "r2:$R2_BUCKET/diaria/$name"

echo "COPIA_LISTA archivo=diaria/$name bytes=$(stat -c %s "$work/$name")"
notify ok
