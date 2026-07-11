import { useCallback } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { tariffLine } from './format'

// The demo seed has exactly one station (1, "Kadıköy Hub"), so the screen
// reads its connectors directly instead of adding a station picker.
const STATION_ID = 1

export default function StationsScreen() {
  const { api } = useAuth()
  const fetchConnectors = useCallback(() => api.listConnectors(STATION_ID), [api])
  const { data: connectors, error, loading, reload } = useLoad(fetchConnectors)

  return (
    <section>
      <div className="section-head">
        <h2>Station {STATION_ID} — connectors</h2>
        <button onClick={reload} disabled={loading}>Refresh</button>
      </div>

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
                </tr>
              ))}
            </tbody>
          </table>
        )
      )}
    </section>
  )
}
