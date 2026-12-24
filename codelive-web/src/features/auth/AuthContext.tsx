import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from "react"
import { apiFetch, refreshSession } from "@/lib/api"

export type User = { id: string; email: string }
export type AuthStatus = "loading" | "authenticated" | "anonymous"

type AuthContextValue = {
  status: AuthStatus
  user: User | null
  sessionExpired: boolean
  authenticate(user: User): void
  logout(): Promise<void>
  refresh(): Promise<void>
  dismissSessionExpired(): void
}

const AuthContext = createContext<AuthContextValue | null>(null)

export function AuthProvider({ children }: { children: ReactNode }) {
  const [status, setStatus] = useState<AuthStatus>("loading")
  const [user, setUser] = useState<User | null>(null)
  const [sessionExpired, setSessionExpired] = useState(false)

  const bootstrap = useCallback(async () => {
    setStatus("loading")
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
    void bootstrap()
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
      value={{ status, user, sessionExpired, authenticate, logout, refresh: bootstrap, dismissSessionExpired }}
    >
      {children}
    </AuthContext.Provider>
  )
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext)
  if (!ctx) throw new Error("useAuth must be used within <AuthProvider>")
  return ctx
}
