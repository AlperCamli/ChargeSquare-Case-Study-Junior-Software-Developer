import { useCallback, useState } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { energy, money, tariffLine } from './format'
import { numericSort, totalsByConnector } from './derive'

export default function StationDetailScreen({
  stationId,
  stationName,
  onBack,
  onViewSessions,
  onOpenConnectorSessions,
}) {
  const { api, auth } = useAuth()

  // Per-connector lifetime totals are derived client-side from the fetched
  // sessions (see DESIGN.md). If session-service is down the connectors still
  // render — the total columns just show "—".
  const fetchAll = useCallback(async () => {
    const connectors = await api.listConnectors(stationId)
    let totals = null
    try {
      totals = totalsByConnector(await api.listSessions())
    } catch {
      totals = null
    }
    return { connectors, totals }
  }, [api, stationId])
  const { data, error, loading, reload } = useLoad(fetchAll)
  const connectors = data?.connectors
  const totals = data?.totals
  // a connector with no billed sessions has a real total of zero, not unknown
  const totalOf = (c, field) => (totals ? (totals[c.connectorId]?.[field] ?? 0) : null)

  // Confirmation of the last started session; lives here (not in the row)
  // because the row's action unmounts when the refreshed row flips OCCUPIED.
  const [started, setStarted] = useState(null)

  const [status, setStatus] = useState('ALL')
  const [type, setType] = useState('ALL')
  const [sort, setSort] = useState('id')

  const types = [...new Set((connectors ?? []).map((c) => c.type))]

  // Client-side filter/sort: the whole list is already fetched (see DESIGN.md).
  let visible = connectors ?? []
  if (status !== 'ALL') visible = visible.filter((c) => c.status === status)
  if (type !== 'ALL') visible = visible.filter((c) => c.type === type)
  if (sort === 'power') visible = [...visible].sort((a, b) => Number(b.powerKw) - Number(a.powerKw))
  if (sort === 'energy-desc') visible = [...visible].sort(numericSort((c) => totalOf(c, 'energy'), 'desc'))
  if (sort === 'energy-asc') visible = [...visible].sort(numericSort((c) => totalOf(c, 'energy'), 'asc'))
  if (sort === 'cost-desc') visible = [...visible].sort(numericSort((c) => totalOf(c, 'cost'), 'desc'))
  if (sort === 'cost-asc') visible = [...visible].sort(numericSort((c) => totalOf(c, 'cost'), 'asc'))

  return (
    <section>
      <div className="section-head">
        <h2>Station {stationId} — {stationName}</h2>
        <div className="head-actions">
          <button onClick={onBack}>← Back to stations</button>
          <button onClick={onViewSessions}>View session history</button>
          <button onClick={reload} disabled={loading}>Refresh</button>
        </div>
      </div>

      <div className="toolbar">
        <label>
          status
          <select value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="ALL">All</option>
            <option value="AVAILABLE">AVAILABLE</option>
            <option value="OCCUPIED">OCCUPIED</option>
          </select>
        </label>
        <label>
          type
          <select value={type} onChange={(e) => setType(e.target.value)}>
            <option value="ALL">All</option>
            {types.map((t) => (
              <option key={t} value={t}>{t}</option>
            ))}
          </select>
        </label>
        <label>
          sort by
          <select value={sort} onChange={(e) => setSort(e.target.value)}>
            <option value="id">ID</option>
            <option value="power">Power high→low</option>
            <option value="energy-desc">Total energy high→low</option>
            <option value="energy-asc">Total energy low→high</option>
            <option value="cost-desc">Total cost high→low</option>
            <option value="cost-asc">Total cost low→high</option>
          </select>
        </label>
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
        visible.length === 0 ? (
          <p className="empty">{connectors.length === 0 ? 'No connectors.' : 'No connectors match.'}</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Connector</th>
                <th>Type</th>
                <th className="num">Power (kW)</th>
                <th>Status</th>
                <th>Tariff</th>
                <th className="num">Total energy (kWh)</th>
                <th className="num">Total cost (TRY)</th>
                <th></th>
              </tr>
            </thead>
            <tbody>
              {visible.map((c) => (
                <tr
                  key={c.connectorId}
                  className="clickable"
                  onClick={() => onOpenConnectorSessions(c.connectorId)}
                >
                  <td>{c.connectorId}</td>
                  <td>{c.type}</td>
                  <td className="num">{c.powerKw}</td>
                  <td><span className={`badge status-${c.status}`}>{c.status}</span></td>
                  <td>{tariffLine(c.tariff)}</td>
                  <td className="num">{totals ? energy(totalOf(c, 'energy')) : '—'}</td>
                  <td className="num">{totals ? money(totalOf(c, 'cost')) : '—'}</td>
                  {/* stopPropagation: interacting with the start form must not
                      trigger the row's navigation to the connector's sessions */}
                  <td onClick={(e) => e.stopPropagation()}>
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
      <p className="hint">Click a connector to see its session history.</p>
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
