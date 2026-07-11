import { useCallback, useState } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { energy, money } from './format'
import { numericSort, totalsByConnector } from './derive'

export default function StationsScreen({ onOpenStation }) {
  const { api } = useAuth()

  // Lifetime totals are derived client-side: sessions live in session-service,
  // stations in station-service, and there are no cross-schema aggregates (see
  // DESIGN.md). If session-service is down the list still renders — the total
  // columns just show "—".
  const fetchAll = useCallback(async () => {
    const stations = await api.listStations()
    let totalsByStation = null
    try {
      const [sessions, ...connectorLists] = await Promise.all([
        api.listSessions(),
        ...stations.map((s) => api.listConnectors(s.stationId)),
      ])
      const connectorTotals = totalsByConnector(sessions)
      totalsByStation = {}
      stations.forEach((station, i) => {
        const total = { energy: 0, cost: 0 }
        for (const c of connectorLists[i]) {
          const t = connectorTotals[c.connectorId]
          if (t) {
            total.energy += t.energy
            total.cost += t.cost
          }
        }
        totalsByStation[station.stationId] = total
      })
    } catch {
      totalsByStation = null
    }
    return { stations, totalsByStation }
  }, [api])
  const { data, error, loading, reload } = useLoad(fetchAll)

  const [search, setSearch] = useState('')
  const [sort, setSort] = useState('id')

  const stations = data?.stations
  const totalsByStation = data?.totalsByStation
  const totalOf = (station, field) =>
    totalsByStation ? totalsByStation[station.stationId][field] : null

  // Client-side filter/sort: the whole list is already fetched (see DESIGN.md).
  let visible = stations ?? []
  if (search.trim()) {
    const needle = search.trim().toLowerCase()
    visible = visible.filter((s) => s.name.toLowerCase().includes(needle))
  }
  if (sort === 'name') visible = [...visible].sort((a, b) => a.name.localeCompare(b.name))
  if (sort === 'energy-desc') visible = [...visible].sort(numericSort((s) => totalOf(s, 'energy'), 'desc'))
  if (sort === 'energy-asc') visible = [...visible].sort(numericSort((s) => totalOf(s, 'energy'), 'asc'))
  if (sort === 'cost-desc') visible = [...visible].sort(numericSort((s) => totalOf(s, 'cost'), 'desc'))
  if (sort === 'cost-asc') visible = [...visible].sort(numericSort((s) => totalOf(s, 'cost'), 'asc'))

  return (
    <section>
      <div className="section-head">
        <h2>Stations</h2>
        <button onClick={reload} disabled={loading}>Refresh</button>
      </div>

      <div className="toolbar">
        <label>
          search name
          <input value={search} onChange={(e) => setSearch(e.target.value)} />
        </label>
        <label>
          sort by
          <select value={sort} onChange={(e) => setSort(e.target.value)}>
            <option value="id">ID</option>
            <option value="name">Name</option>
            <option value="energy-desc">Total energy high→low</option>
            <option value="energy-asc">Total energy low→high</option>
            <option value="cost-desc">Total cost high→low</option>
            <option value="cost-asc">Total cost low→high</option>
          </select>
        </label>
      </div>

      {loading && <p className="loading">Loading…</p>}
      {error && <div className="error-banner">{error}</div>}
      {stations && !loading && !error && (
        visible.length === 0 ? (
          <p className="empty">{stations.length === 0 ? 'No stations.' : 'No stations match.'}</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Station</th>
                <th>Name</th>
                <th>Connectors</th>
                <th className="num">Total energy (kWh)</th>
                <th className="num">Total cost (TRY)</th>
              </tr>
            </thead>
            <tbody>
              {visible.map((s) => (
                <tr key={s.stationId} className="clickable" onClick={() => onOpenStation(s)}>
                  <td>{s.stationId}</td>
                  <td>{s.name}</td>
                  <td>{s.connectorCount}</td>
                  <td className="num">{totalsByStation ? energy(totalOf(s, 'energy')) : '—'}</td>
                  <td className="num">{totalsByStation ? money(totalOf(s, 'cost')) : '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )
      )}
      <p className="hint">Click a station to see its connectors and session history.</p>
    </section>
  )
}
