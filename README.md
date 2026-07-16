# ChargeSquare — EV Charging Case Study

A take-home exercise: one correct slice of an EV-charging backend. A driver starts a charging session on a connector, stops it, the cost is calculated from a tariff snapshotted at start, and the amount is settled against a prepaid wallet — start → stop → bill → settle. The shape is two Spring Boot services plus one PostgreSQL database, runnable with a single compose command. Stage 2 adds JWT authentication with role enforcement and a small React ops panel ([details below](#stage-2--admin-panel--security)). From the stretch list, four items are implemented on top: a key-based idempotent stop (`Idempotency-Key` header), an admin wallet top-up endpoint, a cross-service end-to-end test against the real compose stack, and OpenAPI docs via springdoc. Design decisions and trade-offs live in [DESIGN.md](DESIGN.md); the security design in [SECURITY.md](SECURITY.md).

## Submission notes

- **Attempted:** Stage 1 in full, and Stage 2 in full — the JWT auth/RBAC backend, the React ops panel, and [SECURITY.md](SECURITY.md). From the stretch list: the key-based idempotent stop, the admin wallet top-up, the cross-service e2e script (`scripts/e2e.sh`, also a CI job), and OpenAPI docs via springdoc.
- **Not attempted:** a reservation concept, time-of-use tariffs, splitting the wallet into its own service, and a real event broker (the `SessionCompleted` event is log-only — reasoning in [DESIGN.md](DESIGN.md)).
- **Time spent:** approximately 10 hours across several evenings.
- **Where the reasoning lives:** [DESIGN.md](DESIGN.md) for domain and architecture trade-offs, [SECURITY.md](SECURITY.md) for the Stage 2 security design.

## Architecture at a glance

```
driver / app
     |
     v
session-service :8082 --- HTTP (2s timeout) ---> station-service :8081
(users, wallets*, sessions,                      (stations, connectors,
 cost calculation)                                tariffs, occupy/release)
     |                                                |
     +----------------> PostgreSQL 16 <---------------+
                schema "session" | schema "station"
             (no cross-schema joins or foreign keys)

* the wallet is a module inside session-service, behind a WalletService interface
```

## Quickstart

Prerequisites: Docker with the compose plugin and OpenSSL for generated local credentials. Java is only needed to run the tests, Node (20.19+/22.12+) only for the Stage 2 panel.

```
./scripts/dev-up.sh
```

Wait for the health checks (the first build takes a few minutes), then check:

- station-service: http://localhost:8081/health
- session-service: http://localhost:8082/health

The helper creates a private, gitignored `.env` with random local DB and JWT credentials on first run, then starts compose. For manual setup, copy `.env.example` to `.env`, replace every credential placeholder, and run `docker compose up --build`; compose intentionally has no committed credential defaults.

## Try the flow

The database is seeded with station 1 ("Kadıköy Hub"), connectors 10 and 11, user 7 holding a 500.00 TRY wallet, and two demo panel users (`admin`/`admin123`, `viewer`/`viewer123`). For the panel's list screens there is additive demo data on top: station 2 ("Ataşehir Depot") with connectors 12 and 13, and drivers 8 (250.00 TRY) and 9 (−75.50 TRY — seeded in debt on purpose, so the `INSUFFICIENT_BALANCE` start block and its top-up recovery can be demoed immediately). The responses below are real outputs from a fresh volume (`docker compose down -v` first; on a fresh database session ids start at 100). Timestamps and tokens will differ on your run.

Since Stage 2 the session endpoints require a JWT — without one the API turns you away:

```
$ curl -s -X POST http://localhost:8082/sessions \
    -H 'Content-Type: application/json' -d '{"userId":7,"connectorId":10}'

{"error":"UNAUTHORIZED","message":"Missing or invalid token"}
```
(HTTP 401 — so step 0 is logging in)

Log in as the demo admin and capture the token:

```
$ TOKEN=$(curl -s -X POST http://localhost:8082/auth/login \
    -H 'Content-Type: application/json' \
    -d '{"username":"admin","password":"admin123"}' \
    | python3 -c 'import sys,json;print(json.load(sys.stdin)["token"])')
```
(the login response is `{"token":"eyJhbGciOiJIUzI1NiJ9…","role":"ADMIN","expiresAt":"2026-07-11T08:16:36.063155876Z"}` — an HS256 JWT, valid for 60 minutes; only the token is shortened here)

Start a session on connector 10 (tariff: 8.50/kWh + 2.00 start fee):

```
$ curl -s -X POST http://localhost:8082/sessions \
    -H "Authorization: Bearer $TOKEN" \
    -H 'Content-Type: application/json' -d '{"userId":7,"connectorId":10}'

{"sessionId":100,"userId":7,"connectorId":10,"status":"ACTIVE","startedAt":"2026-07-11T07:16:36.629113335Z","tariffSnapshot":{"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}}
```
(HTTP 201 — the connector is now OCCUPIED, the tariff is stored on the session)

Stop it with 12.5 kWh delivered:

```
$ curl -s -X POST http://localhost:8082/sessions/100/stop \
    -H "Authorization: Bearer $TOKEN" \
    -H 'Content-Type: application/json' -d '{"energyKwh":12.5}'

{"sessionId":100,"status":"COMPLETED","startedAt":"2026-07-11T07:16:36.629113Z","endedAt":"2026-07-11T07:16:36.697505210Z","energyKwh":12.5,"cost":108.25,"currency":"TRY","walletBalanceAfter":391.75}
```
(HTTP 200 — cost 12.5 × 8.50 + 2.00 = 108.25, wallet 500.00 − 108.25 = 391.75, connector released)

Stop it again — the guard rejects it, nothing is charged twice:

```
$ curl -s -X POST http://localhost:8082/sessions/100/stop \
    -H "Authorization: Bearer $TOKEN" \
    -H 'Content-Type: application/json' -d '{"energyKwh":12.5}'

{"error":"SESSION_NOT_ACTIVE","message":"Session 100 is not ACTIVE"}
```
(HTTP 409 — no second debit, no state change)

The full transcript — second tariff, restart-persistence proof, and the emitted `SessionCompleted` log event — is in [docs/walkthrough-transcript.md](docs/walkthrough-transcript.md).

## Endpoints

| Method | Path | Service | Auth | Purpose | Error codes |
|---|---|---|---|---|---|
| POST | `/auth/login` | session :8082 | open | Log in; returns an HS256 JWT, the role and the expiry | 400 `VALIDATION_ERROR`, 401 `INVALID_CREDENTIALS` |
| GET | `/connectors/{id}` | station :8081 | any role | Connector details incl. current tariff | 404 `CONNECTOR_NOT_FOUND` |
| GET | `/stations` | station :8081 | any role | All stations with connector counts (the panel's station list) | — |
| GET | `/stations/{id}/connectors` | station :8081 | any role | All connectors of a station | 404 `STATION_NOT_FOUND` |
| POST | `/connectors/{id}/occupy` | station :8081 | ADMIN | Internal — called by session-service on start | 404 `CONNECTOR_NOT_FOUND`, 409 `CONNECTOR_OCCUPIED` |
| POST | `/connectors/{id}/release` | station :8081 | ADMIN | Internal — called by session-service on stop; idempotent (releasing an AVAILABLE connector is a 200 no-op) | 404 `CONNECTOR_NOT_FOUND` |
| POST | `/sessions` | session :8082 | ADMIN | Start a session; snapshots the tariff onto it; rejected while the driver's wallet is negative | 400 `VALIDATION_ERROR`, 404 `USER_NOT_FOUND` / `CONNECTOR_NOT_FOUND`, 409 `CONNECTOR_OCCUPIED` / `INSUFFICIENT_BALANCE`, 503 `DEPENDENCY_UNAVAILABLE` |
| POST | `/sessions/{id}/stop` | session :8082 | ADMIN | Stop, bill from the snapshot, debit the wallet, and release the connector; if release fails, returns 503 and leaves retryable cleanup pending. A retry with the same optional `Idempotency-Key` repairs cleanup and replays the original receipt | 400 `VALIDATION_ERROR`, 404 `SESSION_NOT_FOUND`, 409 `SESSION_NOT_ACTIVE`, 503 `DEPENDENCY_UNAVAILABLE` |
| POST | `/users/{userId}/wallet/topup` | session :8082 | ADMIN | Top up a wallet: `{"amount":100.00}` → the new balance | 400 `VALIDATION_ERROR`, 404 `USER_NOT_FOUND` |
| GET | `/sessions` | session :8082 | any role | All sessions, newest first (the panel's ops list) | — |
| GET | `/sessions/{id}` | session :8082 | any role | Session details / receipt | 404 `SESSION_NOT_FOUND` |
| GET | `/users` | session :8082 | any role | All users with wallet balances (the panel's Users tab) | — |
| GET | `/users/{userId}/sessions` | session :8082 | any role | All sessions of a user | 404 `USER_NOT_FOUND` |
| GET | `/health` | both | open | Health with liveness/readiness groups (subpaths `/health/liveness`, `/health/readiness`) | — |

Every error uses the same body shape: `{"error":"<CODE>","message":"..."}`. Endpoints marked *any role* or *ADMIN* return 401 `UNAUTHORIZED` without a valid token and 403 `FORBIDDEN` when the token lacks the required role. Unknown paths return 404 `NOT_FOUND`, wrong HTTP methods 405 `METHOD_NOT_ALLOWED`, and unexpected failures a stack-trace-free 500 `INTERNAL_ERROR`.

Interactive OpenAPI docs (springdoc): http://localhost:8081/swagger-ui.html (station-service) and http://localhost:8082/swagger-ui.html (session-service).

## Stack

- **Java 21 + Spring Boot 3.5** — the company's house stack, and an idiomatic fit for two small REST services with a relational core.
- **PostgreSQL 16** — container-friendly, and `NUMERIC` columns for money.
- **Flyway** — each service creates and migrates its own schema from scratch; no manual DB init scripts.
- **Testcontainers** — integration tests run against a real disposable Postgres, not an in-memory stand-in.

## Money

Money is `BigDecimal` end to end (never float/double), stored in `NUMERIC` columns, with the final cost rounded once via `setScale(2, RoundingMode.HALF_UP)`. Worked example: 12.5 kWh × 8.50 + 2.00 start fee = **108.25 TRY**.

## Running the tests

Docker must be running (the integration tests start a disposable PostgreSQL via Testcontainers):

```
cd station-service && ./mvnw verify
cd session-service && ./mvnw verify
```

53 tests across both services: the cost-calculation worked example plus a HALF_UP rounding proof (pure unit tests), the full start→stop lifecycle against a real Postgres, the guard paths (occupied start, double stop, unknown ids, invalid bodies, station-service transport/HTTP failures → 503, negative wallet balance blocks the start — and a top-up clears it), and the idempotent-stop matrix. The stop tests also prove that a failed connector release returns 503 after one debit, persists retryable cleanup, and a same-key retry releases exactly once and replays the receipt; the concurrency tests prove parallel stops still produce one charge and one release. The remainder covers wallet top-up rules, seeded list reads backing the panel, and the Stage 2 auth matrix on both services.

There is also one cross-service end-to-end test that runs the real compose stack (both services + Postgres, no stubs) and drives login → start → stop with an `Idempotency-Key` → replay → viewer-403, asserting on the canonical numbers. It requires Docker, OpenSSL and `jq`, and it **destroys and recreates the compose volume**:

```
./scripts/e2e.sh
```

CI runs it as a dedicated job on every push.

## Configuration

Everything is configured via environment variables. `.env.example` documents non-secret examples and credential placeholders; `scripts/dev-up.sh` generates private local credentials, while compose requires credentials to be supplied explicitly.

| Variable | Local value / requirement | Purpose |
|---|---|---|
| `POSTGRES_USER` | required; generated locally | Postgres container superuser |
| `POSTGRES_PASSWORD` | required; generated locally | Postgres container password |
| `POSTGRES_DB` | required; `chargesquare_local` from helper | Database name |
| `DB_URL` | required; points to the compose Postgres service | JDBC URL the services connect with |
| `DB_USER` | required; generated locally | DB user the services connect with |
| `DB_PASSWORD` | required; generated locally | DB password the services connect with |
| `STATION_SERVICE_PORT` | `8081` | Host port for station-service |
| `SESSION_SERVICE_PORT` | `8082` | Host port for session-service |
| `STATION_SERVICE_URL` | `http://station-service:8081` | Base URL session-service uses to call station-service |
| `JWT_SECRET` | required; generated locally | Shared HS256 signing secret, same value for both services (≥ 32 bytes); services refuse to start without one |
| `JWT_EXPIRY_MINUTES` | `60` | Token lifetime |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` | Browser origins allowed by CORS (the Vite dev panel) |
| `TARIFF_5_PRICE_PER_KWH`, `TARIFF_5_START_FEE`, `TARIFF_5_CURRENCY` | `8.50`, `2.00`, `TRY` | Seeded tariff 5 values; Flyway reapplies changes on startup |
| `TARIFF_6_PRICE_PER_KWH`, `TARIFF_6_START_FEE`, `TARIFF_6_CURRENCY` | `5.75`, `0.00`, `TRY` | Seeded tariff 6 values; Flyway reapplies changes on startup |

## Kubernetes & CI

`k8s/` holds plain manifests: a Deployment + Service for Postgres and for each app, plus a ConfigMap for non-secret config. No Secret manifest is committed; create `chargesquare-db` out of band before applying the workloads, for example with `kubectl create secret generic chargesquare-db --from-literal=DB_USER='<user>' --from-literal=DB_PASSWORD='<random-password>' --from-literal=JWT_SECRET='<random-secret-at-least-32-bytes>'`. The manifests were validated with a server-side dry-run against a throwaway kind cluster; no long-lived cluster was run, which the case study explicitly allows. Probes use the split health groups — liveness at `/health/liveness`, readiness at `/health/readiness` — so a hung JVM is restarted while a pod that merely lost a dependency is only pulled out of traffic.

CI (GitHub Actions) runs on every push and pull request: `./mvnw verify` for both services in a matrix, `npm ci && npm run build` for the React panel, both Docker image builds, and the real compose e2e flow. Images are not pushed and nothing is deployed — deliberate, since the exercise has no registry or target environment.

## Stage 2 — Admin panel & security

Stage 2 was attempted in full: the JWT auth/RBAC backend, the React ops panel, and the [SECURITY.md](SECURITY.md) write-up covering authentication, the role model, token trade-offs and the audit-logging plan.

With the backend up via compose, run the panel:

```
cd panel && npm ci && npm run dev
```

then open http://localhost:5173 and log in as `admin`/`admin123` or `viewer`/`viewer123` (seeded demo users). The panel is Vite + React with zero runtime dependencies beyond React itself, and it keeps the JWT in memory only — a page refresh logs you out by design (trade-off in SECURITY.md).

The screens (three tabs plus two detail views):

- **Login** — checks credentials against `POST /auth/login` and shows the backend's error inline on a wrong password.
- **Stations** — list of all stations with connector counts and lifetime totals (energy delivered, cost billed — derived in the browser from the sessions list), searchable by name and sortable by total energy or cost in both directions; click a station for its detail.
- **Station detail** — the station's connectors with type, power, tariff, a color-coded AVAILABLE/OCCUPIED status and the same per-connector lifetime totals, filterable by status and type and sortable by power or the totals; on an AVAILABLE connector an admin can start a session inline (driver userId, defaulting to seeded driver 7), while a viewer sees the button disabled with a "Requires ADMIN role" tooltip. Clicking a connector row opens that connector's session history; a "View session history" button jumps to the Sessions tab pre-filtered to the whole station.
- **Sessions** — all sessions newest-first with status, cost, start time and a derived Station column, filterable by status, driver, connector and station, sortable by age and by cost or energy in both directions; click a row for its receipt.
- **Session receipt** — every field of one session including the tariff snapshot; if the session is ACTIVE an admin gets the stop action (energy input → receipt with cost and remaining wallet balance), while a viewer sees the same disabled-button treatment — and the backend enforces the role either way.
- **Users** — all drivers with their wallet balances (negatives highlighted), searchable by name, filterable to "in debt" and sortable by balance in both directions; click a user for their session history on the Sessions tab. Each row carries an inline "Add balance" action (amount input → new balance, table refreshes) — the recovery path when a start is blocked with `INSUFFICIENT_BALANCE` because the driver still owes for a previous session.

Filtering and sorting run client-side over the already-fetched lists — a deliberate decision for unpaginated, tens-of-rows data (reasoning in [DESIGN.md](DESIGN.md)).

The brief asks for one role-gated write action; we added start as a second so the whole start → stop flow can be driven from the panel. Alternatively, the same flow works over the raw API — the curl transcript in [Try the flow](#try-the-flow) above.

In use it reads like a plain ops console: a header with your username, role badge and the three tabs; tables with visible loading text, red error banners carrying the backend's own error messages (including a "session expired" notice that returns you to login when a token dies mid-use), and empty-state text rather than blank space. It is deliberately unstyled beyond spacing and status colors — the case study grades access control and clarity, not pixels.

## Assumptions

- `energyKwh` is client-reported in the stop request — the brief's simulated meter; a real system would read it from the charge point.
- Single currency: everything is TRY, and the wallet's currency is never compared against the tariff's.
- Wallet balances may go negative on stop: the energy is already physically delivered, so a stop is never rejected for insufficient funds. A negative balance instead blocks the user's NEXT start (409 `INSUFFICIENT_BALANCE`) until the debt is cleared by a wallet top-up (reasoning in [DESIGN.md](DESIGN.md)).
- The internal occupy/release endpoints require ADMIN since Stage 2; session-service forwards the calling admin's token on those calls, so connector changes stay attributable to a person (details in [SECURITY.md](SECURITY.md)).
- The panel's login session is lost on a page refresh by design: the token lives in memory only, never in browser storage.
- The seed data (station 1, connectors 10 and 11, user 7 with 500.00 TRY) is the fixed demo baseline used by the docs and tests. The additive panel-demo rows (station 2 with connectors 12/13, drivers 8 and 9) sit on top without touching that baseline; driver 9 starts in debt on purpose, so a start for user 9 returns 409 `INSUFFICIENT_BALANCE` until an admin tops the wallet up.

## Time spent & what I'd do next

About 10 hours across several evenings.

Next, in rough order:

- Splitting the wallet out of session-service; the `WalletService` interface is the prepared seam.
- Wiring the acting user (the JWT `sub`) into the domain audit log lines (the plan is in [SECURITY.md](SECURITY.md)).
- A periodic reconciliation job for abandoned cleanup and start-path orphan connectors (the recovery design is in [DESIGN.md](DESIGN.md)).
- Refresh tokens for the panel, and the remaining stretch ideas: a reservation concept and time-of-use tariffs.
