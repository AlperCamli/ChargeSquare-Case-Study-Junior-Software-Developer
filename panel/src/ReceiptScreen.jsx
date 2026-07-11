import { useCallback, useState } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { money, timestamp } from './format'

export default function ReceiptScreen({ sessionId, onBack }) {
  const { api, auth } = useAuth()
  const fetchSession = useCallback(() => api.getSession(sessionId), [api, sessionId])
  const { data: session, error, loading, reload } = useLoad(fetchSession)

  // Receipt figures from the stop response (walletBalanceAfter is only ever
  // returned there, never by the read endpoints).
  const [stopResult, setStopResult] = useState(null)

  return (
    <section>
      <div className="section-head">
        <h2>Session {sessionId}</h2>
        <button onClick={onBack}>← Back to sessions</button>
      </div>

      {loading && <p className="loading">Loading…</p>}
      {error && <div className="error-banner">{error}</div>}
      {session && !loading && !error && (
        <>
          <table className="detail">
            <tbody>
              <tr><th>Status</th><td><span className={`badge status-${session.status}`}>{session.status}</span></td></tr>
              <tr><th>User</th><td>{session.userId}</td></tr>
              <tr><th>Connector</th><td>{session.connectorId}</td></tr>
              <tr><th>Started at</th><td>{timestamp(session.startedAt)}</td></tr>
              <tr><th>Ended at</th><td>{timestamp(session.endedAt)}</td></tr>
              <tr><th>Energy</th><td>{session.energyKwh != null ? `${session.energyKwh} kWh` : '—'}</td></tr>
              <tr><th>Tariff snapshot</th><td>
                {money(session.tariffSnapshot.pricePerKwh)}/kWh + {money(session.tariffSnapshot.startFee)} start ({session.tariffSnapshot.currency})
              </td></tr>
              <tr><th>Cost</th><td>
                {session.cost != null ? `${money(session.cost)} ${session.tariffSnapshot.currency}` : '—'}
              </td></tr>
            </tbody>
          </table>

          {stopResult && (
            <div className="receipt-box">
              Session stopped. Charged {money(stopResult.cost)} {stopResult.currency} — wallet
              balance after: {money(stopResult.walletBalanceAfter)} {stopResult.currency}.
            </div>
          )}

          {session.status === 'ACTIVE' && (
            <StopSessionForm
              sessionId={sessionId}
              isAdmin={auth.role === 'ADMIN'}
              api={api}
              onStopped={(result) => {
                setStopResult(result)
                // Refetch the detail so status/energy/cost above show the final
                // state; the sessions list refetches on mount when we go back.
                reload()
              }}
            />
          )}
        </>
      )}
    </section>
  )
}

function StopSessionForm({ sessionId, isAdmin, api, onStopped }) {
  const [energyKwh, setEnergyKwh] = useState('')
  const [stopError, setStopError] = useState(null)
  const [stopping, setStopping] = useState(false)

  async function handleStop(event) {
    event.preventDefault()
    setStopping(true)
    setStopError(null)
    try {
      onStopped(await api.stopSession(sessionId, Number(energyKwh)))
    } catch (err) {
      // e.g. the 409 SESSION_NOT_ACTIVE message if another admin stopped it first
      setStopError(err.message)
    } finally {
      setStopping(false)
    }
  }

  // VIEWER gets a visible-but-disabled button rather than nothing: it shows the
  // gating is deliberate. The backend enforces the ADMIN rule regardless — this
  // is presentation, not the security boundary.
  if (!isAdmin) {
    return (
      <div className="stop-form">
        <button disabled title="Requires ADMIN role">Stop session</button>
      </div>
    )
  }

  return (
    <form className="stop-form" onSubmit={handleStop}>
      <label>
        Energy delivered (kWh)
        <input
          type="number"
          min="0.001"
          step="0.001"
          value={energyKwh}
          onChange={(e) => setEnergyKwh(e.target.value)}
          required
        />
      </label>
      <button type="submit" disabled={stopping}>
        {stopping ? 'Stopping…' : 'Stop session'}
      </button>
      {stopError && <div className="error-banner">{stopError}</div>}
    </form>
  )
}
