import { useCallback } from 'react'
import { useAuth } from './AuthContext'
import { useLoad } from './useLoad'
import { money, timestamp } from './format'

export default function SessionsScreen({ onOpenSession }) {
  const { api } = useAuth()
  const fetchSessions = useCallback(() => api.listSessions(), [api])
  const { data: sessions, error, loading, reload } = useLoad(fetchSessions)

  return (
    <section>
      <div className="section-head">
        <h2>Sessions</h2>
        <button onClick={reload} disabled={loading}>Refresh</button>
      </div>

      {loading && <p className="loading">Loading…</p>}
      {error && <div className="error-banner">{error}</div>}
      {sessions && !loading && !error && (
        sessions.length === 0 ? (
          <p className="empty">No sessions yet.</p>
        ) : (
          <table>
            <thead>
              <tr>
                <th>Session</th>
                <th>User</th>
                <th>Connector</th>
                <th>Status</th>
                <th>Cost</th>
                <th>Started</th>
              </tr>
            </thead>
            <tbody>
              {sessions.map((s) => (
                <tr key={s.sessionId} className="clickable" onClick={() => onOpenSession(s.sessionId)}>
                  <td>{s.sessionId}</td>
                  <td>{s.userId}</td>
                  <td>{s.connectorId}</td>
                  <td><span className={`badge status-${s.status}`}>{s.status}</span></td>
                  <td>{s.cost != null ? `${money(s.cost)} ${s.tariffSnapshot.currency}` : '—'}</td>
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
