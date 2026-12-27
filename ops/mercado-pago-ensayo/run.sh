#!/bin/bash
# Mercado Pago trial with test accounts: own empty database, HTTPS tunnel, no production value. Ctrl+C stops everything.
#   run.sh             full trial; needs claves.env and cloudflared
# JAR and WEB point to a copy when the caller cannot run from the repository folder.
#   run.sh --sin-mp    checks the pieces without Mercado Pago or tunnel, on http://localhost:5180
set -euo pipefail
cd "$(dirname "$0")"
JAR=${JAR:-$PWD/../../target/mvgr-reparaciones-backend-0.0.1-SNAPSHOT.jar}; WEB=${WEB:-$PWD/../../../mvgr-reparaciones-frontend}; DB=ordenfix-mp-ensayo; PORT=5180; API=8090
MP=true; [ "${1:-}" = --sin-mp ] && MP=false
mkdir -p .local; chmod 700 .local
[ -f .local/base.env ] || (umask 077; {
  echo "DB_PASSWORD=$(openssl rand -hex 16)"
  echo "JWT_SECRET=$(openssl rand -hex 32)"
  echo "ADMIN_PASSWORD=$(openssl rand -hex 12)"
  echo "DEVICE_CREDENTIALS_ENCRYPTION_KEY=$(openssl rand -base64 32)"
} > .local/base.env)
set -a; . .local/base.env
if $MP; then
  [ -f claves.env ] || { echo "Falta claves.env (copiar claves.ejemplo)"; exit 1; }
  . ./claves.env
  for v in MP_ACCESS_TOKEN MP_APPLICATION_ID MP_COLLECTOR_ID MP_WEBHOOK_SECRET; do
    [ -n "${!v:-}" ] || { echo "Falta completar $v en claves.env"; [ $v = MP_WEBHOOK_SECRET ] || exit 1; MP_WEBHOOK_SECRET=pendiente-$(openssl rand -hex 16); }
  done
  command -v cloudflared >/dev/null || { echo "Falta cloudflared"; exit 1; }
fi
set +a
PIDS=(); JAVA=; trap 'kill ${JAVA:-} ${PIDS[@]+"${PIDS[@]}"} 2>/dev/null; docker stop $DB >/dev/null 2>&1 || true' EXIT

docker inspect $DB >/dev/null 2>&1 || docker create --name $DB -p 127.0.0.1:55470:5432 \
  -e POSTGRES_USER=ordenfix -e POSTGRES_DB=ordenfix_mp -e POSTGRES_PASSWORD="$DB_PASSWORD" postgres:18.7 >/dev/null
docker start $DB >/dev/null
until docker exec $DB pg_isready -q -h 127.0.0.1 -U ordenfix -d ordenfix_mp; do sleep 1; done

URL=http://localhost:$PORT
if $MP; then
  cloudflared tunnel --no-autoupdate --url $URL > .local/tunel.log 2>&1 & PIDS+=($!)
  for _ in $(seq 60); do URL=$(grep -oE 'https://[a-z0-9-]+\.trycloudflare\.com' .local/tunel.log | head -1 || true); [ -n "$URL" ] && break; sleep 1; done
  [ -n "$URL" ] || { echo "El túnel no abrió: ver .local/tunel.log"; exit 1; }
fi
echo "$URL" > .local/direccion

(cd "$WEB" && VITE_API_BASE_URL="${URL/http:/https:}" VITE_SENTRY_DSN= npx vite build --outDir "$OLDPWD/.local/dist" --emptyOutDir) > .local/web.log 2>&1
node server.mjs .local/dist $PORT $API .local & PIDS+=($!)

cp "$JAR" .local/app.jar
export DB_URL=jdbc:postgresql://127.0.0.1:55470/ordenfix_mp DB_USERNAME=ordenfix JWT_ISSUER=ordenfix-mp-ensayo SERVER_PORT=$API
export SERVER_ADDRESS=127.0.0.1 ADMIN_USER=Ensayo ADMIN_EMAIL=ensayo@ordenfix.test APP_PUBLIC_URL=$URL CORS_ORIGINS=$URL
export TRUSTED_PROXY_CIDRS=127.0.0.1/32 MAIL_ENABLED=false PHOTOS_PRIVATE_ENABLED=false SENTRY_DSN=
export MP_ENABLED=$MP MP_CHECKOUT_ENABLED=$MP MP_BACK_URL=$URL/suscripcion/resultado
# Short waits: production reconciles every 6 hours and here case 4 has to be seen the same day.
export MP_WEBHOOK_RETRY_DELAY=1m MP_RECONCILIATION_INITIAL_DELAY=1m MP_RECONCILIATION_DELAY=3m
while :; do
  "$(/usr/libexec/java_home -v 21)/bin/java" -jar .local/app.jar >> .local/api.log 2>&1 & JAVA=$!; echo $JAVA > .local/api.pid
  until curl -sf http://127.0.0.1:$API/actuator/health >/dev/null; do kill -0 $JAVA 2>/dev/null || { echo "El servidor no arrancó: ver .local/api.log"; exit 1; }; sleep 1; done
  echo "Listo: $URL"
  $MP && echo "Avisos de Mercado Pago: $URL/api/pagos/webhook"
  wait $JAVA || true
  # Restart with new keys and the same tunnel address: touch .local/reiniciar && kill $(cat .local/api.pid)
  [ -f .local/reiniciar ] || break
  rm .local/reiniciar
  if $MP; then set -a; . ./claves.env; set +a; fi
done
