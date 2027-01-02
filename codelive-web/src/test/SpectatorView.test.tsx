import { act, render, screen, waitFor } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { MemoryRouter } from "react-router"
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest"
import App from "@/App"

type Subscription = {
  destination: string
  handler: (message: { body: string }) => void
}

type MockStompClient = {
  config: {
    brokerURL: string
    reconnectDelay: number
    onConnect?: () => void
    onWebSocketClose?: () => void
    onStompError?: (frame: unknown) => void
    onWebSocketError?: (event: unknown) => void
  }
  subscriptions: Subscription[]
  activated: boolean
  deactivated: boolean
}

const stompState = vi.hoisted(() => ({ clients: [] as MockStompClient[] }))

vi.mock("@stomp/stompjs", () => {
  class Client {
    config: MockStompClient["config"]
    subscriptions: Subscription[] = []
    activated = false
    deactivated = false

    constructor(config: MockStompClient["config"]) {
      this.config = config
      stompState.clients.push(this as unknown as MockStompClient)
    }

    activate() {
      this.activated = true
    }

    subscribe(destination: string, handler: Subscription["handler"]) {
      this.subscriptions.push({ destination, handler })
      return { unsubscribe: () => {} }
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
    theme?: string
    options?: { readOnly?: boolean; fontSize?: number }
  }
  return {
    default: ({ value, theme, options }: MockEditorProps) =>
      React.createElement("textarea", {
        "aria-label": "Code editor",
        readOnly: options?.readOnly,
        "data-theme": theme,
        "data-font-size": options?.fontSize,
        value: value ?? "",
        onChange: () => {},
      }),
  }
})

function jsonResponse(status: number, body?: unknown): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => (body === undefined ? undefined : structuredClone(body)),
  } as unknown as Response
}

function mockFetch(handler: (url: string, init?: RequestInit) => Response | undefined) {
  const fn = vi.fn((input: string, init?: RequestInit) => Promise.resolve(handler(input, init)))
  vi.stubGlobal("fetch", fn)
  return fn
}

function renderSpectator(path = "/watch/AB23CD") {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  })
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[path]}>
        <App />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

const watchItems = [
  { id: "f-src", parentId: null, name: "src", type: "FOLDER", extension: null },
  { id: "f-main", parentId: "f-src", name: "main", type: "FILE", extension: "ts" },
  { id: "f-notes", parentId: "f-src", name: "notes", type: "FILE", extension: "md" },
]

beforeEach(() => {
  stompState.clients.length = 0
})

afterEach(() => {
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
  stompState.clients.length = 0
})

describe("Spectator room view", () => {
  it("loads watched files read-only and keeps viewer settings independent", async () => {
    const user = userEvent.setup()
    const fetchMock = mockFetch((url, init) => {
      if (url === "/rooms/AB23CD/watch/items") return jsonResponse(200, { items: watchItems })
      if (url === "/rooms/AB23CD/watch/items/f-main/content") {
        return jsonResponse(200, { content: "const a = 1" })
      }
      if (url === "/rooms/AB23CD/watch/items/f-notes/content") {
        return jsonResponse(200, { content: "# Notes" })
      }
      if (init?.method && init.method !== "GET") return jsonResponse(405, { error: "FORBIDDEN" })
      return undefined
    })
    renderSpectator()

    expect(await screen.findByRole("heading", { name: "Spectator view" })).toBeInTheDocument()
    expect(await screen.findByText("AB23CD")).toBeInTheDocument()
    const editor = (await screen.findByLabelText("Code editor")) as HTMLTextAreaElement
    await waitFor(() => expect(editor.value).toBe("const a = 1"))
    expect(editor).toHaveAttribute("readonly")
    expect(editor).toHaveAttribute("data-theme", "vs-dark")
    expect(editor).toHaveAttribute("data-font-size", "14")
    expect(screen.getByRole("button", { name: "main.ts" })).toHaveAttribute("aria-current", "true")

    await user.selectOptions(screen.getByLabelText("Viewer theme"), "light")
    await user.click(screen.getByRole("button", { name: "Increase font size" }))
    await user.click(screen.getByRole("button", { name: "Increase font size" }))
    await user.click(screen.getByRole("button", { name: "Decrease font size" }))
    expect(editor).toHaveAttribute("data-theme", "light")
    expect(editor).toHaveAttribute("data-font-size", "15")

    await user.click(screen.getByRole("button", { name: "notes.md" }))
    await waitFor(() => expect(editor.value).toBe("# Notes"))

    const writes = fetchMock.mock.calls.filter(([, init]) => init?.method && init.method !== "GET")
    expect(writes).toHaveLength(0)
  })

  it("subscribes to host updates and applies live content without persisting", async () => {
    mockFetch((url) => {
      if (url === "/rooms/AB23CD/watch/items") return jsonResponse(200, { items: watchItems })
      if (url === "/rooms/AB23CD/watch/items/f-main/content") {
        return jsonResponse(200, { content: "const a = 1" })
      }
      return undefined
    })
    renderSpectator()

    const editor = (await screen.findByLabelText("Code editor")) as HTMLTextAreaElement
    await waitFor(() => expect(editor.value).toBe("const a = 1"))
    const client = stompState.clients[0]
    expect(client.activated).toBe(true)
    expect(client.config.brokerURL).toMatch(/^ws:\/\/.+\/ws-codelive$/)
    expect(client.config.reconnectDelay).toBe(5000)

    act(() => {
      client.config.onConnect?.()
    })
    expect(client.subscriptions).toHaveLength(1)
    const subscription = client.subscriptions[0]
    expect(subscription.destination).toBe("/topic/room/AB23CD/updates")
    expect(screen.getByText("Live")).toBeInTheDocument()

    act(() => {
      subscription.handler({ body: "not json" })
      subscription.handler({
        body: JSON.stringify({
          fileId: "f-main",
          content: "const live = 2",
          checksum: "abc",
          timestamp: "2026-12-28T00:00:00Z",
        }),
      })
    })
    expect(editor.value).toBe("const live = 2")

    act(() => {
      client.config.onWebSocketClose?.()
    })
    expect(screen.getByText("Reconnecting…")).toBeInTheDocument()
  })

  it("shows an accessible recovery state when the room is no longer watchable", async () => {
    mockFetch((url) => {
      if (url === "/rooms/AB23CD/watch/items") return jsonResponse(410, { error: "ROOM_INACTIVE" })
      return undefined
    })
    renderSpectator()

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "We couldn't load this room. Join again or check your connection.",
    )
    expect(screen.getByRole("link", { name: "Join a room" })).toHaveAttribute("href", "/join")
  })
})
