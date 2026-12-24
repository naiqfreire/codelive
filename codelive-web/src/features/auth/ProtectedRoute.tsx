import { Navigate, Outlet } from "react-router"
import { useAuth } from "./useAuth"

export function SessionLoading() {
  return (
    <div className="flex min-h-screen items-center justify-center bg-background px-4">
      <p role="status" className="max-w-xs break-words text-center text-muted-foreground">
        Checking your session…
      </p>
    </div>
  )
}

export function ProtectedRoute() {
  const { status } = useAuth()

  if (status === "loading") {
    return <SessionLoading />
  }

  if (status === "anonymous") {
    return <Navigate to="/login" replace />
  }

  return <Outlet />
}
