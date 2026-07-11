import { createContext, useContext, useMemo, useState } from 'react'
import { makeApi } from './api'

// The token lives in React state ONLY — never localStorage/sessionStorage —
// so an injected script cannot lift it from persistent storage (XSS-safer).
// The cost: a page refresh logs you out. Accepted trade-off, documented in
// SECURITY.md.
const AuthContext = createContext(null)

export function AuthProvider({ children }) {
  const [auth, setAuth] = useState(null) // { token, role, username }
  const [loginNotice, setLoginNotice] = useState(null) // shown on the login screen

  const value = useMemo(() => {
    const logout = (notice) => {
      setAuth(null)
      setLoginNotice(notice ?? null)
    }
    return {
      auth,
      loginNotice,
      // username comes from the form: the login response carries token/role/expiresAt only
      signIn: (token, role, username) => {
        setAuth({ token, role, username })
        setLoginNotice(null)
      },
      logout: () => logout(null),
      api: makeApi(auth?.token, () =>
        logout('Your session expired. Please log in again.')),
    }
  }, [auth, loginNotice])

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>
}

export function useAuth() {
  return useContext(AuthContext)
}
