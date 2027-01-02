import { useEffect, useState } from "react"
import { Link, useParams } from "react-router"
import { Client } from "@stomp/stompjs"
import { useQuery } from "@tanstack/react-query"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Card } from "@/components/ui/card"
import { normalizeRoomCode, type WorkspaceItem } from "@/features/rooms/roomApi"
import { fetchWatchContent, fetchWatchTree } from "./spectatorApi"
import { SpectatorViewer } from "./SpectatorViewer"

type SpectatorUpdate = {
  fileId: string
  content: string
  checksum?: string
  timestamp?: string
}

type ConnectionState = "connecting" | "live" | "reconnecting"

function wsUrl(): string {
  const protocol = window.location.protocol === "https:" ? "wss:" : "ws:"
  return `${protocol}//${window.location.host}/ws-codelive`
}

function displayName(item: WorkspaceItem): string {
  return item.extension ? `${item.name}.${item.extension}` : item.name
}

function languageFor(item: WorkspaceItem | null): string {
  switch (item?.extension?.toLowerCase()) {
    case "ts":
    case "tsx":
      return "typescript"
    case "js":
    case "jsx":
      return "javascript"
    case "json":
      return "json"
    case "css":
      return "css"
    case "html":
      return "html"
    case "md":
      return "markdown"
    case "java":
      return "java"
    case "py":
      return "python"
    default:
      return "plaintext"
  }
}

export function SpectatorRoomPage() {
  const params = useParams()
  const code = normalizeRoomCode(params.code ?? "")
  const [selectedId, setSelectedId] = useState<string | null>(null)
  const [liveContents, setLiveContents] = useState<Record<string, string>>({})
  const [connection, setConnection] = useState<ConnectionState>("connecting")

  const treeQuery = useQuery({
    queryKey: ["spectator", code, "tree"],
    queryFn: () => fetchWatchTree(code),
    enabled: Boolean(code),
  })
  const items = treeQuery.data ?? []
  const selectedFile =
    items.find((item) => item.id === selectedId && item.type === "FILE") ??
    items.find((item) => item.type === "FILE") ??
    null
  const activeFileId = selectedFile?.id ?? null

  const contentQuery = useQuery({
    queryKey: ["spectator", code, "content", activeFileId],
    queryFn: () => fetchWatchContent(code, activeFileId as string),
    enabled: Boolean(activeFileId),
  })

  useEffect(() => {
    if (!code) {
      return
    }
    const client = new Client({
      brokerURL: wsUrl(),
      reconnectDelay: 5000,
      onConnect: () => {
        setConnection("live")
        client.subscribe(`/topic/room/${code}/updates`, (message) => {
          try {
            const update = JSON.parse(message.body) as SpectatorUpdate
            if (typeof update.fileId === "string" && typeof update.content === "string") {
              setLiveContents((previous) => ({ ...previous, [update.fileId]: update.content }))
            }
          } catch {
            // ignore malformed updates
          }
        })
      },
      onWebSocketClose: () => setConnection("reconnecting"),
      onStompError: () => setConnection("reconnecting"),
      onWebSocketError: () => {},
    })
    client.activate()
    return () => {
      void client.deactivate()
    }
  }, [code])

  const displayedContent =
    activeFileId && liveContents[activeFileId] !== undefined
      ? liveContents[activeFileId]
      : (contentQuery.data ?? "")

  const statusLabel =
    connection === "live" ? "Live" : connection === "connecting" ? "Connecting…" : "Reconnecting…"

  return (
    <div className="flex min-h-screen flex-col bg-background">
      <header className="h-16 border-b border-border">
        <div className="mx-auto flex h-full max-w-[1200px] items-center justify-between gap-4 px-4">
          <span className="flex shrink-0 items-center gap-2 text-lg font-semibold">
            <span aria-hidden="true" className="inline-block size-2.5 rounded-full bg-primary" />
            Codelive
          </span>
          <div className="flex min-w-0 flex-1 items-center justify-end gap-3">
            <span role="status" aria-live="polite" className="text-sm text-muted-foreground">
              {statusLabel}
            </span>
            <Link to="/join" className="text-sm text-foreground underline underline-offset-4">
              Join another room
            </Link>
          </div>
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-[1200px] flex-1 flex-col gap-5 px-4 py-6">
        <div className="flex flex-col gap-1">
          <h1 className="text-xl leading-tight font-semibold break-words">Spectator view</h1>
          <p className="text-sm text-muted-foreground">
            Room <span className="font-mono font-semibold tracking-[0.15em]">{code}</span>
          </p>
        </div>

        {treeQuery.isPending ? (
          <p role="status" className="text-base text-muted-foreground">
            Loading room…
          </p>
        ) : null}

        {treeQuery.isError ? (
          <Alert variant="destructive" className="border-destructive/50">
            <AlertDescription className="flex flex-wrap items-center gap-3 break-words text-destructive">
              <span>We couldn&apos;t load this room. Join again or check your connection.</span>
              <Link to="/join" className="underline underline-offset-4">
                Join a room
              </Link>
            </AlertDescription>
          </Alert>
        ) : null}

        {treeQuery.data ? (
          <div className="grid grid-cols-1 gap-4 lg:grid-cols-[260px_minmax(0,1fr)]">
            <section aria-labelledby="spectator-files-heading">
              <Card className="px-3 py-4">
                <h2 id="spectator-files-heading" className="mb-3 px-1 text-base font-semibold">
                  Files
                </h2>
                {items.length === 0 ? (
                  <p className="px-1 text-sm text-muted-foreground">No files shared yet.</p>
                ) : (
                  <ul className="flex flex-col gap-1">
                    {items.map((item) => (
                      <li key={item.id}>
                        {item.type === "FILE" ? (
                          <button
                            type="button"
                            onClick={() => setSelectedId(item.id)}
                            aria-current={item.id === activeFileId ? "true" : undefined}
                            className={`w-full rounded-md px-2 py-1.5 text-left font-mono text-sm break-words hover:bg-muted ${
                              item.id === activeFileId ? "bg-muted font-semibold" : ""
                            }`}
                          >
                            {displayName(item)}
                          </button>
                        ) : (
                          <span className="block px-2 py-1.5 text-sm font-medium break-words text-muted-foreground">
                            {displayName(item)}
                          </span>
                        )}
                      </li>
                    ))}
                  </ul>
                )}
              </Card>
            </section>

            <section aria-label="Spectator editor panel">
              <Card className="flex min-h-[420px] flex-col px-4 py-4">
                {contentQuery.isError ? (
                  <Alert variant="destructive" className="border-destructive/50">
                    <AlertDescription className="break-words text-destructive">
                      We couldn&apos;t load this file. Check your connection and try again.
                    </AlertDescription>
                  </Alert>
                ) : (
                  <SpectatorViewer
                    fileName={selectedFile ? displayName(selectedFile) : null}
                    content={displayedContent}
                    language={languageFor(selectedFile)}
                  />
                )}
              </Card>
            </section>
          </div>
        ) : null}
      </main>
    </div>
  )
}
