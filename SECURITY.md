# Security notes

How Stage 2 protects this system, the trade-offs chosen, and what we would build next. Companion to [DESIGN.md](DESIGN.md); every claim here is true of this repository.

## Authentication

`POST /auth/login` (session-service — it owns users) checks the submitted password against BCrypt hashes stored in `session.panel_users` and, on success, issues an HS256-signed JWT with claims `sub` (username) and `role`, expiring after `JWT_EXPIRY_MINUTES` (default 60). Clients carry it as `Authorization: Bearer <token>`; each service verifies signature and expiry independently, so authentication adds no shared state and no extra network hop. The two demo users from the brief (`admin`/`admin123`, `viewer`/`viewer123`) are seeded by Flyway with committed BCrypt hashes — acceptable only because these are documented demo credentials; real hashes would never be committed. Unknown username and wrong password return the identical response (401 `INVALID_CREDENTIALS`, "Invalid username or password"), so login cannot be used to enumerate valid usernames.

## Role capabilities

| Capability | VIEWER | ADMIN |
|---|---|---|
| Log in | ✔ | ✔ |
| List stations & connectors | ✔ | ✔ |
| List sessions / view a receipt | ✔ | ✔ |
| Start / stop a session | — | ✔ |
| Top up a wallet | — | ✔ |
| Internal occupy/release (service-to-service) | — | ✔ (forwarded admin token) |

## How the APIs are protected

Both services run a stateless Spring Security filter chain: no cookies, no server session — which is also why CSRF protection is disabled; there is no ambient credential a cross-site request could ride on. The open paths are exactly `/auth/login` (session-service), `/health/**` on both (the k8s liveness/readiness probes depend on it), and the OpenAPI docs paths (`/v3/api-docs/**`, `/swagger-ui/**`) on both — the docs describe no secrets here; a real deployment might gate them. Everything else is 401 `UNAUTHORIZED` without a valid token — a garbage or expired token gets the same clean 401, never a 500 — and the write endpoints (`POST /sessions`, `POST /sessions/{id}/stop`, the wallet top-up, occupy/release) are 403 `FORBIDDEN` for an authenticated non-ADMIN. Enforcement is entirely server-side: the panel showing a viewer disabled start/stop buttons is UX, not security.

## Token validation across services: shared HS256 secret

Both services read the same `JWT_SECRET` from the environment and verify tokens locally — the simplest correct choice at two services. The trade-off: HS256 is symmetric, so every service holding the secret can *mint* tokens, not just verify them — a compromised station-service could forge an ADMIN token and no signature check would notice. With two services in one trust boundary that risk is accepted and documented. As the service count grows, the fix is asymmetric signing (RS256/ES256): only the auth service holds the private key, every other service verifies with the published public key (JWKS), and compromising a downstream service no longer lets an attacker forge identities.

## Role in the token vs server-side lookup

The role travels as a token claim. That keeps authorization stateless — no user-store read on every request in every service. The cost: a role change or a disabled account only takes effect when the token expires, so a revoked admin keeps admin power for up to the remaining token lifetime (bounded at 60 minutes by default). Server-side lookup wins when instant revocation is a requirement; that buys immediacy at the price of an auth-store dependency in every request path.

## Identity on internal calls

session-service's occupy/release calls to station-service forward the calling admin's own bearer token (a `RestClient` interceptor copies the `Authorization` header from the current request), so every connector state change is attributable to the person who triggered it, not to an anonymous service account. The limitation: an internal action *outside* a request context — a future scheduled cleanup job, say — has no token to forward and would need a minted service identity, client-credentials style (the auth service issues a token with a service subject and the needed role). Not built, because nothing in this system currently acts outside a user request.

The same choice means station-service cannot distinguish session-service forwarding an ADMIN token from that administrator calling `/connectors/{id}/occupy` or `/release` directly. The panel follows the intended flow — ADMIN → session-service → station-service — and anonymous or VIEWER calls to the internal endpoints are rejected, which matches the case study's required RBAC. In a production system, session-service would use its own service credential (for example a short-lived token with a `SESSION_SERVICE` role), and station-service would accept these two endpoints only from that identity. This extra service-authentication mechanism is intentionally documented rather than implemented here because the exercise asks to avoid unnecessary infrastructure and does not explicitly require a separate service credential.

## Token storage in the browser

The panel holds the token in React state only — never `localStorage`/`sessionStorage`. Script injected through XSS cannot harvest it by scanning storage, and with no cookie there is no CSRF surface at all. The cost is that a page refresh logs you out, which we accept for an ops panel where sessions are short and logging in again is cheap. The alternative — an `httpOnly` cookie — would survive refresh and also resist XSS reads, but reintroduces CSRF and the token/double-submit machinery to counter it, for no net win at this size.

## Input validation & CORS

The panel validates input for usability only; the backend re-validates everything, because anyone can bypass the UI and call the API directly with curl. Missing or malformed fields are 400 `VALIDATION_ERROR` regardless of what the browser allowed. CORS is an explicit allow-list read from `CORS_ALLOWED_ORIGINS` (default: the Vite dev origin `http://localhost:5173`), allowing the `Authorization` and `Content-Type` headers and only GET/POST; it is registered through the security configuration, so preflight requests succeed instead of being eaten by the JWT filter.

## Secrets management

The JWT secret and DB credentials come from environment variables (12-factor), with no usable credentials committed in application config, compose, or Kubernetes manifests. `scripts/dev-up.sh` generates a private gitignored `.env` for local work; Kubernetes expects an out-of-band `chargesquare-db` Secret, while its ConfigMap contains only non-secret settings. Both services fail fast when required credentials are absent (and when `JWT_SECRET` is blank); in a real deployment they would come from a rotating secret manager such as Vault or the cloud provider's service.

## Audit logging plan

Ops-panel actions move money, so disputes need attribution: who stopped which session, and what was charged. The plan is one structured log line per security-relevant action — session start/stop, wallet top-ups, failed logins — each carrying a timestamp and the actor (the JWT `sub`):

```
2026-07-10T16:44:12Z AUDIT action=SESSION_STOP actor=admin sessionId=101 cost=108.25
```

Honest status: the current logs already cover the domain actions (session started/stopped, cost charged, wallet debited and topped up, failed logins by username) but do not yet carry the actor's identity on the domain lines; wiring the JWT `sub` into them is the natural next step.

## Deliberately not built

Refresh tokens, OAuth/OIDC, password reset, rate limiting, and a real user store are out of scope per the brief. None of them requires a redesign to add later: refresh tokens are a second longer-lived credential plus a rotation endpoint; OAuth/OIDC would replace our login endpoint with an external identity provider while the services' token verification stays as it is; password reset and a real user store extend the auth module that already owns `panel_users`; and rate limiting (login first) belongs in a gateway or reverse proxy in front of both services.
