# Design notes

## Decisions

- **Java 21 + Spring Boot 3.5.** The company's house stack, and the stack where I write the most idiomatic code — no novelty risk in a timed exercise.
- **Single PostgreSQL, schema-per-service (`station` / `session`).** Ownership boundaries without a second database instance: no cross-schema joins or foreign keys, and each service's Flyway creates and migrates only its own schema, so a later physical split is a connection-string change, not a redesign. The schema builds from scratch on an empty volume and data survives restarts (both proven in [docs/walkthrough-transcript.md](docs/walkthrough-transcript.md)).
- **Wallet inside session-service, behind a `WalletService` interface.** The brief's recommended default; the interface keeps a later split-out cheap without paying the distributed-transaction cost now.
- **Service communication.** session → station is synchronous REST (required) with a 2s connect/read timeout. Wallet settlement is an in-process call inside the same DB transaction as marking the session COMPLETED — atomicity for free: a completed-but-unbilled session cannot exist. After a successful stop we log one JSON `SessionCompleted` event — the event shape without a broker, which would be over-engineering at this size.
- **Tariff snapshotted at start.** The driver pays the price they saw when plugging in, and the stop path never depends on station-service being reachable for pricing.
- **Insufficient balance: allow the wallet to go negative.** The energy is already physically delivered; rejecting the stop would strand the connector OCCUPIED and the session unbillable. Real eMSPs treat this as debt to collect, not a reason to fail the stop.
- **Dependency down: fail fast.** 2s timeouts, 503 `DEPENDENCY_UNAVAILABLE`, nothing persisted. Retries without idempotency risk duplicate occupy calls, and idempotency machinery is explicitly out of scope — so no retries, no fallbacks.
- **Monorepo.** One clone and one `docker compose up` for the reviewer. The cost — coupled versioning and CI — is irrelevant at this size.

## Correctness mechanics worth a reviewer's attention

- **Race-safe conditional UPDATEs.** Occupy is `UPDATE … SET status='OCCUPIED' WHERE id=? AND status='AVAILABLE'`; completing a session is `UPDATE … SET status='COMPLETED' WHERE id=? AND status='ACTIVE'`. Zero rows updated means a clean 409. Under real concurrency exactly one caller wins — covered by an integration test firing two parallel stops at one session (one 200, one 409, one debit, one release).
- **Settlement transaction boundary.** Completing the session and debiting the wallet happen in one `@Transactional` method (on a separate bean, so the proxy boundary is real and not silently skipped by a this-call).
- **Connector release runs after that transaction commits, deliberately.** An HTTP call inside a DB transaction would hold the connection hostage to network latency. If release then fails, money and session state are already correct and consistent — the connector is stuck OCCUPIED, which is exactly the recoverable scenario discussed below. A failed release never fails the stop.
- **Release is idempotent by construction** — an unconditional `UPDATE … SET status='AVAILABLE'`, so releasing an already-available connector is a 200 no-op and retrying cleanup is always safe.

## Idempotent retries

Suppose the app sends a stop, the response is lost on the network, and the client retries. The naive failure is a double charge: both executions compute the cost and debit the wallet. Our state guard already prevents that — completing a session is a conditional UPDATE that only matches an ACTIVE row, and the wallet debit lives in the same transaction, so the retry matches zero rows and gets a clean 409 `SESSION_NOT_ACTIVE` with no second debit; the concurrent double-stop test proves exactly this. What the guard does not give the client is certainty: a 409 alone cannot distinguish "my earlier stop actually worked" from "someone else stopped this session", so the client still doesn't know whether it was charged. A true idempotent no-op adds an `Idempotency-Key` column with a unique constraint; a retry carrying the same key gets back the original receipt with a 200 instead of a 409. The 409 protects the money, but returning the original receipt is what actually resolves the client's uncertainty — so the key approach is what production would choose, and it is now implemented here (stretch): a stop may carry an optional `Idempotency-Key`, a retry of the same completed stop with the same key replays the stored receipt as a 200 with no second debit, and a different or missing key still gets the 409.

## Stuck connectors and partial failure

A connector can get stuck OCCUPIED here in two ways. On the start path, the occupy call succeeds and the local session insert then fails; we compensate with a best-effort release, and if that release also fails (say station-service just went down) the connector stays OCCUPIED with no session — logged at WARN. On the stop path, release runs after the billing transaction commits, and if it fails the session is COMPLETED and the money is correct, but the connector stays OCCUPIED — logged at ERROR. We chose compensation plus idempotent release plus loud logs over automated recovery: automation needs schedulers, thresholds and cross-service reconciliation that are explicitly out of scope, while the failure itself is rare, visible in the logs, and trivially fixable by hand because release is idempotent — an operator can simply call it. In production, recovery would be a periodic reconciliation job that lists OCCUPIED connectors, checks them against ACTIVE sessions, and releases orphans older than a threshold; an alternative is station-side heartbeat timeouts that free a connector when no vehicle is drawing power. The trade-off is eagerness: a job that reconciles too aggressively can release a connector that is genuinely mid-charge, so the session table must be the source of truth and the orphan threshold generous.

## Known gaps / unfinished

(Authentication and RBAC were a Stage-1 gap here; Stage 2 closed it. The idempotency-key stop, a wallet top-up endpoint, a cross-service e2e test and OpenAPI docs were stretch gaps; step 11 closed them — see [SECURITY.md](SECURITY.md) and the README.)

- Single currency (TRY) assumed everywhere.
- The domain audit log lines do not yet carry the acting user's identity (the plan is in [SECURITY.md](SECURITY.md)).
