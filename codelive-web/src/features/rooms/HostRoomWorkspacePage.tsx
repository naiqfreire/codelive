import { useState } from "react"
import { Link, useNavigate, useParams } from "react-router"
import { ArrowLeft, SignOut } from "@phosphor-icons/react"
import { useQuery } from "@tanstack/react-query"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { Card } from "@/components/ui/card"
import { useAuth } from "@/features/auth/useAuth"
import { HostCodeEditor } from "./HostCodeEditor"
import { fetchTree, normalizeRoomCode, RoomApiError } from "./roomApi"
import { useRoomBroadcast } from "./useRoomBroadcast"
import { useRoomHeartbeat } from "./useRoomHeartbeat"
import { WorkspaceTree } from "./WorkspaceTree"

export function HostRoomWorkspacePage() {
  const navigate = useNavigate()
  const { user, logout } = useAuth()
  const params = useParams()
  const code = normalizeRoomCode(params.code ?? "")
  const [selectedId, setSelectedId] = useState<string | null>(null)

  useRoomHeartbeat(code, Boolean(code))
  const broadcast = useRoomBroadcast(code)

  const treeQuery = useQuery({
    queryKey: ["workspace", code, "tree"],
    queryFn: () => fetchTree(code),
    enabled: Boolean(code),
  })

  const items = treeQuery.data ?? []
  const selectedFile = items.find((item) => item.id === selectedId && item.type === "FILE") ?? null

  const handleSignOut = async () => {
    await logout()
    navigate("/join", { replace: true })
  }

  const notFound = treeQuery.error instanceof RoomApiError && treeQuery.error.status === 404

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

      <main className="mx-auto flex w-full max-w-[1200px] flex-1 flex-col gap-5 px-4 py-6">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="flex min-w-0 flex-col gap-1">
            <h1 className="text-xl leading-tight font-semibold break-words">Workspace</h1>
            <p className="text-sm text-muted-foreground">
              Room <span className="font-mono font-semibold tracking-[0.15em]">{code}</span>
            </p>
          </div>
          <Button asChild variant="outline" className="h-11">
            <Link to="/" aria-label="Back to rooms">
              <ArrowLeft size={18} aria-hidden="true" />
              <span>Back to rooms</span>
            </Link>
          </Button>
        </div>

        {treeQuery.isPending ? (
          <p role="status" className="text-base text-muted-foreground">
            Loading workspace…
          </p>
        ) : null}

        {treeQuery.isError ? (
          <Alert variant="destructive" className="border-destructive/50">
            <AlertDescription className="flex flex-wrap items-center gap-3 break-words text-destructive">
              <span>
                {notFound
                  ? "We couldn't find that room or you don't have access to it."
                  : "We couldn't load this workspace. Check your connection and try again."}
              </span>
              {!notFound ? (
                <Button
                  type="button"
                  variant="outline"
                  onClick={() => void treeQuery.refetch()}
                  className="h-11"
                >
                  Try again
                </Button>
              ) : null}
            </AlertDescription>
          </Alert>
        ) : null}

        {treeQuery.data ? (
          <div className="grid grid-cols-1 gap-4 lg:grid-cols-[300px_minmax(0,1fr)]">
            <section aria-labelledby="workspace-files-heading">
              <Card className="px-3 py-4">
                <h2 id="workspace-files-heading" className="mb-3 px-1 text-base font-semibold">
                  Files
                </h2>
                <WorkspaceTree
                  code={code}
                  items={items}
                  selectedId={selectedFile?.id ?? null}
                  onSelect={(item) => setSelectedId(item.id)}
                />
              </Card>
            </section>

            <section aria-label="Editor panel">
              <Card className="flex min-h-[420px] flex-col px-4 py-4">
                <HostCodeEditor code={code} file={selectedFile} onBroadcast={broadcast} />
              </Card>
            </section>
          </div>
        ) : null}
      </main>
    </div>
  )
}
