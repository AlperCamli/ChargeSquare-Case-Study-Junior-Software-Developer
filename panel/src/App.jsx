import { useState } from 'react'
import { useAuth } from './AuthContext'
import LoginScreen from './LoginScreen'
import StationsScreen from './StationsScreen'
import StationDetailScreen from './StationDetailScreen'
import SessionsScreen from './SessionsScreen'
import ReceiptScreen from './ReceiptScreen'
import UsersScreen from './UsersScreen'

export default function App() {
  const { auth } = useAuth()
  return auth ? <Panel /> : <LoginScreen />
}

function Panel() {
  const { auth, logout } = useAuth()
  // Navigation is plain component state: three tabs plus two detail views
  // don't justify a router dependency.
  // view = { screen: 'stations' } | { screen: 'station', stationId, stationName }
  //      | { screen: 'sessions', filter? } | { screen: 'receipt', sessionId }
  //      | { screen: 'users' }
  // filter = { userId? } | { stationId? } | { connectorId? }
  const [view, setView] = useState({ screen: 'stations' })

  const onStationsTab = view.screen === 'stations' || view.screen === 'station'
  const onSessionsTab = view.screen === 'sessions' || view.screen === 'receipt'

  // Remounts SessionsScreen when the pre-set filter changes, so clicking the
  // Sessions tab while already on a filtered sessions view resets the toolbar.
  const sessionsKey = view.filter
    ? `f-${view.filter.userId ?? ''}-${view.filter.stationId ?? ''}-${view.filter.connectorId ?? ''}`
    : 'all'

  return (
    <div className="panel">
      <header>
        <h1>ChargeSquare Ops Panel</h1>
        <nav>
          <button
            className={onStationsTab ? 'tab active' : 'tab'}
            onClick={() => setView({ screen: 'stations' })}
          >
            Stations
          </button>
          <button
            className={onSessionsTab ? 'tab active' : 'tab'}
            onClick={() => setView({ screen: 'sessions' })}
          >
            Sessions
          </button>
          <button
            className={view.screen === 'users' ? 'tab active' : 'tab'}
            onClick={() => setView({ screen: 'users' })}
          >
            Users
          </button>
        </nav>
        <div className="user-box">
          <span>{auth.username}</span>
          <span className={`badge role-${auth.role}`}>{auth.role}</span>
          <button onClick={logout}>Log out</button>
        </div>
      </header>

      <main>
        {view.screen === 'stations' && (
          <StationsScreen
            onOpenStation={(station) =>
              setView({ screen: 'station', stationId: station.stationId, stationName: station.name })
            }
          />
        )}
        {view.screen === 'station' && (
          <StationDetailScreen
            stationId={view.stationId}
            stationName={view.stationName}
            onBack={() => setView({ screen: 'stations' })}
            onViewSessions={() => setView({ screen: 'sessions', filter: { stationId: view.stationId } })}
            onOpenConnectorSessions={(connectorId) =>
              setView({ screen: 'sessions', filter: { connectorId } })
            }
          />
        )}
        {view.screen === 'sessions' && (
          <SessionsScreen
            key={sessionsKey}
            initialFilter={view.filter}
            onOpenSession={(sessionId) => setView({ screen: 'receipt', sessionId })}
          />
        )}
        {view.screen === 'receipt' && (
          <ReceiptScreen sessionId={view.sessionId} onBack={() => setView({ screen: 'sessions' })} />
        )}
        {view.screen === 'users' && (
          <UsersScreen
            onOpenUserSessions={(userId) => setView({ screen: 'sessions', filter: { userId } })}
          />
        )}
      </main>
    </div>
  )
}
