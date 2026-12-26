#!/usr/bin/env bash
# Proves the isolation before a run. Any FAIL means: do not start.
set -uo pipefail
cd "$(dirname "$0")"
ADDR=${LAB_ADDR:-10.77.0.1} PORT=${LAB_PORT:-8080} failed=0
unset LAB_ADDR  # compose reads it too, and here it may be a name
report() { if [ "$1" = "$2" ]; then echo "ok    $3"; else echo "FAIL  $3"; failed=1; fi; }
# Runs a TCP connection attempt; prints open or closed.
from_copy() { docker compose exec -T api bash -c "timeout 4 bash -c '</dev/tcp/$1/$2' 2>/dev/null && echo open || echo closed"; }
from_tester() { docker run --rm --network ordenfix-check postgres:18.7 bash -c "timeout 4 bash -c '</dev/tcp/$1/$2' 2>/dev/null && echo open || echo closed"; }

DB_ADDR=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(docker compose ps -q db)")
docker network inspect ordenfix-check >/dev/null 2>&1 || docker network create ordenfix-check >/dev/null
report open "$(from_copy db 5432)" "the copy reaches its database"
report open "$(from_tester "$ADDR" "$PORT")" "the tester reaches the application at $ADDR:$PORT"
report closed "$(from_tester "$ADDR" 22)" "the tester does not reach SSH through that address"
report closed "$(from_tester "$DB_ADDR" 5432)" "the tester does not reach the database"
report closed "$(from_copy 1.1.1.1 443)" "the copy cannot open connections to the internet"
report closed "$(from_copy 169.254.169.254 80)" "the copy cannot read the provider's metadata"
report closed "$(from_copy api.mercadopago.com 443)" "the copy does not resolve outside names"
docker network rm ordenfix-check >/dev/null

env=$(docker compose exec -T api env)
report api "$(grep -o "^JWT_ISSUER=" <<<"$env" | sed s/.*/api/)" "the settings of the copy can be read"
for name in MAIL_ENABLED MP_ENABLED MP_CHECKOUT_ENABLED PHOTOS_PRIVATE_ENABLED SUBSCRIPTION_EMAILS_ENABLED; do
  report "$name=false" "$(grep "^$name=" <<<"$env")" "$name is off"
done
report "" "$(grep -E '^(RESEND|MP_ACCESS_TOKEN|MP_WEBHOOK_SECRET|R2_|RAILWAY_)' <<<"$env" | cut -d= -f1)" "no keys of outside services"
[ "$failed" = 0 ] && echo "Isolation verified" || echo "Do not start the run"
exit "$failed"
