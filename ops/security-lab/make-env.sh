#!/usr/bin/env bash
# Writes lab.env and tls/ with keys made for this copy. It never overwrites existing ones.
set -euo pipefail
cd "$(dirname "$0")"
[ -e lab.env ] && { echo "lab.env already exists"; exit 0; }

# One throwaway certificate for every simulated provider. Readable by the containers; worthless outside of them.
mkdir -p tls
openssl req -x509 -newkey rsa:2048 -nodes -days 30 -subj "/CN=providers.laboratorio.test" -addext \
  "subjectAltName=DNS:api.mercadopago.com,DNS:api.resend.com,DNS:oauth2.googleapis.com,DNS:openidconnect.googleapis.com,DNS:0123456789abcdef0123456789abcdef.r2.cloudflarestorage.com" \
  -keyout tls/providers.key -out tls/providers.crt 2>/dev/null
chmod 755 tls && chmod 644 tls/*

umask 077
db_password=$(openssl rand -hex 24)
# Every key of an outside service starts with "lab": check.sh refuses any other.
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
MP_ACCESS_TOKEN=lab-$(openssl rand -hex 24)
MP_WEBHOOK_SECRET=lab-$(openssl rand -hex 24)
MP_COLLECTOR_ID=1001
MP_APPLICATION_ID=2002
API_KEY_RESEND=lab_$(openssl rand -hex 16)
GOOGLE_CLIENT_ID=lab-ordenfix
R2_ACCESS_KEY_ID=lab$(openssl rand -hex 14)
R2_SECRET_ACCESS_KEY=lab$(openssl rand -hex 30)
ENV
echo "lab.env created"
