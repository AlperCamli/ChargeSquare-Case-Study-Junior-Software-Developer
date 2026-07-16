# TEST_CASES.md — Black-Box Run Results

Results of executing the externally provided `TEST_CASES.md` suite against this repository, recorded 2026-07-11.

> **Historical-run note (2026-07-16):** this document preserves the observed 2026-07-11 black-box run. The later review fixes supersede XS-03/XS-04: a station failure during stop now commits billing once, records `connector_release_pending`, and returns 503; a later stop retry repairs the idempotent release, with a matching `Idempotency-Key` replaying the original 200 receipt. Current integration tests cover that behavior, but the original 66-case harness was not re-run for this documentation update.

**Method.** Pure black-box: every check went over real HTTP against the compose stack (`docker compose up --build` from a clean volume), authenticated with the seeded `admin` JWT. Test preconditions the API cannot produce (specific wallet balances, alternate tariff prices) were set with SQL against the running Postgres container and restored afterwards. **No application source was changed.** Sub-checks that TEST_CASES.md phrases as "pick one and document it" were asserted against this repository's documented choice.

**Summary: 66 test cases — 66 PASS, 0 FAIL** (after the follow-up policy change below; the original run scored 63/3).

The original run's three failures shared a single root cause: TEST_CASES.md §0 assumes a wallet policy whose second half — *"a user whose wallet balance is negative cannot start a new session"* — this project had deliberately decided the **opposite** way. That policy has since been **adopted** (same day, 2026-07-11): a strictly negative balance now blocks the next start with 409 `INSUFFICIENT_BALANCE` ("pay your debt from the previous session"), checked before any station call so a rejected start never touches the connector; zero may still start, and a stop is still never rejected. SS-12, SS-14 and WAL-02 were re-verified black-box against the rebuilt compose stack (the debt was produced through the API itself — a large stop — rather than SQL), and the recovery (admin top-up → retry start succeeds) is asserted in the same run. README, DESIGN.md and `scripts/e2e.sh` were updated with the policy. See [Divergences](#divergences--documented-choices) below.

---

## 1. Health & Ops

| ID | Check | Observed | Result |
|---|---|---|---|
| OPS-01 | Station service health | `GET /health` → 200 `{"status":"UP",...}` | PASS |
| OPS-02 | Session service health | `GET /health` → 200 `{"status":"UP",...}` | PASS |
| OPS-03 | Config from env, nothing hardcoded | `STATION_SERVICE_URL` overridden to a dead port via env → start returns 503 `DEPENDENCY_UNAVAILABLE`; default restored → 201 | PASS |
| OPS-04 | Persistence across restart | ACTIVE session survived `docker compose restart` unchanged | PASS |
| OPS-05 | Schema from clean checkout | `docker compose down -v && up` → Flyway rebuilt both schemas, seed present (2 AVAILABLE connectors), full flow worked | PASS |

## 2. Station Service — Reads & occupy/release

| ID | Check | Observed | Result |
|---|---|---|---|
| STA-01 | `GET /connectors/10` shape | 200; connectorId, stationId, `AVAILABLE`, nested tariff (8.50 / 2.00 / TRY) | PASS |
| STA-02 | Read while occupied | 200; `OCCUPIED` | PASS |
| STA-03 | Unknown connector | 404 `CONNECTOR_NOT_FOUND` | PASS |
| STA-04 | Malformed id `/connectors/abc` | 400 `VALIDATION_ERROR`, standard body — no raw 500 | PASS |
| STA-05 | `GET /stations/1/connectors` | 200; 2 connectors, each with status + tariff | PASS |
| STA-06 | List with one occupied | 10 `OCCUPIED`, 11 `AVAILABLE` | PASS |
| STA-07 | Unknown station | 404 `STATION_NOT_FOUND` (this repo's documented choice) | PASS |
| STA-08 | Occupy AVAILABLE | 200 `OCCUPIED` | PASS |
| STA-09 | Occupy already-OCCUPIED | 409 `CONNECTOR_OCCUPIED`, status unchanged | PASS |
| STA-10 | Release OCCUPIED | 200 `AVAILABLE` | PASS |
| STA-11 | Release already-AVAILABLE | Idempotent 200 no-op (this repo's documented choice) | PASS |
| STA-12 | Occupy unknown connector | 404 | PASS |

## 3. Session Service — START

| ID | Check | Observed | Result |
|---|---|---|---|
| SS-01 | Happy-path start | 201; sessionId 100, `ACTIVE`, ISO-8601 `startedAt`, tariff snapshot 8.50/2.00/TRY | PASS |
| SS-02 | Connector consistent after start | `GET /connectors/10` → `OCCUPIED` | PASS |
| SS-03 | Tariff snapshot is real | Price changed 8.50 → 99.00 in DB mid-session; stop with 10 kWh billed **87.00** from the snapshot, not 992.00 | PASS |
| SS-04 | Missing userId | 400 `VALIDATION_ERROR` | PASS |
| SS-05 | Missing connectorId | 400 `VALIDATION_ERROR` | PASS |
| SS-06 | Empty body | 400 `VALIDATION_ERROR` | PASS |
| SS-07 | Wrong types / malformed JSON | Both → 400, standard body, no 500 | PASS |
| SS-08 | Unknown connector | 404 `CONNECTOR_NOT_FOUND`; zero session rows created (verified in DB) | PASS |
| SS-09 | Start on OCCUPIED | 409 `CONNECTOR_OCCUPIED`; no session created; existing session unaffected | PASS |
| SS-10 | Unknown user | 404 `USER_NOT_FOUND` (documented choice); connector stayed `AVAILABLE` | PASS |
| SS-11 | No failed start leaks state | After SS-04..SS-10: connector `AVAILABLE`, zero sessions | PASS |
| SS-12 | Negative balance blocks start | Re-run after the policy change: 409 `INSUFFICIENT_BALANCE`, standard body, zero session rows | PASS |
| SS-13 | Balance exactly 0.00 may start | 201 (zero is not negative) | PASS |
| SS-14 | Connector untouched by rejected start | Re-run after the policy change: connector stayed `AVAILABLE` — the guard runs before any station call | PASS |
| SS-15 | Start works after balance restored | Top-up via API, then 201 | PASS |

## 4. Session Service — STOP

| ID | Check | Observed | Result |
|---|---|---|---|
| ST-01 | Worked example | 12.5 kWh → 200 `COMPLETED`, cost **108.25**, `walletBalanceAfter` **391.75**, `endedAt` set | PASS |
| ST-02 | Connector released | `AVAILABLE` after stop | PASS |
| ST-03 | Balance persisted | 391.75 in the wallets table | PASS |
| ST-04 | `energyKwh: 0` | 400 `VALIDATION_ERROR` — the file's sanctioned alternative (this API treats 0 as invalid: "must be greater than 0") | PASS |
| ST-05 | Rounding, no drift | 3 × 0.07 → cost exactly `0.21` on the wire | PASS |
| ST-06 | Half-cent HALF_UP | 1.001 × 8.50 = 8.5085 → `8.51` | PASS |
| ST-07 | Float-trap values | 3 × 0.1 → exactly `0.30`, not 0.30000000000000004 | PASS |
| ST-08 | Large value | 100 000 kWh → `850002.00`, no overflow; balance driven to −849 813.20 | PASS |
| ST-09 | High-precision input | 12.3456789 → clean 400: precision capped at 3 decimal places — the file's sanctioned alternative ("rejected with 400 if you cap precision") | PASS |
| ST-10 | Stop unknown session | 404 `SESSION_NOT_FOUND` | PASS |
| ST-11 | Stop a COMPLETED session | 409 `SESSION_NOT_ACTIVE`; wallet, stored cost and connector all verified unchanged | PASS |
| ST-12 | Negative energy | 400; session stayed `ACTIVE`, connector `OCCUPIED`, wallet untouched | PASS |
| ST-13 | Missing energyKwh | 400 `VALIDATION_ERROR` | PASS |
| ST-14 | String energyKwh | 400, not a 500 | PASS |
| ST-15 | Stop-twice sequence | 200 then 409; wallet debited exactly once | PASS |

## 5. Wallet — Negative Balance Behaviour

| ID | Check | Observed | Result |
|---|---|---|---|
| WAL-01 | Stop drives balance negative | Balance seeded 50.00; stop cost 108.25 → 200, `walletBalanceAfter` **−58.25**, connector released — the stop is never rejected | PASS |
| WAL-02 | Negative balance blocks next start | Re-run after the policy change: 409 `INSUFFICIENT_BALANCE` at balance −460.25 | PASS |
| WAL-03 | Reads work with negative balance | Session and history reads → 200 | PASS |
| WAL-04 | Can always stop an existing session | Stops succeeded at −58.25, balance went further negative (−74.50) | PASS |
| WAL-05 | Exact-zero landing | Balance 108.25, cost 108.25 → `walletBalanceAfter` exactly `0.00` | PASS |
| WAL-06 | Recovery path | `POST /users/7/wallet/topup` → balance back above zero, blocked start retried → 201 | PASS |

## 6. Reads — Sessions

| ID | Check | Observed | Result |
|---|---|---|---|
| RD-01 | COMPLETED receipt shape | status, startedAt, endedAt, energyKwh, cost all present; currency carried inside `tariffSnapshot` rather than top-level | PASS |
| RD-02 | ACTIVE read | `ACTIVE`, `endedAt`/`cost` null | PASS |
| RD-03 | Unknown session | 404 `SESSION_NOT_FOUND` | PASS |
| RD-04 | User history | Contains the ACTIVE and COMPLETED sessions with correct fields; API count matches the DB (precondition adapted: the single seeded user accumulates sessions across the run) | PASS |
| RD-05 | User with no sessions / unknown user | Fresh DB: `GET /users/7/sessions` → 200 `[]`; unknown user → 404 `USER_NOT_FOUND` (documented choice) | PASS |

## 7. Cross-Service & Dependency-Down

| ID | Check | Observed | Result |
|---|---|---|---|
| XS-01 | Real network call on start | station-service logs show `connector 10 occupied` — not an in-process shortcut | PASS |
| XS-02 | Station down at start | 503 `DEPENDENCY_UNAVAILABLE`, standard body, zero sessions created | PASS |
| XS-03 | Station down at stop | Historical observation: stop → 200, billed exactly once (19.00), session `COMPLETED`, wallet consistent; this behavior is superseded by the 2026-07-16 note above | PASS (historical) |
| XS-04 | Consistency after recovery | Historical observation: manual idempotent release restored the connector; automatic retryable cleanup now supersedes this behavior | PASS (historical) |

## 8. Concurrency

| ID | Check | Observed | Result |
|---|---|---|---|
| CC-01 | Parallel starts, one connector | Exactly one 201 + one 409; exactly one session row | PASS |
| CC-02 | Parallel stops, one session | Exactly one 200 + one 409; wallet debited exactly once (470.50 → 362.25) | PASS |

## 9. Logging & Error-Body Consistency

| ID | Check | Observed | Result |
|---|---|---|---|
| LOG-01 | Key-action log lines | `session started`, `wallet debited`, `session stopped` and the `SessionCompleted` JSON event all present | PASS |
| ERR-01 | Error body consistency | Every 4xx/5xx produced across the entire run carried the `{"error","message"}` shape; no stack traces, no raw 500s | PASS |

---

## Divergences & documented choices

**The original run's 3 failures were one deliberate policy difference, since resolved by adopting the file's policy.** TEST_CASES.md §0 prescribes blocking new starts while the wallet is negative (SS-12/SS-14/WAL-02); this project had documented the opposite ("balance never gates a start"). On 2026-07-11 the guard was added exactly as the file prescribes — a balance check in the start flow before any station call, returning 409 `INSUFFICIENT_BALANCE` with a message telling the driver to pay the debt from the previous session first — and the documented policy (README "Assumptions", DESIGN.md, CLAUDE.md) was changed with it. The stop side is unchanged: a stop is never refused and may drive the balance negative. The three checks were re-executed black-box against the rebuilt stack and now pass; the debt → blocked start → top-up → successful retry sequence is also asserted on every CI run by `scripts/e2e.sh`.

**Passes that used a branch the file explicitly sanctions:**

- **ST-04** — `energyKwh: 0` is treated as invalid (400, "must be greater than 0") rather than billed as start-fee-only.
- **ST-09** — energy input precision is capped at 3 decimal places; beyond that the API returns a clean 400 instead of silently rounding.
- **STA-07 / SS-10 / RD-05** — unknown station/user return 404 with the standard body (the documented choice over empty-list responses).
- **STA-11** — release is idempotent by design: releasing an AVAILABLE connector is a 200 no-op.
- **XS-04 (historical)** — the recorded run used an operator-triggered idempotent release. Since 2026-07-16, the session records pending cleanup, returns 503, and retries the release on the next stop request instead.

**Run notes.** Session ids start at 100 on a fresh database, matching the file's smoke script. The RD-04 precondition ("exactly 2 sessions") was adapted because the run shares one seeded user; the assertion instead verified both states and cross-checked the API against the database. The suite itself lives outside the repository (test harness script); this document records the outcome.
