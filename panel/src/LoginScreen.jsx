import { useState } from 'react'
import { useAuth } from './AuthContext'
import { login } from './api'

export default function LoginScreen() {
  const { signIn, loginNotice } = useAuth()
  const [username, setUsername] = useState('')
  const [password, setPassword] = useState('')
  const [error, setError] = useState(null)
  const [submitting, setSubmitting] = useState(false)

  async function handleSubmit(event) {
    event.preventDefault()
    setSubmitting(true)
    setError(null)
    try {
      const response = await login(username, password)
      signIn(response.token, response.role, username)
    } catch (err) {
      setError(err.message)
      setSubmitting(false)
    }
  }

  return (
    <div className="login-screen">
      <form onSubmit={handleSubmit} className="login-form">
        <h1>ChargeSquare Ops Panel</h1>
        {loginNotice && <div className="notice">{loginNotice}</div>}
        <label>
          Username
          <input
            value={username}
            onChange={(e) => setUsername(e.target.value)}
            autoComplete="username"
            required
          />
        </label>
        <label>
          Password
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete="current-password"
            required
          />
        </label>
        {error && <div className="error-banner">{error}</div>}
        <button type="submit" disabled={submitting}>
          {submitting ? 'Signing in…' : 'Sign in'}
        </button>
        {/* documented demo users, not secrets */}
        <p className="hint">Demo: admin/admin123 · viewer/viewer123</p>
      </form>
    </div>
  )
}
