# ChargeSquare Case Study — Project Memory

Take-home for a Junior Backend Developer role. Goal: one clean, correct slice of an EV-charging backend. Graders explicitly reward small-and-correct and PENALIZE over-engineering. When in doubt: simpler.

## Architecture (decided — do not change)
- Two services + one PostgreSQL instance.
  - station-service (port 8081): owns stations, connectors, tariffs. Reads + internal occupy/release. Deliberately simple.
  - session-service (port 8082): owns users, wallets, sessions; start/stop lifecycle; cost calculation; wallet settlement. The wallet is a module INSIDE session-service, behind a `WalletService` interface (a later stretch step may split it out — design for that, don't do it).
- Single Postgres, schema-per-service: schema `station` and schema `session`. No cross-schema joins, no cross-schema foreign keys. Each service touches only its own schema. Each service's Flyway creates and owns its schema (flyway schemas + createSchemas: true). No manual DB init scripts.
- Cross-service communication: session-service → station-service over real HTTP (RestClient). Connect + read timeout 2s. Expected and unexpected downstream/transport failures become 503 DEPENDENCY_UNAVAILABLE. A start failure changes nothing; stop settlement may already be committed with retryable connector cleanup pending. No automatic backoff loop or fallback.

## Stack (decided)
Java 21, Spring Boot 3.5.x, Maven (wrapper committed), spring-data-jpa + Flyway migrations, PostgreSQL 16, springdoc-openapi 2.8.6 (built, step 11), JUnit 5. Stage 2: JWT (HS256, jjwt), React + Vite panel.

## Domain rules (the graded core — never violate)
- Connector status: AVAILABLE | OCCUPIED. Session status: ACTIVE | COMPLETED.
- Naming is `occupy`/`release` (NOT `reserve` — RESERVED is a different, out-of-scope concept).
- Release is IDEMPOTENT: releasing an already-AVAILABLE connector returns 200 unchanged (release is cleanup on the stop path — failing it could strand a connector OCCUPIED forever, and repeating it is harmless).
- Tariff is SNAPSHOTTED at session start (pricePerKwh, startFee, currency stored on the session). Stop prices from the snapshot only — never re-reads the tariff.
- cost = energyKwh × pricePerKwh + startFee. Money is BigDecimal end to end, final cost scale 2, RoundingMode.HALF_UP. NEVER float/double for money. DB columns NUMERIC.
- Wallet settlement on stop: debit wallet inside the SAME DB transaction as marking the session COMPLETED (atomic). Insufficient balance policy: ALLOW the balance to go negative on stop (energy is already physically delivered; rejecting would strand the connector OCCUPIED), but a strictly NEGATIVE balance BLOCKS the next start → 409 INSUFFICIENT_BALANCE ("pay your debt from the previous session"); zero may start. The guard runs before any station call (a rejected start never touches the connector) and is a plain read, not serialized against a racing stop. Recovery: ADMIN wallet top-up. Documented decision (step 13).
- Lifecycle guards (all return the standard error body):
  - start on unknown connector → 404 CONNECTOR_NOT_FOUND, no session created
  - start on OCCUPIED connector → 409 CONNECTOR_OCCUPIED, no session created
  - start while the user's wallet is negative → 409 INSUFFICIENT_BALANCE, no session created, connector untouched
  - stop non-ACTIVE / stop twice → 409 SESSION_NOT_ACTIVE, no double charge, no state change
  - missing/invalid fields (no userId, missing or negative energyKwh) → 400 VALIDATION_ERROR
  - connector status must always end consistent with session state
- Stop settlement persists `connector_release_pending=true`, then releases the connector. Cleanup locks the session row and clears the marker only after a successful idempotent station call; failure returns 503 with billing committed once and cleanup available on retry.
- Idempotent stop (stretch, built): POST /sessions/{id}/stop takes an OPTIONAL Idempotency-Key header (non-blank, ≤ 100 chars; invalid → 400 VALIDATION_ERROR). Key + wallet_balance_after are persisted in the settlement transaction. Retrying a COMPLETED session first repairs pending release; the SAME key then returns 200 with the original stored receipt and no second debit. A DIFFERENT or missing key returns 409 SESSION_NOT_ACTIVE after any pending cleanup succeeds. A key already used by ANOTHER session → 400 (partial unique index). No header otherwise keeps the pre-key behavior.
- After a successful stop, log (log-only, no broker) one JSON domain event:
  {"event":"SessionCompleted","sessionId":...,"userId":...,"connectorId":...,"energyKwh":...,"cost":...,"occurredAt":"..."}
- Log key actions: session started, session stopped, cost charged, wallet debited.

## API error contract (identical in both services)
{ "error": "<CODE>", "message": "<human readable>" }
Codes: CONNECTOR_NOT_FOUND, CONNECTOR_OCCUPIED, STATION_NOT_FOUND, USER_NOT_FOUND, SESSION_NOT_FOUND, SESSION_NOT_ACTIVE, INSUFFICIENT_BALANCE (409, start blocked while the wallet is negative), VALIDATION_ERROR, DEPENDENCY_UNAVAILABLE, INTERNAL_ERROR (500 catch-all for unexpected errors only, no stack traces in the body), NOT_FOUND (unknown URL path), METHOD_NOT_ALLOWED (405, wrong HTTP method on a known path), UNAUTHORIZED (401, missing/invalid/expired token — also what garbage tokens get, never a 500), FORBIDDEN (403, authenticated but lacking the required role), INVALID_CREDENTIALS (401, login with unknown user or wrong password — same message for both, no user enumeration). Success codes: 201 for creates, 200 otherwise. A driver must never see a raw 500 on an expected error case.

## Canonical seed data (keep consistent across seeds, tests, README)
- Station 1 "Kadıköy Hub".
- Tariff 5: pricePerKwh 8.50, startFee 2.00, currency TRY. Tariff 6: pricePerKwh 5.75, startFee 0.00, TRY.
- Connector 10: station 1, CCS2-DC 60kW, tariff 5, AVAILABLE. Connector 11: station 1, Type2-AC 22kW, tariff 6, AVAILABLE.
- User 7 with wallet balance 500.00 TRY.
- Worked example (also the canonical unit test): stop session on connector 10 with 12.5 kWh → cost 108.25 → wallet 500.00 − 108.25 = 391.75.
- Additive panel-demo seeds (step 14, separate migrations, canonical rows untouched): station 2 "Ataşehir Depot" with connectors 12 (CCS2-DC 120kW, tariff 5) and 13 (Type2-AC 11kW, tariff 6); users 8 "Ayşe Yılmaz" (250.00 TRY) and 9 "Mehmet Kaya" (−75.50 TRY — in debt on purpose to demo the INSUFFICIENT_BALANCE start block + top-up recovery).

## Config & secrets
Everything via environment variables (12-factor): ports, DB URL/user/password, downstream service URLs, seed defaults. `.env.example` is committed with placeholders; `scripts/dev-up.sh` generates a private real `.env`, which is gitignored. No usable secrets in code, compose, or k8s manifests; Kubernetes Secrets are created out of band.

## Out of scope — NEVER build (write a DESIGN.md paragraph instead if relevant)
Caching layers, message brokers, sagas, retry/backoff machinery, idempotency infrastructure beyond the key-based idempotent stop (built in step 11 — no generic middleware/store on top of it), service mesh, rate limiting, exactly-once delivery, OAuth/refresh tokens, real user store, HPA/ingress.

## Testing philosophy
Few, meaningful tests: the cost-calculation worked example, the start→stop lifecycle, at least one invalid case (occupied start, double stop). One good integration-style test beats many trivial ones. No coverage chasing.

## Code conventions
Constructor injection only; Java records for DTOs; small focused methods; package-by-feature (e.g. `connector`, `session`, `wallet`); explicit names over abbreviations; no dead code; conventional commits (feat:, test:, docs:, chore:, ci:).

## Roadmap (update the checkbox at the END of every session)
- [x] 1. Skeleton: repo layout, CLAUDE.md, two bootable services with /health, Postgres in compose, .env.example
- [x] 2. station-service: schema+seed (Flyway), GET /connectors/{id}, GET /stations/{id}/connectors, internal POST occupy/release with 409 guard, error handler, tests
- [x] 3. session-service: schema+seed, POST /sessions start flow with real Station call, tariff snapshot, guards (404/409/400), fail-fast 503
- [x] 4. session-service: POST /sessions/{id}/stop (guards, BigDecimal cost, transactional wallet debit, release connector), GET reads, SessionCompleted log event
- [x] 5. Full test suite + validation sweep + restart-persistence check
- [x] 6. Infra: final Dockerfiles/compose polish, k8s manifests + ConfigMap (dry-run validated), GitHub Actions CI (build → test → docker build)
- [x] 7. README.md + DESIGN.md (decisions, trade-offs, the two required prose paragraphs: idempotent retries, stuck-connector recovery)
- [x] 8. Stage 2 backend: login endpoint issuing HS256 JWT, seeded ADMIN/VIEWER demo users, 401/403 enforcement on both services, protect internal occupy/release, CORS
- [x] 9. Stage 2 panel: React+Vite, 4 screens (login, stations/connectors, sessions+receipt, role-gated admin force-stop), in-memory token, loading/error states
  - 10.5: second gated write — ADMIN start-session on the Stations screen (inline userId form on AVAILABLE rows) so the panel drives the full start → stop flow without curl
- [x] 10. SECURITY.md + auth env wiring in compose/k8s + README update
- [x] 11. Stretch — all four landed: key-based idempotent stop (stored receipt replay), ADMIN wallet top-up, cross-service e2e script (scripts/e2e.sh, dedicated CI job), OpenAPI via springdoc 2.8.6 on both services (swagger-ui + /v3/api-docs permitAll) (~~k8s probes~~ — done in step 6 with the manifests)
- [x] 12. Final audit against the case study's acceptance checklist, clean-clone test, "time spent / what I'd do next" note — PROJECT COMPLETE: all §3.9 criteria verified on a virgin clone (46 tests at that checkpoint, e2e, panel build all green), submission notes in README, ~10h total
- [x] 13. Wallet debt gate (policy change adopting TEST_CASES.md §0): negative balance blocks start with 409 INSUFFICIENT_BALANCE, panel wallet top-up card on the Stations screen, 3 new integration tests + e2e debt/top-up/retry flow, docs updated — test-case results now 66/66
- [x] 14. Panel v2: Users tab, station list→detail, client-side filters/sorting on all three tabs, GET /users + GET /stations, additive demo seeds (users 8/9, station 2), 2 new integration tests (51 at that checkpoint; 53 after the review fixes), DESIGN.md filtering rationale. Follow-up polish: top-up became an inline per-row "Add balance" action on the Users table, connector rows click through to that connector's session history (connector filter on Sessions), bidirectional cost/energy/balance sorts

## Stage 2 decisions (for later sessions)
Auth module lives inside session-service (it owns users). JWT HS256 with shared secret from env (trade-off vs RS256 noted in SECURITY.md). Role travels in the token claim. Panel keeps the token in memory only (XSS-safer; page refresh logs out — accepted and documented). Roles: VIEWER (read-only), ADMIN (+ start/stop sessions, top up wallet). Internal occupy/release additionally requires ADMIN (service-to-service). The internal path forwards the caller's bearer token (RestClient interceptor copying the Authorization header from the current request); an internal action outside a request context would need a minted service token — SECURITY.md trade-off. Panel users live in session.panel_users (separate from drivers in session.users); demo seeds admin/admin123 and viewer/viewer123 with committed BCrypt hashes.

## Stage 2 panel (step 9, built; reshaped in step 14)
/panel: Vite + React (JavaScript), zero runtime deps beyond react/react-dom, no router (component-state navigation), plain CSS in src/styles.css. Base URLs default to localhost:8082/8081, overridable via VITE_SESSION_API / VITE_STATION_API (panel/.env.example). Run: `npm run dev` (port 5173 — matches the compose CORS default). Backend additions for the panel: GET /sessions (all sessions, id DESC), GET /users (users + wallet balances, step 14) on session-service; GET /stations (stations + connector counts, step 14) on station-service — all any-authenticated-role reads. Step 14 shape — three tabs: Stations (station list → station detail with connectors, inline ADMIN start-session, "View session history" jump for the station, connector row click → that connector's session history; both tables carry lifetime total-energy/total-cost columns summed client-side from GET /sessions in derive.js — no backend aggregates across the schema boundary — sortable both directions, degrading to "—" if session-service is down), Sessions (status/driver/connector/station filters, age sort plus cost/energy in both directions with ACTIVE-null rows always last, derived Station column via a client-side connectorId→station map — sessions store no station_id), Users (balances with negatives highlighted, debt filter, balance sort both directions, click-through to that user's sessions; the ADMIN wallet top-up is an inline per-row "Add balance" action on the table — amount input → new balance, list refreshes). All filtering/sorting is client-side over the fetched arrays (DESIGN.md paragraph explains why). Pre-set filters travel via App.jsx view state (`{screen:'sessions', filter:{userId|stationId}}`); the Sessions screen is remounted via a key when the filter changes.
