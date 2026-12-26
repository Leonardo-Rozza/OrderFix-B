#!/usr/bin/env bash
# Everything in order, on the rented Linux machine. It can be run again after an interruption.
set -euo pipefail
cd "$(dirname "$0")"
export LAB_ADDR=${LAB_ADDR:-10.77.0.1} LAB_PORT=${LAB_PORT:-8080}
./make-env.sh
docker compose build --pull
docker compose create
sudo LAB_ADDR="$LAB_ADDR" LAB_PORT="$LAB_PORT" ./network.sh
docker compose up -d
for _ in $(seq 60); do curl -sf -m 2 "http://$LAB_ADDR:$LAB_PORT/actuator/health" >/dev/null && break; sleep 2; done
[ -e accounts.json ] || python3 seed.py "http://$LAB_ADDR:$LAB_PORT"
./check.sh
