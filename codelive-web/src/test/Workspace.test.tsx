import { act, fireEvent, render, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { MemoryRouter } from "react-router"
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import App from "@/App"
import { AuthProvider } from "@/features/auth/AuthContext"
import { AUTOSAVE_DELAY_MS, BROADCAST_DEBOUNCE_MS } from "@/features/rooms/HostCodeEditor"
import { HEARTBEAT_INTERVAL_MS, useRoomHeartbeat } from "@/features/rooms/useRoomHeartbeat"
import type { WorkspaceItem } from "@/features/rooms/roomApi"

type MockStompClient = {
  config: {
    brokerURL: string
    reconnectDelay: number
    onConnect?: () => void
    onWebSocketClose?: () => void
    onStompError?: (frame: unknown) => void
    onWebSocketError?: (event: unknown) => void
  }
  published: Array<{ destination: string; body?: string; headers?: Record<string, string> }>
  activated: boolean
  deactivated: boolean
}

const stompState = vi.hoisted(() => ({ clients: [] as MockStompClient[] }))

vi.mock("@stomp/stompjs", () => {
  class Client {
    config: MockStompClient["config"]
    published: MockStompClient["published"] = []
    activated = false
    deactivated = false

    constructor(config: MockStompClient["config"]) {
      this.config = config
      stompState.clients.push(this as unknown as MockStompClient)
    }

    activate() {
      this.activated = true
    }

    publish(message: { destination: string; body?: string; headers?: Record<string, string> }) {
      this.published.push(message)
    }

    deactivate() {
      this.deactivated = true
      return Promise.resolve()
    }
  }
  return { Client }
})

vi.mock("@monaco-editor/react", async () => {
  const React = await import("react")
  type MockEditorProps = {
    value?: string
    onChange?: (value: string | undefined) => void
  }
  return {
    default: ({ value, onChange }: MockEditorProps) =>
      React.createElement("textarea", {
        "aria-label": "Code editor",
        value: value ?? "",
        onChange: (event: React.ChangeEvent<HTMLTextAreaElement>) => onChange?.(event.target.value),
      }),
  }
})

type FetchArgs = [input: string, init?: RequestInit]

function jsonResponse(status: number, body?: unknown): Response {
  const payload = body === undefined ? undefined : structuredClone(body)
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => payload,
  } as unknown as Response
}

function mockFetch(handler: (url: string, init?: RequestInit) => Response | Promise<Response>) {
  const fn = vi.fn((input: string, init?: RequestInit) => Promise.resolve(handler(input, init)))
  vi.stubGlobal("fetch", fn)
  return fn
}

function callsTo(fn: ReturnType<typeof mockFetch>, url: string, method = "GET"): FetchArgs[] {
  return fn.mock.calls.filter(
    ([input, init]) => input === url && (init?.method ?? "GET") === method,
  ) as FetchArgs[]
}

function renderApp(initialPath = "/rooms/ABC234/workspace") {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[initialPath]}>
        <AuthProvider>
          <App />
        </AuthProvider>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

const srcFolder: WorkspaceItem = {
  id: "f-src",
  parentId: null,
  name: "src",
  type: "FOLDER",
  extension: null,
}
const docsFolder: WorkspaceItem = {
  id: "f-docs",
  parentId: null,
  name: "docs",
  type: "FOLDER",
  extension: null,
}
const nestedFolder: WorkspaceItem = {
  id: "f-nested",
  parentId: "f-src",
  name: "nested",
  type: "FOLDER",
  extension: null,
}
const mainFile: WorkspaceItem = {
  id: "file-main",
  parentId: "f-src",
  name: "main",
  type: "FILE",
  extension: "ts",
}
const utilsFile: WorkspaceItem = {
  id: "file-util",
  parentId: null,
  name: "utils",
  type: "FILE",
  extension: "ts",
}

function baseItems(): WorkspaceItem[] {
  return [srcFolder, docsFolder, nestedFolder, mainFile, utilsFile].map((item) => ({ ...item }))
}

function workspaceFetch(
  extra: (url: string, init?: RequestInit) => Response | Promise<Response> | undefined,
) {
  return mockFetch((url, init) => {
    const handled = extra(url, init)
    if (handled) return handled
    if (url === "/auth/refresh") return jsonResponse(200, { id: "u1", email: "host@example.com" })
    if (url === "/auth/me") return jsonResponse(200, { id: "u1", email: "host@example.com" })
    return jsonResponse(404, { error: "Not found" })
  })
}

beforeEach(() => {
  stompState.clients.length = 0
})

afterEach(() => {
  vi.useRealTimers()
  vi.clearAllTimers()
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
  stompState.clients.length = 0
})

describe("Workspace route", () => {
  it("redirects anonymous visitors to the join page", async () => {
    const fetchMock = mockFetch((url) => {
      if (url === "/auth/refresh") return jsonResponse(401, { error: "Unauthorized" })
      return jsonResponse(404, { error: "Not found" })
    })
    renderApp()

    expect(await screen.findByRole("heading", { name: "Join a room" })).toBeInTheDocument()
    expect(fetchMock.mock.calls.some(([url]) => String(url).startsWith("/rooms/"))).toBe(false)
  })

  it("renders nested tree items and loads selected file content into the editor", async () => {
    const items = baseItems()
    const fetchMock = workspaceFetch((url) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items })
      if (url === "/rooms/ABC234/items/file-main/content") return jsonResponse(200, { content: "const a = 1" })
      return undefined
    })
    renderApp()

    const tree = await screen.findByRole("tree", { name: "Workspace files" })
    expect(within(tree).getByText("src")).toBeInTheDocument()
    expect(within(tree).getByText("docs")).toBeInTheDocument()
    expect(within(tree).getByText("nested")).toBeInTheDocument()
    expect(within(tree).getByText("main.ts")).toBeInTheDocument()
    expect(within(tree).getByText("utils.ts")).toBeInTheDocument()
    expect(screen.getByText("Select a file from the tree to start editing.")).toBeInTheDocument()

    const user = userEvent.setup()
    await user.click(screen.getByRole("button", { name: "Open main.ts" }))

    const editor = await screen.findByLabelText("Code editor")
    expect(editor).toHaveValue("const a = 1")
    expect(screen.getByRole("button", { name: "Open main.ts" }).closest("[role='treeitem']")).toHaveAttribute(
      "aria-selected",
      "true",
    )
    const contentCalls = callsTo(fetchMock, "/rooms/ABC234/items/file-main/content")
    expect(contentCalls).toHaveLength(1)
    expect(contentCalls[0][1]?.credentials).toBe("include")
    expect(new Headers(contentCalls[0][1]?.headers).has("Authorization")).toBe(false)
  })
})

describe("WorkspaceTree CRUD", () => {
  it("creates root files and nested folders with the correct payloads", async () => {
    const user = userEvent.setup()
    let items = baseItems()
    const fetchMock = workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items" && (init?.method ?? "GET") === "GET") {
        return jsonResponse(200, { items })
      }
      if (url === "/rooms/ABC234/items" && init?.method === "POST") {
        const body = JSON.parse(String(init.body)) as {
          name: string
          type: "FILE" | "FOLDER"
          parentId: string | null
        }
        const created: WorkspaceItem =
          body.type === "FILE"
            ? { id: "new-file", parentId: body.parentId, name: "index", type: "FILE", extension: "ts" }
            : { id: "new-folder", parentId: body.parentId, name: body.name, type: "FOLDER", extension: null }
        items = [...items, created]
        return jsonResponse(201, created)
      }
      if (url.endsWith("/content") && (init?.method ?? "GET") === "GET") {
        return jsonResponse(200, { content: "" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })

    await user.click(screen.getByRole("button", { name: "New file" }))
    await user.type(screen.getByLabelText("Name"), "index.ts")
    await user.click(screen.getByRole("button", { name: "Create file" }))

    await waitFor(() => {
      expect(callsTo(fetchMock, "/rooms/ABC234/items", "POST")).toHaveLength(1)
    })
    const createFileCall = callsTo(fetchMock, "/rooms/ABC234/items", "POST")[0]
    expect(createFileCall[1]?.credentials).toBe("include")
    expect(JSON.parse(String(createFileCall[1]?.body))).toEqual({
      name: "index.ts",
      type: "FILE",
      parentId: null,
    })
    await waitFor(() => {
      expect(
        within(screen.getByRole("tree", { name: "Workspace files" })).getByText("index.ts"),
      ).toBeInTheDocument()
    })

    await user.click(screen.getByRole("button", { name: "New folder in src" }))
    await user.type(screen.getByLabelText("Name"), "components")
    await user.click(screen.getByRole("button", { name: "Create folder" }))

    await waitFor(() => {
      expect(callsTo(fetchMock, "/rooms/ABC234/items", "POST")).toHaveLength(2)
    })
    const createFolderCall = callsTo(fetchMock, "/rooms/ABC234/items", "POST")[1]
    expect(JSON.parse(String(createFolderCall[1]?.body))).toEqual({
      name: "components",
      type: "FOLDER",
      parentId: "f-src",
    })
    expect(await screen.findByText("components")).toBeInTheDocument()
  })

  it("renames items through PATCH and refreshes the tree", async () => {
    const user = userEvent.setup()
    let items = baseItems()
    const fetchMock = workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items })
      if (url === "/rooms/ABC234/items/file-main" && init?.method === "PATCH") {
        const body = JSON.parse(String(init.body)) as { name: string }
        items = items.map((item) =>
          item.id === "file-main" ? { ...item, name: body.name.replace(/\.ts$/, "") } : item,
        )
        return jsonResponse(200, { ...mainFile, name: "entry" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })

    await user.click(screen.getByRole("button", { name: "Rename main.ts" }))
    const input = screen.getByLabelText("New name")
    expect(input).toHaveValue("main.ts")
    await user.clear(input)
    await user.type(input, "entry.ts")
    await user.click(screen.getByRole("button", { name: "Rename" }))

    await waitFor(() => {
      expect(callsTo(fetchMock, "/rooms/ABC234/items/file-main", "PATCH")).toHaveLength(1)
    })
    const call = callsTo(fetchMock, "/rooms/ABC234/items/file-main", "PATCH")[0]
    expect(JSON.parse(String(call[1]?.body))).toEqual({ name: "entry.ts" })
    expect(await screen.findByText("entry.ts")).toBeInTheDocument()
  })

  it("moves folders and excludes self and descendants from destinations", async () => {
    const user = userEvent.setup()
    let items = baseItems()
    const fetchMock = workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items })
      if (url === "/rooms/ABC234/items/f-src/move" && init?.method === "POST") {
        items = items.map((item) => (item.id === "f-src" ? { ...item, parentId: "f-docs" } : item))
        return jsonResponse(200, { ...srcFolder, parentId: "f-docs" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })

    await user.click(screen.getByRole("button", { name: "Move src" }))
    const select = screen.getByLabelText("Destination folder")
    const options = within(select)
      .getAllByRole("option")
      .map((option) => option.textContent)
    expect(options).toEqual(["Root", "docs"])

    await user.selectOptions(select, "f-docs")
    await user.click(screen.getByRole("button", { name: "Move" }))

    await waitFor(() => {
      expect(callsTo(fetchMock, "/rooms/ABC234/items/f-src/move", "POST")).toHaveLength(1)
    })
    const call = callsTo(fetchMock, "/rooms/ABC234/items/f-src/move", "POST")[0]
    expect(JSON.parse(String(call[1]?.body))).toEqual({ parentId: "f-docs" })
  })

  it("surfaces server move rejection in a focused alert", async () => {
    const user = userEvent.setup()
    workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items: baseItems() })
      if (url === "/rooms/ABC234/items/f-src/move" && init?.method === "POST") {
        return jsonResponse(409, { error: "INVALID_MOVE" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })

    await user.click(screen.getByRole("button", { name: "Move src" }))
    await user.selectOptions(screen.getByLabelText("Destination folder"), "f-docs")
    await user.click(screen.getByRole("button", { name: "Move" }))

    const alert = await screen.findByRole("alert")
    expect(alert).toHaveTextContent("That move isn't allowed. Pick a different destination folder.")
    await waitFor(() => {
      expect(alert).toHaveFocus()
    })
  })

  it("requires confirmation before deleting a folder and refreshes the tree", async () => {
    const user = userEvent.setup()
    let items = baseItems()
    const fetchMock = workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items })
      if (url === "/rooms/ABC234/items/f-src" && init?.method === "DELETE") {
        items = items.filter((item) => item.id !== "f-src" && item.parentId !== "f-src" && item.id !== "f-nested")
        items = items.filter((item) => item.parentId !== "f-nested")
        return jsonResponse(204)
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })

    await user.click(screen.getByRole("button", { name: "Delete src" }))
    const dialog = await screen.findByRole("dialog")
    expect(within(dialog).getByRole("heading", { name: "Delete folder?" })).toBeInTheDocument()
    expect(dialog).toHaveTextContent(
      '"src" and everything inside it will be permanently deleted. This cannot be undone.',
    )
    expect(callsTo(fetchMock, "/rooms/ABC234/items/f-src", "DELETE")).toHaveLength(0)

    await user.click(within(dialog).getByRole("button", { name: "Cancel" }))
    await waitFor(() => {
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument()
    })
    expect(callsTo(fetchMock, "/rooms/ABC234/items/f-src", "DELETE")).toHaveLength(0)

    await user.click(screen.getByRole("button", { name: "Delete src" }))
    const reopened = await screen.findByRole("dialog")
    await user.click(within(reopened).getByRole("button", { name: "Delete folder" }))

    await waitFor(() => {
      expect(callsTo(fetchMock, "/rooms/ABC234/items/f-src", "DELETE")).toHaveLength(1)
    })
    const call = callsTo(fetchMock, "/rooms/ABC234/items/f-src", "DELETE")[0]
    expect(call[1]?.credentials).toBe("include")
    await waitFor(() => {
      expect(screen.queryByText("nested")).not.toBeInTheDocument()
    })
  })

  it("surfaces LIMIT_EXCEEDED and NAME_CONFLICT without removing the existing tree", async () => {
    const user = userEvent.setup()
    workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items" && (init?.method ?? "GET") === "GET") {
        return jsonResponse(200, { items: baseItems() })
      }
      if (url === "/rooms/ABC234/items" && init?.method === "POST") {
        const body = JSON.parse(String(init.body)) as { name: string }
        if (body.name === "too-many") return jsonResponse(400, { error: "LIMIT_EXCEEDED" })
        return jsonResponse(409, { error: "NAME_CONFLICT" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })

    await user.click(screen.getByRole("button", { name: "New file" }))
    await user.type(screen.getByLabelText("Name"), "too-many")
    await user.click(screen.getByRole("button", { name: "Create file" }))
    let alert = await screen.findByRole("alert")
    expect(alert).toHaveTextContent(
      "This room has reached the 50-item limit. Delete an item and try again.",
    )
    await waitFor(() => {
      expect(alert).toHaveFocus()
    })
    expect(screen.getByText("src")).toBeInTheDocument()

    const input = screen.getByLabelText("Name")
    await user.clear(input)
    await user.type(input, "duplicate")
    await user.click(screen.getByRole("button", { name: "Create file" }))
    alert = await screen.findByRole("alert")
    expect(alert).toHaveTextContent(
      "An item with that name already exists here. Choose a different name.",
    )
    expect(screen.getByText("main.ts")).toBeInTheDocument()
  })
})

describe("HostCodeEditor", () => {
  it("debounces autosave by 600ms and toggles Saving to Saved", async () => {
    const fetchMock = workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items: baseItems() })
      if (url === "/rooms/ABC234/items/file-main/content" && (init?.method ?? "GET") === "GET") {
        return jsonResponse(200, { content: "const a = 1" })
      }
      if (url === "/rooms/ABC234/items/file-main/content" && init?.method === "PUT") {
        const body = JSON.parse(String(init.body)) as { content: string }
        return jsonResponse(200, { content: body.content })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })
    const user = userEvent.setup()
    await user.click(screen.getByRole("button", { name: "Open main.ts" }))
    const editor = await screen.findByLabelText("Code editor")
    await waitFor(() => {
      expect(editor).toHaveValue("const a = 1")
    })
    expect(screen.getByRole("status")).toHaveTextContent("Saved")

    vi.useFakeTimers()
    fireEvent.change(editor, { target: { value: "const a = 2" } })
    expect(screen.getByRole("status")).toHaveTextContent("Saving…")

    act(() => {
      vi.advanceTimersByTime(AUTOSAVE_DELAY_MS - 1)
    })
    expect(callsTo(fetchMock, "/rooms/ABC234/items/file-main/content", "PUT")).toHaveLength(0)

    act(() => {
      vi.advanceTimersByTime(1)
    })
    const puts = callsTo(fetchMock, "/rooms/ABC234/items/file-main/content", "PUT")
    expect(puts).toHaveLength(1)
    expect(puts[0][1]?.credentials).toBe("include")
    expect(JSON.parse(String(puts[0][1]?.body))).toEqual({ content: "const a = 2" })

    vi.useRealTimers()
    await waitFor(() => {
      expect(screen.getByRole("status")).toHaveTextContent("Saved")
    })
  })

  it("flushes pending edits on file switch without waiting for the debounce", async () => {
    const fetchMock = workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items: baseItems() })
      if (url === "/rooms/ABC234/items/file-main/content") {
        if (init?.method === "PUT") return jsonResponse(200, { content: "switched" })
        return jsonResponse(200, { content: "const a = 1" })
      }
      if (url === "/rooms/ABC234/items/file-util/content") {
        return jsonResponse(200, { content: "export const util = 1" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })
    const user = userEvent.setup()
    await user.click(screen.getByRole("button", { name: "Open main.ts" }))
    const editor = await screen.findByLabelText("Code editor")
    await waitFor(() => {
      expect(editor).toHaveValue("const a = 1")
    })

    fireEvent.change(editor, { target: { value: "switched" } })
    fireEvent.click(screen.getByRole("button", { name: "Open utils.ts" }))

    await waitFor(() => {
      expect(callsTo(fetchMock, "/rooms/ABC234/items/file-main/content", "PUT")).toHaveLength(1)
    })
    const puts = callsTo(fetchMock, "/rooms/ABC234/items/file-main/content", "PUT")
    expect(JSON.parse(String(puts[0][1]?.body))).toEqual({ content: "switched" })
    await waitFor(() => {
      expect(screen.getByLabelText("Code editor")).toHaveValue("export const util = 1")
    })
  })

  it("flushes pending edits on blur", async () => {
    const fetchMock = workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items: baseItems() })
      if (url === "/rooms/ABC234/items/file-main/content") {
        if (init?.method === "PUT") return jsonResponse(200, { content: "blurred" })
        return jsonResponse(200, { content: "const a = 1" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })
    const user = userEvent.setup()
    await user.click(screen.getByRole("button", { name: "Open main.ts" }))
    const editor = await screen.findByLabelText("Code editor")
    await waitFor(() => {
      expect(editor).toHaveValue("const a = 1")
    })

    fireEvent.change(editor, { target: { value: "blurred" } })
    fireEvent.blur(editor)

    await waitFor(() => {
      expect(callsTo(fetchMock, "/rooms/ABC234/items/file-main/content", "PUT")).toHaveLength(1)
    })
    await waitFor(() => {
      expect(screen.getByRole("status")).toHaveTextContent("Saved")
    })
  })

  it("broadcasts debounced editor changes to the room updates topic", async () => {
    workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items: baseItems() })
      if (url === "/rooms/ABC234/items/file-main/content") {
        if (init?.method === "PUT") return jsonResponse(200, { content: "const b = 2" })
        return jsonResponse(200, { content: "const a = 1" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })
    const user = userEvent.setup()
    await user.click(screen.getByRole("button", { name: "Open main.ts" }))
    const editor = await screen.findByLabelText("Code editor")
    await waitFor(() => {
      expect(editor).toHaveValue("const a = 1")
    })
    act(() => {
      stompState.clients.forEach((client) => client.config.onConnect?.())
    })

    vi.useFakeTimers()
    fireEvent.change(editor, { target: { value: "const b = 2" } })
    const editorPublishes = () =>
      stompState.clients
        .flatMap((client) => client.published)
        .filter((message) => message.destination === "/app/room/ABC234/editor")

    act(() => {
      vi.advanceTimersByTime(BROADCAST_DEBOUNCE_MS - 1)
    })
    expect(editorPublishes()).toHaveLength(0)
    act(() => {
      vi.advanceTimersByTime(1)
    })
    const publishes = editorPublishes()
    expect(publishes).toHaveLength(1)
    expect(JSON.parse(String(publishes[0].body))).toEqual({
      fileId: "file-main",
      content: "const b = 2",
    })
  })

  it("surfaces LIMIT_EXCEEDED and keeps unsaved content in the editor", async () => {
    workspaceFetch((url, init) => {
      if (url === "/rooms/ABC234/items") return jsonResponse(200, { items: baseItems() })
      if (url === "/rooms/ABC234/items/file-main/content") {
        if (init?.method === "PUT") return jsonResponse(400, { error: "LIMIT_EXCEEDED" })
        return jsonResponse(200, { content: "const a = 1" })
      }
      return undefined
    })
    renderApp()
    await screen.findByRole("tree", { name: "Workspace files" })
    const user = userEvent.setup()
    await user.click(screen.getByRole("button", { name: "Open main.ts" }))
    const editor = await screen.findByLabelText("Code editor")
    await waitFor(() => {
      expect(editor).toHaveValue("const a = 1")
    })

    fireEvent.change(editor, { target: { value: "const huge = true" } })
    fireEvent.blur(editor)

    await waitFor(() => {
      expect(screen.getByRole("status")).toHaveTextContent(
        "This file has more than 5,000 lines and can't be saved.",
      )
    })
    expect(screen.getByLabelText("Code editor")).toHaveValue("const huge = true")
  })
})

function HeartbeatHarness({ code = "ABC234", enabled = true }: { code?: string; enabled?: boolean }) {
  useRoomHeartbeat(code, enabled)
  return null
}

describe("useRoomHeartbeat", () => {
  it("publishes immediately and every 10s, reconnects cleanly, and deactivates on unmount", () => {
    vi.useFakeTimers()
    const view = render(<HeartbeatHarness />)

    expect(stompState.clients).toHaveLength(1)
    const client = stompState.clients[0]
    expect(client.activated).toBe(true)
    expect(client.config.brokerURL).toMatch(/^ws:\/\/.+\/ws-codelive$/)
    expect(client.config.reconnectDelay).toBe(5000)

    act(() => {
      client.config.onConnect?.()
    })
    expect(client.published).toHaveLength(1)
    expect(client.published[0]).toEqual({ destination: "/app/room/ABC234/heartbeat" })

    act(() => {
      vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    })
    expect(client.published).toHaveLength(2)
    act(() => {
      vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    })
    expect(client.published).toHaveLength(3)

    act(() => {
      client.config.onConnect?.()
    })
    expect(client.published).toHaveLength(4)
    act(() => {
      vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    })
    expect(client.published).toHaveLength(5)

    expect(client.published.every((message) => message.body === undefined && message.headers === undefined)).toBe(true)
    expect(client.published.every((message) => message.destination === "/app/room/ABC234/heartbeat")).toBe(true)
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)

    view.unmount()
    expect(client.deactivated).toBe(true)
    act(() => {
      vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS * 2)
    })
    expect(client.published).toHaveLength(5)
  })

  it("does not activate a client when disabled and handles socket callbacks without crashing", () => {
    vi.useFakeTimers()
    const disabled = render(<HeartbeatHarness enabled={false} />)
    expect(stompState.clients).toHaveLength(0)
    disabled.unmount()

    const view = render(<HeartbeatHarness />)
    const client = stompState.clients[0]
    act(() => {
      client.config.onConnect?.()
      client.config.onWebSocketClose?.()
      client.config.onStompError?.({})
      client.config.onWebSocketError?.({})
    })
    const publishedAfterClose = client.published.length
    act(() => {
      vi.advanceTimersByTime(HEARTBEAT_INTERVAL_MS)
    })
    expect(client.published).toHaveLength(publishedAfterClose)
    view.unmount()
  })
})
