#!/usr/bin/env bash
# Everything in order, on the rented Linux machine. It can be run again after an interruption.
set -euo pipefail
cd "$(dirname "$0")"
export LAB_ADDR=${LAB_ADDR:-10.77.0.1}
API=http://$LAB_ADDR:8080 WEB=http://$LAB_ADDR:8081 DESK=http://$LAB_ADDR:8082
[ -n "${LAB_WEB_DIR:-}" ] || [ -d web-src ] || git clone --depth 1 https://github.com/Leonardo-Rozza/OrderFix.git web-src
./make-env.sh
docker compose build --pull
# The Java of the application trusts this certificate and no other.
[ -e tls/trust.p12 ] || docker run --rm --network none --user "$(id -u)" -v "$PWD/tls:/tls" --entrypoint keytool ordenfix-lab-api \
  -importcert -noprompt -alias providers -file /tls/providers.crt -keystore /tls/trust.p12 -storetype PKCS12 -storepass ordenfix-lab
chmod 644 tls/trust.p12
docker compose create
sudo LAB_ADDR="$LAB_ADDR" ./network.sh
docker compose up -d
for _ in $(seq 60); do curl -sf -m 2 "$API/actuator/health" >/dev/null && break; sleep 2; done
[ -e accounts.json ] || python3 seed.py "$API" "$WEB" "$DESK"
./check.sh
