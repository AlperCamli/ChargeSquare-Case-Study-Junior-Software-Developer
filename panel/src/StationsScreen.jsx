import { useCallback, useState } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { money, tariffLine } from './format'

// The demo seed has exactly one station (1, "Kadıköy Hub"), so the screen
// reads its connectors directly instead of adding a station picker.
const STATION_ID = 1

export default function StationsScreen() {
  const { api, auth } = useAuth()
  const fetchConnectors = useCallback(() => api.listConnectors(STATION_ID), [api])
  const { data: connectors, error, loading, reload } = useLoad(fetchConnectors)

  // Confirmation of the last started session; lives here (not in the row)
  // because the row's action unmounts when the refreshed row flips OCCUPIED.
  const [started, setStarted] = useState(null)

  return (
    <>
    <section>
      <div className="section-head">
        <h2>Station {STATION_ID} — connectors</h2>
        <button onClick={reload} disabled={loading}>Refresh</button>
      </div>

      {started && (
        <div className="receipt-box">
          Session {started.sessionId} started on connector {started.connectorId} — it is now
          ACTIVE on the Sessions tab.
        </div>
      )}

      {loading && <p className="loading">Loading…</p>}
      {error && <div className="error-banner">{error}</div>}
      {connectors && !loading && !error && (
        connectors.length === 0 ? (
          <p className="empty">No connectors.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Connector</th>
                <th>Type</th>
                <th>Power (kW)</th>
                <th>Status</th>
                <th>Tariff</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {connectors.map((c) => (
                <tr key={c.connectorId}>
                  <td>{c.connectorId}</td>
                  <td>{c.type}</td>
                  <td>{c.powerKw}</td>
                  <td><span className={`badge status-${c.status}`}>{c.status}</span></td>
                  <td>{tariffLine(c.tariff)}</td>
                  <td>
                    {/* OCCUPIED rows get no action: there is nothing to start */}
                    {c.status === 'AVAILABLE' && (
                      <StartSessionAction
                        connectorId={c.connectorId}
                        isAdmin={auth.role === 'ADMIN'}
                        api={api}
                        onStarted={(session) => {
                          setStarted(session)
                          reload()
                        }}
                      />
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )
      )}
    </section>
    <WalletTopUpCard isAdmin={auth.role === 'ADMIN'} api={api} />
    </>
  )
}

// A negative balance blocks new starts (409 INSUFFICIENT_BALANCE), so the
// recovery action lives on the same screen as the start form.
function WalletTopUpCard({ isAdmin, api }) {
  const [userId, setUserId] = useState('7') // demo seed driver
  const [amount, setAmount] = useState('')
  const [result, setResult] = useState(null)
  const [topUpError, setTopUpError] = useState(null)
  const [submitting, setSubmitting] = useState(false)

  async function handleTopUp(event) {
    event.preventDefault()
    setSubmitting(true)
    setTopUpError(null)
    setResult(null)
    try {
      setResult(await api.topUpWallet(Number(userId), Number(amount)))
      setAmount('')
    } catch (err) {
      // e.g. 404 USER_NOT_FOUND, or 400 VALIDATION_ERROR for a bad amount
      setTopUpError(err.message)
    } finally {
      setSubmitting(false)
    }
  }

  return (
    <section>
      <div className="section-head">
        <h2>Wallet top-up</h2>
      </div>

      {result && (
        <div className="receipt-box">
          Wallet for user {result.userId} topped up — new balance {money(result.balance)}.
        </div>
      )}

      {/* Same visible-but-disabled pattern as start/stop: the gating is
          deliberate, and the backend enforces the ADMIN rule regardless. */}
      {!isAdmin ? (
        <button disabled title="Requires ADMIN role">Top up wallet</button>
      ) : (
        <form className="topup-form" onSubmit={handleTopUp}>
          <label>
            driver userId
            <input
              type="number"
              min="1"
              step="1"
              value={userId}
              onChange={(e) => setUserId(e.target.value)}
              required
            />
          </label>
          <label>
            amount
            <input
              type="number"
              min="0.01"
              step="0.01"
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              required
            />
          </label>
          <button type="submit" disabled={submitting}>
            {submitting ? 'Topping up…' : 'Top up'}
          </button>
          {topUpError && <div className="error-banner">{topUpError}</div>}
        </form>
      )}
    </section>
  )
}

function StartSessionAction({ connectorId, isAdmin, api, onStarted }) {
  const [open, setOpen] = useState(false)
  const [userId, setUserId] = useState('7') // demo seed driver
  const [startError, setStartError] = useState(null)
  const [starting, setStarting] = useState(false)

  // Same visible-but-disabled pattern as the stop button: shows the gating is
  // deliberate, and the backend enforces the ADMIN rule regardless.
  if (!isAdmin) {
    return <button disabled title="Requires ADMIN role">Start session</button>
  }

  if (!open) {
    return <button onClick={() => setOpen(true)}>Start session</button>
  }

  async function handleStart(event) {
    event.preventDefault()
    setStarting(true)
    setStartError(null)
    try {
      onStarted(await api.startSession(Number(userId), connectorId))
    } catch (err) {
      // e.g. 404 USER_NOT_FOUND, or 409 CONNECTOR_OCCUPIED if someone raced us
      setStartError(err.message)
      setStarting(false)
    }
  }

  return (
    <form className="start-form" onSubmit={handleStart}>
      <label>
        driver userId
        <input
          type="number"
          min="1"
          step="1"
          value={userId}
          onChange={(e) => setUserId(e.target.value)}
          required
        />
      </label>
      <button type="submit" disabled={starting}>
        {starting ? 'Starting…' : 'Start'}
      </button>
      {startError && <div className="error-banner">{startError}</div>}
    </form>
  )
}
