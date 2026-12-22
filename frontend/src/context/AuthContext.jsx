import { createContext, useCallback, useContext, useEffect, useState } from 'react'
import { authService } from '../services/authService'
import { ApiError } from '../services/api'

const AuthContext = createContext(null)

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null)
  const [loading, setLoading] = useState(true)

  useEffect(() => {
    let cancelled = false

    authService
      .me()
      .then((me) => {
        if (!cancelled) setUser(me)
      })
      .catch((err) => {
        if (!(err instanceof ApiError && err.status === 401)) {
          console.error('Failed to load current session', err)
        }
        if (!cancelled) setUser(null)
      })
      .finally(() => {
        if (!cancelled) setLoading(false)
      })

    return () => {
      cancelled = true
    }
  }, [])

  const signup = useCallback(async (data) => {
    const created = await authService.signup(data)
    setUser(created)
    return created
  }, [])

  const login = useCallback(async (data) => {
    const loggedIn = await authService.login(data)
    setUser(loggedIn)
    return loggedIn
  }, [])

  return <AuthContext.Provider value={{ user, loading, signup, login }}>{children}</AuthContext.Provider>
}

export function useAuth() {
  const ctx = useContext(AuthContext)
  if (!ctx) {
    throw new Error('useAuth must be used within an AuthProvider')
  }
  return ctx
}
