import { useState } from 'react'
import { useAuth } from './AuthContext'
import LoginScreen from './LoginScreen'
import StationsScreen from './StationsScreen'
import SessionsScreen from './SessionsScreen'
import ReceiptScreen from './ReceiptScreen'

export default function App() {
  const { auth } = useAuth()
  return auth ? <Panel /> : <LoginScreen />
}

function Panel() {
  const { auth, logout } = useAuth()
  // Navigation is plain component state: two tabs plus one detail view
  // don't justify a router dependency.
  // view = { screen: 'stations' } | { screen: 'sessions' } | { screen: 'receipt', sessionId }
  const [view, setView] = useState({ screen: 'stations' })

  const onSessionsTab = view.screen === 'sessions' || view.screen === 'receipt'

  return (
    <div className="panel">
      <header>
        <h1>ChargeSquare Ops Panel</h1>
        <nav>
          <button
            className={view.screen === 'stations' ? 'tab active' : 'tab'}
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
        </nav>
        <div className="user-box">
          <span>{auth.username}</span>
          <span className={`badge role-${auth.role}`}>{auth.role}</span>
          <button onClick={logout}>Log out</button>
        </div>
      </header>

      <main>
        {view.screen === 'stations' && <StationsScreen />}
        {view.screen === 'sessions' && (
          <SessionsScreen onOpenSession={(sessionId) => setView({ screen: 'receipt', sessionId })} />
        )}
        {view.screen === 'receipt' && (
          <ReceiptScreen sessionId={view.sessionId} onBack={() => setView({ screen: 'sessions' })} />
        )}
      </main>
    </div>
  )
}
