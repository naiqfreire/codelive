import { Navigate, Outlet } from "react-router"
import { SessionLoading } from "./ProtectedRoute"
import { useAuth } from "./useAuth"

export function PublicOnlyRoute() {
  const { status } = useAuth()

  if (status === "loading") {
    return <SessionLoading />
  }

  if (status === "authenticated") {
    return <Navigate to="/" replace />
  }

  return <Outlet />
}
