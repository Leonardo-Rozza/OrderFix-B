#!/usr/bin/env bash
# Writes lab.env with keys made for this copy. It never overwrites an existing one.
set -euo pipefail
cd "$(dirname "$0")"
[ -e lab.env ] && { echo "lab.env already exists"; exit 0; }
umask 077
db_password=$(openssl rand -hex 24)
cat > lab.env <<ENV
POSTGRES_USER=ordenfix_lab
POSTGRES_PASSWORD=$db_password
POSTGRES_DB=ordenfix_lab
DB_USERNAME=ordenfix_lab
DB_PASSWORD=$db_password
JWT_SECRET=$(openssl rand -base64 48 | tr -d '\n')
JWT_ISSUER=ordenfix-lab
DEVICE_CREDENTIALS_ENCRYPTION_KEY=$(openssl rand -base64 32)
ADMIN_USER=lab
ADMIN_EMAIL=lab@laboratorio.test
ADMIN_PASSWORD=$(openssl rand -hex 16)
ENV
echo "lab.env created"
