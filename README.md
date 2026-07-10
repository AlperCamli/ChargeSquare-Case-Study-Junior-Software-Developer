# ChargeSquare — EV Charging Case Study

A take-home exercise: one correct slice of an EV-charging backend. A driver starts a charging session on a connector, stops it, the cost is calculated from a tariff snapshotted at start, and the amount is settled against a prepaid wallet — start → stop → bill → settle. The shape is two Spring Boot services plus one PostgreSQL database, runnable with a single compose command.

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

Prerequisites: Docker with the compose plugin. Java is only needed to run the tests.

```
docker compose up --build
```

Wait for the health checks (the first build takes a few minutes), then check:

- station-service: http://localhost:8081/health
- session-service: http://localhost:8082/health

Compose runs with dev defaults out of the box. To override anything (ports, DB credentials), copy `.env.example` to `.env` and edit it.

## Try the flow

The database is seeded with station 1 ("Kadıköy Hub"), connectors 10 and 11, and user 7 holding a 500.00 TRY wallet. The responses below are real outputs from a fresh volume (`docker compose down -v` first; on a fresh database session ids start at 100). Timestamps will differ on your run.

Start a session on connector 10 (tariff: 8.50/kWh + 2.00 start fee):

```
$ curl -s -X POST http://localhost:8082/sessions \
    -H 'Content-Type: application/json' -d '{"userId":7,"connectorId":10}'

{"sessionId":100,"userId":7,"connectorId":10,"status":"ACTIVE","startedAt":"2026-07-10T16:24:50.091730095Z","tariffSnapshot":{"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}}
```
(HTTP 201 — the connector is now OCCUPIED, the tariff is stored on the session)

Stop it with 12.5 kWh delivered:

```
$ curl -s -X POST http://localhost:8082/sessions/100/stop \
    -H 'Content-Type: application/json' -d '{"energyKwh":12.5}'

{"sessionId":100,"status":"COMPLETED","startedAt":"2026-07-10T16:24:50.091730Z","endedAt":"2026-07-10T16:24:50.181452095Z","energyKwh":12.5,"cost":108.25,"currency":"TRY","walletBalanceAfter":391.75}
```
(HTTP 200 — cost 12.5 × 8.50 + 2.00 = 108.25, wallet 500.00 − 108.25 = 391.75, connector released)

Stop it again — the guard rejects it, nothing is charged twice:

```
$ curl -s -X POST http://localhost:8082/sessions/100/stop \
    -H 'Content-Type: application/json' -d '{"energyKwh":12.5}'

{"error":"SESSION_NOT_ACTIVE","message":"Session 100 is not ACTIVE"}
```
(HTTP 409 — no second debit, no state change)

The full transcript — second tariff, restart-persistence proof, and the emitted `SessionCompleted` log event — is in [docs/walkthrough-transcript.md](docs/walkthrough-transcript.md).

## Endpoints

| Method | Path | Service | Purpose | Error codes |
|---|---|---|---|---|
| GET | `/connectors/{id}` | station :8081 | Connector details incl. current tariff | 404 `CONNECTOR_NOT_FOUND` |
| GET | `/stations/{id}/connectors` | station :8081 | All connectors of a station | 404 `STATION_NOT_FOUND` |
| POST | `/connectors/{id}/occupy` | station :8081 | Internal — called by session-service on start | 404 `CONNECTOR_NOT_FOUND`, 409 `CONNECTOR_OCCUPIED` |
| POST | `/connectors/{id}/release` | station :8081 | Internal — called by session-service on stop; idempotent (releasing an AVAILABLE connector is a 200 no-op) | 404 `CONNECTOR_NOT_FOUND` |
| POST | `/sessions` | session :8082 | Start a session; snapshots the tariff onto it | 400 `VALIDATION_ERROR`, 404 `USER_NOT_FOUND` / `CONNECTOR_NOT_FOUND`, 409 `CONNECTOR_OCCUPIED`, 503 `DEPENDENCY_UNAVAILABLE` |
| POST | `/sessions/{id}/stop` | session :8082 | Stop, bill from the snapshot, debit the wallet | 400 `VALIDATION_ERROR`, 404 `SESSION_NOT_FOUND`, 409 `SESSION_NOT_ACTIVE` |
| GET | `/sessions/{id}` | session :8082 | Session details / receipt | 404 `SESSION_NOT_FOUND` |
| GET | `/users/{userId}/sessions` | session :8082 | All sessions of a user | 404 `USER_NOT_FOUND` |
| GET | `/health` | both | Health with liveness/readiness groups (subpaths `/health/liveness`, `/health/readiness`) | — |

Every error uses the same body shape: `{"error":"<CODE>","message":"..."}`. Unknown paths return 404 `NOT_FOUND`, wrong HTTP methods 405 `METHOD_NOT_ALLOWED`, and unexpected failures a stack-trace-free 500 `INTERNAL_ERROR`.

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

24 tests across both services: the cost-calculation worked example plus a HALF_UP rounding proof (pure unit tests), the full start→stop lifecycle against a real Postgres, the guard paths (occupied start, double stop, unknown ids, invalid bodies, station-service down → 503), and one real concurrency test — two parallel stops on the same session end with exactly one winner, one charge, one release.

## Configuration

Everything is configured via environment variables; compose supplies dev defaults, `.env.example` documents them.

| Variable | Default | Purpose |
|---|---|---|
| `POSTGRES_USER` | `chargesquare` | Postgres container superuser |
| `POSTGRES_PASSWORD` | `chargesquare` | Postgres container password (change beyond local dev) |
| `POSTGRES_DB` | `chargesquare` | Database name |
| `DB_URL` | `jdbc:postgresql://postgres:5432/chargesquare` | JDBC URL the services connect with |
| `DB_USER` | `chargesquare` | DB user the services connect with |
| `DB_PASSWORD` | `chargesquare` | DB password the services connect with |
| `STATION_SERVICE_PORT` | `8081` | Host port for station-service |
| `SESSION_SERVICE_PORT` | `8082` | Host port for session-service |
| `STATION_SERVICE_URL` | `http://station-service:8081` | Base URL session-service uses to call station-service |

## Kubernetes & CI

`k8s/` holds plain manifests: a Deployment + Service for Postgres and for each app, a ConfigMap for the non-secret config (DB URL, station URL) and a placeholder Secret for DB credentials. They were validated with `kubectl apply --dry-run=client` and a server-side dry-run against a throwaway kind cluster; no long-lived cluster was run, which the case study explicitly allows. Probes use the split health groups — liveness at `/health/liveness`, readiness at `/health/readiness` — so a hung JVM is restarted while a pod that merely lost a dependency is only pulled out of traffic.

CI (GitHub Actions) runs on every push and pull request: `./mvnw verify` for both services in a matrix (Testcontainers uses the runner's Docker daemon), then builds both Docker images. Images are not pushed and nothing is deployed — deliberate, since the exercise has no registry or target environment.

## Assumptions

- `energyKwh` is client-reported in the stop request — the brief's simulated meter; a real system would read it from the charge point.
- Single currency: everything is TRY, and the wallet's currency is never compared against the tariff's.
- Wallet balances may go negative: the energy is already physically delivered, so a stop is never rejected for insufficient funds (reasoning in [DESIGN.md](DESIGN.md)).
- The internal occupy/release endpoints are unauthenticated in Stage 1; Stage 2 adds authentication and role checks.
- The seed data (station 1, connectors 10 and 11, user 7 with 500.00 TRY) is the fixed demo baseline used by the docs and tests.

## Time spent & what I'd do next

About 8 hours across several evenings.

Next, in rough order:

- Stage 2: a login endpoint issuing a JWT, role enforcement on both services, and a small React panel.
- Idempotent stop: an `Idempotency-Key` so a retried stop returns the original receipt instead of a 409 (see [DESIGN.md](DESIGN.md)).
- A wallet top-up endpoint — currently the balance only moves down and is only visible on the stop receipt.
- Splitting the wallet out of session-service; the `WalletService` interface is the prepared seam.
- OpenAPI (springdoc) for browsable API docs.
