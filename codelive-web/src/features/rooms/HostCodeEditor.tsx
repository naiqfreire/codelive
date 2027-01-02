import { useEffect, useRef, useState } from "react"
import Editor from "@monaco-editor/react"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { fetchContent, RoomApiError, saveContent, type WorkspaceItem } from "./roomApi"

export const AUTOSAVE_DELAY_MS = 600
export const BROADCAST_DEBOUNCE_MS = 300

type SaveStatus = { kind: "idle" | "saving" | "saved" | "error"; message?: string }

type HostCodeEditorProps = {
  code: string
  file: WorkspaceItem | null
  onBroadcast?: (fileId: string, content: string) => void
}

function displayName(file: WorkspaceItem): string {
  return file.extension ? `${file.name}.${file.extension}` : file.name
}

function languageFor(file: WorkspaceItem): string {
  switch (file.extension?.toLowerCase()) {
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

function saveErrorMessage(error: unknown): string {
  if (error instanceof RoomApiError) {
    if (error.code === "LIMIT_EXCEEDED") {
      return "This file has more than 5,000 lines and can't be saved."
    }
    if (error.code === "WORKSPACE_ITEM_NOT_FOUND") {
      return "This file no longer exists."
    }
    if (error.code === "NOT_A_FILE") {
      return "This item can't be edited."
    }
  }
  return "Couldn't save changes. Check your connection and try again."
}

export function HostCodeEditor({ code, file, onBroadcast }: HostCodeEditorProps) {
  const [loaded, setLoaded] = useState<{ fileId: string; content: string } | null>(null)
  const [failedFile, setFailedFile] = useState<{ fileId: string; token: number } | null>(null)
  const [status, setStatus] = useState<SaveStatus>({ kind: "idle" })
  const [reloadToken, setReloadToken] = useState(0)
  const codeRef = useRef(code)
  const activeFileIdRef = useRef<string | null>(null)
  const contentRef = useRef("")
  const dirtyRef = useRef(false)
  const timerRef = useRef<number | null>(null)
  const broadcastTimerRef = useRef<number | null>(null)
  const onBroadcastRef = useRef(onBroadcast)
  const draftsRef = useRef(new Map<string, string>())
  const savingRef = useRef(false)
  const pendingSaveRef = useRef<{ fileId: string; content: string } | null>(null)
  const runSaveRef = useRef<(fileId: string, snapshot: string) => Promise<void>>(async () => {})

  function clearTimer() {
    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current)
      timerRef.current = null
    }
  }

  function clearBroadcastTimer() {
    if (broadcastTimerRef.current !== null) {
      window.clearTimeout(broadcastTimerRef.current)
      broadcastTimerRef.current = null
    }
  }

  function scheduleSave(fileId: string) {
    clearTimer()
    timerRef.current = window.setTimeout(() => {
      timerRef.current = null
      if (activeFileIdRef.current === fileId && dirtyRef.current) {
        void runSaveRef.current(fileId, contentRef.current)
      }
    }, AUTOSAVE_DELAY_MS)
  }

  async function runSave(fileId: string, snapshot: string) {
    if (savingRef.current) {
      pendingSaveRef.current = { fileId, content: snapshot }
      return
    }
    savingRef.current = true
    if (activeFileIdRef.current === fileId) {
      setStatus({ kind: "saving" })
    }
    try {
      await saveContent(codeRef.current, fileId, snapshot)
      if (draftsRef.current.get(fileId) === snapshot) {
        draftsRef.current.delete(fileId)
      }
      if (activeFileIdRef.current === fileId && contentRef.current === snapshot) {
        dirtyRef.current = false
        setStatus({ kind: "saved" })
      }
    } catch (error) {
      if (!draftsRef.current.has(fileId)) {
        draftsRef.current.set(fileId, snapshot)
      }
      if (activeFileIdRef.current === fileId) {
        setStatus({ kind: "error", message: saveErrorMessage(error) })
      }
    } finally {
      savingRef.current = false
      const pending = pendingSaveRef.current
      pendingSaveRef.current = null
      if (pending && !(pending.fileId === fileId && pending.content === snapshot)) {
        void runSaveRef.current(pending.fileId, pending.content)
      }
    }
  }

  useEffect(() => {
    codeRef.current = code
  }, [code])

  useEffect(() => {
    runSaveRef.current = runSave
  })

  useEffect(() => {
    onBroadcastRef.current = onBroadcast
  })

  function flushCurrent() {
    clearTimer()
    const fileId = activeFileIdRef.current
    if (fileId && dirtyRef.current) {
      void runSaveRef.current(fileId, contentRef.current)
    }
  }

  const fileId = file?.id ?? null

  useEffect(() => {
    clearTimer()
    clearBroadcastTimer()
    if (!fileId) {
      activeFileIdRef.current = null
      return
    }

    let cancelled = false
    activeFileIdRef.current = fileId
    dirtyRef.current = false

    fetchContent(codeRef.current, fileId)
      .then((serverContent) => {
        if (cancelled) {
          return
        }
        const draft = draftsRef.current.get(fileId)
        if (draft === serverContent) {
          draftsRef.current.delete(fileId)
        }
        const initial = draft ?? serverContent
        const hasDraft = draft !== undefined && draft !== serverContent
        contentRef.current = initial
        dirtyRef.current = hasDraft
        setLoaded({ fileId, content: initial })
        setFailedFile(null)
        if (hasDraft) {
          setStatus({ kind: "saving" })
          scheduleSave(fileId)
        } else {
          setStatus({ kind: "saved" })
        }
      })
      .catch(() => {
        if (!cancelled) {
          setFailedFile({ fileId, token: reloadToken })
        }
      })

    return () => {
      cancelled = true
      clearTimer()
      const shouldBroadcast = broadcastTimerRef.current !== null
      clearBroadcastTimer()
      const shouldFlush = dirtyRef.current
      const snapshot = contentRef.current
      activeFileIdRef.current = null
      dirtyRef.current = false
      if (shouldFlush) {
        void runSaveRef.current(fileId, snapshot)
      }
      if (shouldBroadcast) {
        onBroadcastRef.current?.(fileId, snapshot)
      }
    }
  }, [code, fileId, reloadToken])

  function handleChange(value: string | undefined) {
    const activeId = activeFileIdRef.current
    if (!activeId) {
      return
    }
    const next = value ?? ""
    contentRef.current = next
    setLoaded({ fileId: activeId, content: next })
    draftsRef.current.set(activeId, next)
    dirtyRef.current = true
    setStatus({ kind: "saving" })
    scheduleSave(activeId)
    if (broadcastTimerRef.current !== null) {
      window.clearTimeout(broadcastTimerRef.current)
    }
    broadcastTimerRef.current = window.setTimeout(() => {
      broadcastTimerRef.current = null
      onBroadcastRef.current?.(activeId, next)
    }, BROADCAST_DEBOUNCE_MS)
  }

  if (!file) {
    return (
      <div className="flex min-h-[320px] flex-1 items-center justify-center rounded-lg border border-dashed border-border p-6 text-center">
        <p className="text-base break-words text-muted-foreground">
          Select a file from the tree to start editing.
        </p>
      </div>
    )
  }

  const isReady = loaded?.fileId === file.id
  const loadFailed = failedFile?.fileId === file.id && failedFile.token === reloadToken
  const loadState = isReady ? "ready" : loadFailed ? "error" : "loading"

  const indicator =
    loadState === "loading"
      ? "Loading file…"
      : loadState === "error"
        ? "Load failed"
        : status.kind === "saving"
          ? "Saving…"
          : status.kind === "saved"
            ? "Saved"
            : status.kind === "error"
              ? (status.message ?? "Couldn't save changes.")
              : ""

  return (
    <div className="flex h-full flex-col gap-3" onBlur={flushCurrent}>
      <div className="flex flex-wrap items-start justify-between gap-2">
        <span className="font-mono text-sm break-words">{displayName(file)}</span>
        <span
          role="status"
          aria-live="polite"
          className={`text-sm break-words ${
            status.kind === "error" && loadState === "ready" ? "text-destructive" : "text-muted-foreground"
          }`}
        >
          {indicator}
        </span>
      </div>

      {loadState === "error" ? (
        <Alert variant="destructive" className="border-destructive/50">
          <AlertDescription className="flex flex-wrap items-center gap-3 break-words text-destructive">
            <span>We couldn't load this file. Check your connection and try again.</span>
            <Button
              type="button"
              variant="outline"
              onClick={() => setReloadToken((token) => token + 1)}
              className="h-11"
            >
              Try again
            </Button>
          </AlertDescription>
        </Alert>
      ) : null}

      {loadState === "ready" ? (
        <div className="h-[55vh] min-h-[360px] w-full overflow-hidden rounded-lg border border-border">
          <Editor
            height="100%"
            language={languageFor(file)}
            value={loaded?.content ?? ""}
            onChange={handleChange}
            onMount={(editor) => {
              editor.onDidBlurEditorWidget?.(() => flushCurrent())
            }}
            options={{
              automaticLayout: true,
              fontSize: 14,
              minimap: { enabled: false },
              scrollBeyondLastLine: false,
            }}
          />
        </div>
      ) : null}
    </div>
  )
}
