#!/usr/bin/env bash
# Linux only, as root. Gives the copy an address of its own and closes what must not be reachable:
#  - from the tester, that address answers only on the port of the application (not SSH);
#  - the copy cannot open connections to the outside, including the metadata address of the provider.
# The tester's proxy never opens loopback or Docker's own networks, so 127.0.0.1 is not an option.
set -euo pipefail
[ "$(uname -s)" = Linux ] && [ "$(id -u)" = 0 ] || { echo "Run on the rented Linux machine, with sudo"; exit 1; }
ADDR=${LAB_ADDR:-10.77.0.1} PORT=${LAB_PORT:-8080} NET=10.77.1.0/24

ip link show ordenfix0 >/dev/null 2>&1 || ip link add ordenfix0 type dummy
ip addr replace "$ADDR/32" dev ordenfix0
ip link set ordenfix0 up

rule() { iptables -C "$@" 2>/dev/null || iptables -I "$@"; }
rule INPUT -d "$ADDR" -p tcp ! --dport "$PORT" -j REJECT
rule DOCKER-USER -s "$NET" ! -d "$NET" -m conntrack --ctstate NEW -j REJECT
rule INPUT -s "$NET" -m conntrack --ctstate NEW -j REJECT
echo "Network ready: $ADDR:$PORT"
