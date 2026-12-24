import { Navigate, Outlet } from "react-router"
import { useAuth } from "./AuthContext"

export function ProtectedRoute() {
  const { status } = useAuth()

  if (status === "loading") {
    return (
      <div className="flex min-h-screen items-center justify-center bg-background px-4">
        <p role="status" className="max-w-xs break-words text-center text-muted-foreground">
          Checking your session…
        </p>
      </div>
    )
  }

  if (status === "anonymous") {
    return <Navigate to="/login" replace />
  }

  return <Outlet />
}
