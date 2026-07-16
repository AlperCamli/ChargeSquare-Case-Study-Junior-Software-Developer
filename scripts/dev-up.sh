#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."

command -v openssl >/dev/null 2>&1 || {
  echo "dev-up requires openssl to generate local credentials" >&2
  exit 1
}

if [[ ! -f .env ]]; then
  umask 077
  postgres_password=$(openssl rand -hex 24)
  jwt_secret=$(openssl rand -hex 32)
  {
    printf 'POSTGRES_USER=chargesquare_local\n'
    printf 'POSTGRES_PASSWORD=%s\n' "$postgres_password"
    printf 'POSTGRES_DB=chargesquare_local\n'
    printf 'DB_URL=jdbc:postgresql://postgres:5432/chargesquare_local\n'
    printf 'DB_USER=chargesquare_local\n'
    printf 'DB_PASSWORD=%s\n' "$postgres_password"
    printf 'STATION_SERVICE_PORT=8081\n'
    printf 'SESSION_SERVICE_PORT=8082\n'
    printf 'STATION_SERVICE_URL=http://station-service:8081\n'
    printf 'JWT_SECRET=%s\n' "$jwt_secret"
    printf 'JWT_EXPIRY_MINUTES=60\n'
    printf 'CORS_ALLOWED_ORIGINS=http://localhost:5173\n'
    printf 'TARIFF_5_PRICE_PER_KWH=8.50\n'
    printf 'TARIFF_5_START_FEE=2.00\n'
    printf 'TARIFF_5_CURRENCY=TRY\n'
    printf 'TARIFF_6_PRICE_PER_KWH=5.75\n'
    printf 'TARIFF_6_START_FEE=0.00\n'
    printf 'TARIFF_6_CURRENCY=TRY\n'
  } > .env
  echo "Created private local configuration in .env"
fi

exec docker compose up --build "$@"
