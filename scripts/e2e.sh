#!/usr/bin/env bash
# Cross-service end-to-end test: real containers, real HTTP between the
# services, real Postgres. Requires Docker (compose plugin) and jq.
# WARNING: destroys and recreates the compose volume (docker compose down -v).
set -euo pipefail
cd "$(dirname "$0")/.."

SESSION_URL=${SESSION_URL:-http://localhost:8082}
STATION_URL=${STATION_URL:-http://localhost:8081}

command -v openssl >/dev/null 2>&1 || { echo "e2e requires openssl" >&2; exit 1; }

# Compose has no committed credential defaults. Generate isolated test values
# at runtime unless the caller deliberately supplied their own.
POSTGRES_USER=${POSTGRES_USER:-chargesquare_e2e}
POSTGRES_DB=${POSTGRES_DB:-chargesquare_e2e}
POSTGRES_PASSWORD=${POSTGRES_PASSWORD:-$(openssl rand -hex 24)}
DB_URL=${DB_URL:-jdbc:postgresql://postgres:5432/$POSTGRES_DB}
DB_USER=${DB_USER:-$POSTGRES_USER}
DB_PASSWORD=${DB_PASSWORD:-$POSTGRES_PASSWORD}
JWT_SECRET=${JWT_SECRET:-$(openssl rand -hex 32)}
TARIFF_5_PRICE_PER_KWH=${TARIFF_5_PRICE_PER_KWH:-8.50}
TARIFF_5_START_FEE=${TARIFF_5_START_FEE:-2.00}
TARIFF_5_CURRENCY=${TARIFF_5_CURRENCY:-TRY}
TARIFF_6_PRICE_PER_KWH=${TARIFF_6_PRICE_PER_KWH:-5.75}
TARIFF_6_START_FEE=${TARIFF_6_START_FEE:-0.00}
TARIFF_6_CURRENCY=${TARIFF_6_CURRENCY:-TRY}
export POSTGRES_USER POSTGRES_DB POSTGRES_PASSWORD DB_URL DB_USER DB_PASSWORD JWT_SECRET
export TARIFF_5_PRICE_PER_KWH TARIFF_5_START_FEE TARIFF_5_CURRENCY
export TARIFF_6_PRICE_PER_KWH TARIFF_6_START_FEE TARIFF_6_CURRENCY

command -v jq >/dev/null 2>&1 || { echo "e2e requires jq" >&2; exit 1; }

fail() {
	echo "e2e FAILED: $1" >&2
	docker compose logs --tail=50 >&2 || true
	exit 1
}

# always tear the stack down, pass or fail
trap 'docker compose down -v >/dev/null 2>&1 || true' EXIT

echo "e2e: recreating the stack from a clean volume"
docker compose down -v
docker compose up --build -d

wait_for_health() { # url name
	for _ in $(seq 1 60); do
		if curl -fsS "$1/health" >/dev/null 2>&1; then
			echo "e2e: $2 is healthy"
			return 0
		fi
		sleep 2
	done
	fail "$2 did not become healthy within 120s"
}
wait_for_health "$STATION_URL" station-service
wait_for_health "$SESSION_URL" session-service

assert_eq() { # actual expected label
	[ "$1" = "$2" ] || fail "$3: expected '$2', got '$1'"
	echo "e2e: OK $3 = $2"
}

# canonical form for receipt comparison: sorted keys, numbers by VALUE —
# the replay reads energyKwh back from NUMERIC(10,3), so 12.5 comes back
# as 12.500 and jq >= 1.7 would otherwise preserve the literal spelling
normalize() {
	jq -cS 'map_values(if type == "number" then . + 0 else . end)' <<<"$1"
}

# call METHOD URL [JSON_BODY] [EXTRA_HEADER] — sets STATUS and BODY
call() {
	local method=$1 url=$2 body=${3:-} extra=${4:-}
	local args=(-s -w $'\n%{http_code}' -X "$method" "$url" -H "Authorization: Bearer $TOKEN")
	[ -n "$body" ] && args+=(-H 'Content-Type: application/json' -d "$body")
	[ -n "$extra" ] && args+=(-H "$extra")
	local out
	out=$(curl "${args[@]}")
	STATUS=${out##*$'\n'}
	BODY=${out%$'\n'*}
}

login() { # username password
	curl -s -X POST "$SESSION_URL/auth/login" -H 'Content-Type: application/json' \
		-d "{\"username\":\"$1\",\"password\":\"$2\"}" | jq -r .token
}

TOKEN=$(login admin admin123)
{ [ -n "$TOKEN" ] && [ "$TOKEN" != "null" ]; } || fail "admin login returned no token"
echo "e2e: OK admin login"

# start a session for user 7 on connector 10 (tariff 8.50/kWh + 2.00 start fee)
call POST "$SESSION_URL/sessions" '{"userId":7,"connectorId":10}'
assert_eq "$STATUS" 201 "start status"
SESSION_ID=$(jq -r .sessionId <<<"$BODY")
assert_eq "$(jq -r .status <<<"$BODY")" ACTIVE "session $SESSION_ID status"

call GET "$STATION_URL/connectors/10"
assert_eq "$(jq -r .status <<<"$BODY")" OCCUPIED "connector 10 after start"

# stop with 12.5 kWh and an Idempotency-Key: the canonical worked example
KEY="e2e-stop-$SESSION_ID"
call POST "$SESSION_URL/sessions/$SESSION_ID/stop" '{"energyKwh":12.5}' "Idempotency-Key: $KEY"
assert_eq "$STATUS" 200 "stop status"
assert_eq "$(jq -r .cost <<<"$BODY")" 108.25 "stop cost"
assert_eq "$(jq -r .walletBalanceAfter <<<"$BODY")" 391.75 "wallet after stop"
FIRST_RECEIPT=$(normalize "$BODY")

# replaying the same key must return the original receipt, not a 409
call POST "$SESSION_URL/sessions/$SESSION_ID/stop" '{"energyKwh":12.5}' "Idempotency-Key: $KEY"
assert_eq "$STATUS" 200 "replay status"
assert_eq "$(normalize "$BODY")" "$FIRST_RECEIPT" "replay receipt identical"

call GET "$STATION_URL/connectors/10"
assert_eq "$(jq -r .status <<<"$BODY")" AVAILABLE "connector 10 after stop"

# drive the wallet negative: a stop is never rejected (energy already delivered)
call POST "$SESSION_URL/sessions" '{"userId":7,"connectorId":10}'
assert_eq "$STATUS" 201 "debt-setup start status"
DEBT_SESSION=$(jq -r .sessionId <<<"$BODY")
call POST "$SESSION_URL/sessions/$DEBT_SESSION/stop" '{"energyKwh":100}'
assert_eq "$STATUS" 200 "debt-setup stop status"
assert_eq "$(jq -r .walletBalanceAfter <<<"$BODY")" -460.25 "wallet went negative"

# a negative balance blocks the next start until the debt is paid
call POST "$SESSION_URL/sessions" '{"userId":7,"connectorId":10}'
assert_eq "$STATUS" 409 "start blocked while in debt"
assert_eq "$(jq -r .error <<<"$BODY")" INSUFFICIENT_BALANCE "blocked start error code"

call GET "$STATION_URL/connectors/10"
assert_eq "$(jq -r .status <<<"$BODY")" AVAILABLE "connector untouched by blocked start"

# admin tops the wallet up, then the retried start succeeds
call POST "$SESSION_URL/users/7/wallet/topup" '{"amount":500.00}'
assert_eq "$STATUS" 200 "top-up status"
assert_eq "$(jq -r .balance <<<"$BODY")" 39.75 "balance after top-up"

call POST "$SESSION_URL/sessions" '{"userId":7,"connectorId":10}'
assert_eq "$STATUS" 201 "start after top-up"
RETRY_SESSION=$(jq -r .sessionId <<<"$BODY")
call POST "$SESSION_URL/sessions/$RETRY_SESSION/stop" '{"energyKwh":1}'
assert_eq "$STATUS" 200 "cleanup stop status"

# a viewer must not be able to drive the internal occupy path
TOKEN=$(login viewer viewer123)
{ [ -n "$TOKEN" ] && [ "$TOKEN" != "null" ]; } || fail "viewer login returned no token"
call POST "$STATION_URL/connectors/10/occupy" '{}'
assert_eq "$STATUS" 403 "viewer occupy attempt"

docker compose down -v >/dev/null
echo "e2e PASSED: start -> stop billed 108.25, replay returned the original receipt, connector released, negative balance blocked the start until top-up, viewer blocked"
