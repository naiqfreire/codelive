import { createContext } from "react"

export type User = { id: string; email: string }
export type AuthStatus = "loading" | "authenticated" | "anonymous"

export type AuthContextValue = {
  status: AuthStatus
  user: User | null
  sessionExpired: boolean
  authenticate(user: User): void
  logout(): Promise<void>
  refresh(): Promise<void>
  dismissSessionExpired(): void
}

export const AuthContext = createContext<AuthContextValue | null>(null)
