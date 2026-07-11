// Defaults match the docker-compose ports so the panel runs with zero setup;
// VITE_* env vars override them for other hosts (.env.example).
const SESSION_API = import.meta.env.VITE_SESSION_API || 'http://localhost:8082'
const STATION_API = import.meta.env.VITE_STATION_API || 'http://localhost:8081'

export class ApiError extends Error {
  constructor(status, code, message) {
    super(message)
    this.status = status
    this.code = code
  }
}

async function request(url, { method = 'GET', token, body, onUnauthorized } = {}) {
  const headers = {}
  if (token) headers['Authorization'] = `Bearer ${token}`
  if (body !== undefined) headers['Content-Type'] = 'application/json'

  let response
  try {
    response = await fetch(url, {
      method,
      headers,
      body: body !== undefined ? JSON.stringify(body) : undefined,
    })
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Cannot reach the backend. Is it running?')
  }

  if (!response.ok) {
    // Both services return the same error body: { error: <CODE>, message: <text> }
    let code = 'UNKNOWN'
    let message = `Request failed (HTTP ${response.status})`
    try {
      const errorBody = await response.json()
      if (errorBody.error) code = errorBody.error
      if (errorBody.message) message = errorBody.message
    } catch {
      // non-JSON error body; keep the generic message
    }
    if (response.status === 401 && onUnauthorized) onUnauthorized()
    throw new ApiError(response.status, code, message)
  }
  return response.json()
}

// Deliberately NOT bound to a token or the global 401 handler: login's own 401
// (INVALID_CREDENTIALS) is shown inline on the login form, not treated as an
// expired session.
export function login(username, password) {
  return request(`${SESSION_API}/auth/login`, { method: 'POST', body: { username, password } })
}

// Authenticated API surface: every call carries the bearer token, and any 401
// after login means the token expired or was revoked, so onUnauthorized
// triggers the global logout.
export function makeApi(token, onUnauthorized) {
  const ctx = { token, onUnauthorized }
  return {
    listStations: () => request(`${STATION_API}/stations`, ctx),
    listConnectors: (stationId) => request(`${STATION_API}/stations/${stationId}/connectors`, ctx),
    listSessions: () => request(`${SESSION_API}/sessions`, ctx),
    listUsers: () => request(`${SESSION_API}/users`, ctx),
    getSession: (id) => request(`${SESSION_API}/sessions/${id}`, ctx),
    startSession: (userId, connectorId) =>
      request(`${SESSION_API}/sessions`, { ...ctx, method: 'POST', body: { userId, connectorId } }),
    stopSession: (id, energyKwh) =>
      request(`${SESSION_API}/sessions/${id}/stop`, { ...ctx, method: 'POST', body: { energyKwh } }),
    topUpWallet: (userId, amount) =>
      request(`${SESSION_API}/users/${userId}/wallet/topup`, { ...ctx, method: 'POST', body: { amount } }),
  }
}
