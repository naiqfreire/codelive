import { useCallback, useEffect, useState, type ReactNode } from "react"
import { apiFetch, refreshSession } from "@/lib/api"
import { AuthContext, type AuthStatus, type User } from "./context"

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>("loading")
  const [user, setUser] = useState<User | null>(null)
  const [sessionExpired, setSessionExpired] = useState(false)

  const bootstrap = useCallback(async () => {
    let refreshed = false
    try {
      refreshed = await refreshSession()
    } catch {
      refreshed = false
    }
    if (!refreshed) {
      setUser(null)
      setStatus("anonymous")
      setSessionExpired(false)
      return
    }
    try {
      const me = await apiFetch("/auth/me")
      if (me.ok) {
        const data = (await me.json()) as User
        setUser({ id: data.id, email: data.email })
        setStatus("authenticated")
        setSessionExpired(false)
        return
      }
    } catch {
      // fall through to expired session state
    }
    setUser(null)
    setStatus("anonymous")
    setSessionExpired(true)
  }, [])

  useEffect(() => {
    // oxlint-disable-next-line react/set-state-in-effect -- bootstrap sets state only after awaiting the refresh request
    void bootstrap()
  }, [bootstrap])

  const refresh = useCallback(async () => {
    setStatus("loading")
    await bootstrap()
  }, [bootstrap])

  const authenticate = useCallback((nextUser: User) => {
    setUser(nextUser)
    setStatus("authenticated")
    setSessionExpired(false)
  }, [])

  const logout = useCallback(async () => {
    try {
      await apiFetch("/auth/logout", { method: "POST" })
    } catch {
      // Clear local state even when the network request fails
    }
    setUser(null)
    setStatus("anonymous")
    setSessionExpired(false)
  }, [])

  const dismissSessionExpired = useCallback(() => {
    setSessionExpired(false)
  }, [])

  return (
    <AuthContext.Provider
      value={{ status, user, sessionExpired, authenticate, logout, refresh, dismissSessionExpired }}
    >
      {children}
    </AuthContext.Provider>
  )
}
