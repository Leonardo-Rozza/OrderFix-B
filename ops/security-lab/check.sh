#!/usr/bin/env bash
# Proves the isolation before a run. Any FAIL means: do not start.
set -uo pipefail
cd "$(dirname "$0")"
ADDR=${LAB_ADDR:-10.77.0.1} failed=0
report() { if [ "$1" = "$2" ]; then echo "ok    $3"; else echo "FAIL  $3"; failed=1; fi; }
# Runs a TCP connection attempt; prints open or closed.
from() { docker compose exec -T "$1" bash -c "timeout 4 bash -c '</dev/tcp/$2/$3' 2>/dev/null && echo open || echo closed"; }
from_tester() { docker run --rm --network ordenfix-check postgres:18.7 bash -c "timeout 4 bash -c '</dev/tcp/$1/$2' 2>/dev/null && echo open || echo closed"; }
address() { docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(docker compose ps -q "$1")"; }

docker network inspect ordenfix-check >/dev/null 2>&1 || docker network create ordenfix-check >/dev/null
report open "$(from api db 5432)" "the copy reaches its database"
report open "$(from_tester "$ADDR" 8080)" "the tester reaches the application at $ADDR:8080"
report open "$(from_tester "$ADDR" 8081)" "the tester reaches the web at $ADDR:8081"
report open "$(from_tester "$ADDR" 8082)" "the tester reaches the simulated services at $ADDR:8082"
report closed "$(from_tester "$ADDR" 22)" "the tester does not reach SSH through that address"
report closed "$(from_tester "$(address db)" 5432)" "the tester does not reach the database"
for service in api providers web; do
  report closed "$(from "$service" 1.1.1.1 443)" "$service cannot open connections to the internet"
  report closed "$(from "$service" 169.254.169.254 80)" "$service cannot read the machine's metadata"
  report closed "$(from "$service" example.com 443)" "$service does not resolve outside names"
done
docker network rm ordenfix-check >/dev/null

env=$(docker compose exec -T api env)
for name in api.mercadopago.com api.resend.com oauth2.googleapis.com openidconnect.googleapis.com \
  "$(grep '^R2_ACCOUNT_ID=' <<<"$env" | cut -d= -f2).r2.cloudflarestorage.com"; do
  report "$(address providers)" "$(docker compose exec -T api getent hosts "$name" | awk '{print $1}')" "$name is the simulated one"
done
report 1 "$(docker compose exec -T api keytool -list -keystore /tls/trust.p12 -storepass ordenfix-lab 2>/dev/null | grep -c trustedCertEntry)" "the application trusts one certificate"
for name in MP_ACCESS_TOKEN MP_WEBHOOK_SECRET API_KEY_RESEND GOOGLE_CLIENT_ID R2_ACCESS_KEY_ID R2_SECRET_ACCESS_KEY; do
  report "$name=lab" "$(grep "^$name=" <<<"$env" | cut -c "1-$((${#name} + 4))")" "$name was made for this copy"
done
report "" "$(grep -E '^(RAILWAY_|SENTRY_|EDGE_|CLOUDINARY_)' <<<"$env" | cut -d= -f1)" "no other keys"
[ "$failed" = 0 ] && echo "Isolation verified" || echo "Do not start the run"
exit "$failed"
