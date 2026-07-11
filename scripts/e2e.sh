#!/usr/bin/env bash
# Cross-service end-to-end test: real containers, real HTTP between the
# services, real Postgres. Requires Docker (compose plugin) and jq.
# WARNING: destroys and recreates the compose volume (docker compose down -v).
set -euo pipefail
cd "$(dirname "$0")/.."

SESSION_URL=${SESSION_URL:-http://localhost:8082}
STATION_URL=${STATION_URL:-http://localhost:8081}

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

# a viewer must not be able to drive the internal occupy path
TOKEN=$(login viewer viewer123)
{ [ -n "$TOKEN" ] && [ "$TOKEN" != "null" ]; } || fail "viewer login returned no token"
call POST "$STATION_URL/connectors/10/occupy" '{}'
assert_eq "$STATUS" 403 "viewer occupy attempt"

docker compose down -v >/dev/null
echo "e2e PASSED: start -> stop billed 108.25, replay returned the original receipt, connector released, viewer blocked"
