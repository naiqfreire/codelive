import { useNavigate } from "react-router"
import { SignOut } from "@phosphor-icons/react"
import { Button } from "@/components/ui/button"
import { Card } from "@/components/ui/card"
import { useAuth } from "@/features/auth/AuthContext"

export function HostShellPage() {
  const navigate = useNavigate()
  const { user, logout } = useAuth()

  const handleSignOut = async () => {
    await logout()
    navigate("/login", { replace: true })
  }

  return (
    <div className="flex min-h-screen flex-col bg-background">
      <header className="h-16 border-b border-border">
        <div className="mx-auto flex h-full max-w-[1200px] items-center justify-between gap-4 px-4">
          <span className="flex shrink-0 items-center gap-2 text-lg font-semibold">
            <span aria-hidden="true" className="inline-block size-2.5 rounded-full bg-primary" />
            Codelive
          </span>
          <div className="flex min-w-0 flex-1 items-center justify-end gap-3">
            {user?.email ? (
              <span className="min-w-0 truncate text-sm text-muted-foreground">
                Signed in as {user.email}
              </span>
            ) : null}
            <Button
              type="button"
              variant="ghost"
              onClick={() => void handleSignOut()}
              className="h-11 shrink-0"
            >
              <SignOut size={18} aria-hidden="true" />
              <span>Sign out</span>
            </Button>
          </div>
        </div>
      </header>
      <main className="mx-auto w-full max-w-[1200px] flex-1 px-4 py-8">
        <Card className="px-6 py-6 sm:px-8 sm:py-8">
          <h1 className="text-xl leading-tight font-semibold break-words">No rooms yet</h1>
          <p className="mt-2 text-base break-words text-muted-foreground">
            Rooms you create will appear here. Room creation is coming soon.
          </p>
        </Card>
      </main>
    </div>
  )
}
