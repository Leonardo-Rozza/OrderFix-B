#!/bin/bash
# On the owner's computer: proves that a downloaded copy can be restored. Everything happens in memory, without network,
# and disappears at the end: the copy holds real data of the workshops.
#   ./probar-copia.sh copia.dump.age clave.txt
set -euo pipefail
[ $# -eq 2 ] && [ -f "$1" ] && [ -f "$2" ] || { echo "Uso: $0 <copia.dump.age> <archivo con la clave privada>" >&2; exit 1; }
here="$(cd "$(dirname "$0")" && pwd)"
full() { echo "$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"; }
docker build -q -t ordenfix-copia-diaria "$here" > /dev/null
exec docker run --rm --network none --read-only --tmpfs /tmp:mode=1777 \
  --mount "type=bind,src=$(full "$1"),dst=/copia.age,readonly" --mount "type=bind,src=$(full "$2"),dst=/clave,readonly" \
  ordenfix-copia-diaria /usr/local/bin/comprobar.sh /copia.age
