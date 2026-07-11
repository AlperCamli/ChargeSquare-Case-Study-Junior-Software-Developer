import { useCallback, useState } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { money, timestamp } from './format'
import { numericSort } from './derive'

// initialFilter = { userId? } | { stationId? } | { connectorId? } — pre-set
// when arriving from the Users tab, a station's "View session history" or a
// connector row. App remounts this screen (via key) whenever the pre-set
// filter changes, so state resets with it.
export default function SessionsScreen({ onOpenSession, initialFilter }) {
  const { api } = useAuth()

  // Sessions carry only connectorId; station identity is derived client-side
  // from station-service reads (see DESIGN.md). If station-service is down the
  // sessions still render — the Station column just shows "—".
  const fetchAll = useCallback(async () => {
    const sessions = await api.listSessions()
    let stations = []
    const stationByConnector = {}
    try {
      stations = await api.listStations()
      const connectorLists = await Promise.all(stations.map((s) => api.listConnectors(s.stationId)))
      stations.forEach((station, i) => {
        connectorLists[i].forEach((c) => { stationByConnector[c.connectorId] = station })
      })
    } catch {
      stations = []
    }
    return { sessions, stations, stationByConnector }
  }, [api])
  const { data, error, loading, reload } = useLoad(fetchAll)

  const [status, setStatus] = useState('ALL')
  const [userId, setUserId] = useState(
    initialFilter?.userId != null ? String(initialFilter.userId) : ''
  )
  const [stationId, setStationId] = useState(
    initialFilter?.stationId != null ? String(initialFilter.stationId) : 'ALL'
  )
  const [connectorId, setConnectorId] = useState(
    initialFilter?.connectorId != null ? String(initialFilter.connectorId) : ''
  )
  const [sort, setSort] = useState('newest')

  const sessions = data?.sessions
  const stations = data?.stations ?? []
  const stationByConnector = data?.stationByConnector ?? {}

  // ACTIVE sessions have no cost/energy yet (null); numericSort puts them last
  // in both directions.
  const costOf = (s) => (s.cost != null ? Number(s.cost) : null)
  const energyOf = (s) => (s.energyKwh != null ? Number(s.energyKwh) : null)

  // Client-side filter/sort: the whole list is already fetched (see DESIGN.md).
  let visible = sessions ?? []
  if (status !== 'ALL') visible = visible.filter((s) => s.status === status)
  if (userId.trim() !== '') visible = visible.filter((s) => String(s.userId) === userId.trim())
  if (connectorId.trim() !== '') {
    visible = visible.filter((s) => String(s.connectorId) === connectorId.trim())
  }
  if (stationId !== 'ALL') {
    visible = visible.filter((s) => stationByConnector[s.connectorId]?.stationId === Number(stationId))
  }
  if (sort === 'oldest') visible = [...visible].reverse() // API order is newest first (id DESC)
  if (sort === 'cost-desc') visible = [...visible].sort(numericSort(costOf, 'desc'))
  if (sort === 'cost-asc') visible = [...visible].sort(numericSort(costOf, 'asc'))
  if (sort === 'energy-desc') visible = [...visible].sort(numericSort(energyOf, 'desc'))
  if (sort === 'energy-asc') visible = [...visible].sort(numericSort(energyOf, 'asc'))

  const stationLabel = (s) => {
    const station = stationByConnector[s.connectorId]
    return station ? `${station.stationId} — ${station.name}` : '—'
  }

  return (
    <section>
      <div className="section-head">
        <h2>Sessions</h2>
        <button onClick={reload} disabled={loading}>Refresh</button>
      </div>

      <div className="toolbar">
        <label>
          status
          <select value={status} onChange={(e) => setStatus(e.target.value)}>
            <option value="ALL">All</option>
            <option value="ACTIVE">ACTIVE</option>
            <option value="COMPLETED">COMPLETED</option>
          </select>
        </label>
        <label>
          driver userId
          <input
            type="number"
            min="1"
            step="1"
            value={userId}
            onChange={(e) => setUserId(e.target.value)}
            placeholder="all"
          />
        </label>
        <label>
          connector
          <input
            type="number"
            min="1"
            step="1"
            value={connectorId}
            onChange={(e) => setConnectorId(e.target.value)}
            placeholder="all"
          />
        </label>
        <label>
          station
          <select value={stationId} onChange={(e) => setStationId(e.target.value)}>
            <option value="ALL">All</option>
            {stations.map((s) => (
              <option key={s.stationId} value={String(s.stationId)}>
                {s.stationId} — {s.name}
              </option>
            ))}
            {/* keeps a pre-set station filter selectable if the station fetch failed */}
            {stationId !== 'ALL' && !stations.some((s) => String(s.stationId) === stationId) && (
              <option value={stationId}>Station {stationId}</option>
            )}
          </select>
        </label>
        <label>
          sort by
          <select value={sort} onChange={(e) => setSort(e.target.value)}>
            <option value="newest">Newest</option>
            <option value="oldest">Oldest</option>
            <option value="cost-desc">Cost high→low</option>
            <option value="cost-asc">Cost low→high</option>
            <option value="energy-desc">Energy high→low</option>
            <option value="energy-asc">Energy low→high</option>
          </select>
        </label>
      </div>

      {loading && <p className="loading">Loading…</p>}
      {error && <div className="error-banner">{error}</div>}
      {sessions && !loading && !error && (
        visible.length === 0 ? (
          <p className="empty">
            {sessions.length === 0 ? 'No sessions yet.' : 'No sessions match the current filters.'}
          </p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Session</th>
                <th>User</th>
                <th>Connector</th>
                <th>Station</th>
                <th>Status</th>
                <th className="num">Cost</th>
                <th>Started</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((s) => (
                <tr key={s.sessionId} className="clickable" onClick={() => onOpenSession(s.sessionId)}>
                  <td>{s.sessionId}</td>
                  <td>{s.userId}</td>
                  <td>{s.connectorId}</td>
                  <td>{stationLabel(s)}</td>
                  <td><span className={`badge status-${s.status}`}>{s.status}</span></td>
                  <td className="num">{s.cost != null ? `${money(s.cost)} ${s.tariffSnapshot.currency}` : '—'}</td>
                  <td>{timestamp(s.startedAt)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )
      )}
    </section>
  )
}
