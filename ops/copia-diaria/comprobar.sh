#!/bin/bash
# Inside the container, without network: opens a copy, restores it in an empty database and says what it has. Keeps nothing.
set -Eeuo pipefail
umask 077
file="$1"
export PGDATA=/tmp/base PGHOST=/tmp PGUSER=postgres
age --decrypt --identity /clave --output /tmp/copia.dump "$file"
initdb --auth=trust --encoding=UTF8 --locale=en_US.utf8 > /dev/null
pg_ctl -s -w -o "-c listen_addresses='' -c unix_socket_directories=/tmp" -l /tmp/base.log start > /dev/null
createdb prueba
pg_restore --exit-on-error --no-owner --no-acl --dbname=prueba /tmp/copia.dump
psql -d prueba -v ON_ERROR_STOP=1 -P pager=off <<'SQL'
SELECT (SELECT max(version::int) FROM flyway_schema_history WHERE success) AS "versión",
       (SELECT count(*) FROM talleres) AS "talleres",
       (SELECT count(*) FROM users) AS "usuarios",
       (SELECT count(*) FROM clientes) AS "clientes",
       (SELECT count(*) FROM reparaciones) AS "reparaciones",
       (SELECT max(created_at)::timestamp(0) FROM reparaciones) AS "última reparación";
SQL
pg_ctl -s -m fast stop
echo "La copia se abre y se restaura bien."
