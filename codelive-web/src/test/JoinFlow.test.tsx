import { render, screen, waitFor } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { MemoryRouter } from "react-router"
import { afterEach, describe, expect, it, vi } from "vitest"
import App from "@/App"
import { AuthProvider } from "@/features/auth/AuthContext"

vi.mock("@stomp/stompjs", () => ({
  Client: class {
    activate() {}
    deactivate() {
      return Promise.resolve()
    }
    subscribe() {
      return { unsubscribe() {} }
    }
  },
}))

vi.mock("@monaco-editor/react", () => ({
  default: () => null,
}))

type FetchArgs = [input: string, init?: RequestInit]

function jsonResponse(status: number, body?: unknown): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
  } as unknown as Response
}

function mockFetch(handler: (url: string, init?: RequestInit) => Response | Promise<Response>) {
  const fn = vi.fn((input: string, init?: RequestInit) => Promise.resolve(handler(input, init)))
  vi.stubGlobal("fetch", fn)
  return fn
}

function callsTo(fn: ReturnType<typeof mockFetch>, url: string): FetchArgs[] {
  return fn.mock.calls.filter(([input]) => input === url) as FetchArgs[]
}

function renderApp(initialPath: string) {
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

const anonymousWithLookup = (
  lookup: (url: string, init?: RequestInit) => Response | undefined,
  refresh?: (url: string, init?: RequestInit) => Response | undefined,
) =>
  mockFetch((url, init) => {
    const lookupHandled = lookup(url, init)
    if (lookupHandled) return lookupHandled
    const refreshHandled = refresh?.(url, init)
    if (refreshHandled) return refreshHandled
    if (url === "/auth/refresh") return jsonResponse(401, { error: "Unauthorized" })
    return jsonResponse(404, { error: "Not found" })
  })

afterEach(() => {
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
})

describe("Join routes", () => {
  it("redirects anonymous visitors from / to /join", async () => {
    anonymousWithLookup(() => undefined)
    renderApp("/")

    expect(await screen.findByRole("heading", { name: "Join a room" })).toBeInTheDocument()
    expect(screen.getByLabelText("Room code")).toHaveValue("")
    expect(screen.getByRole("link", { name: "Hosting a class? Sign in" })).toHaveAttribute("href", "/login")
    expect(screen.getByRole("link", { name: "New host? Create an account" })).toHaveAttribute(
      "href",
      "/register",
    )
  })

  it("prefills and normalizes the code from /join/:code", async () => {
    anonymousWithLookup(() => undefined)
    renderApp("/join/%20ab23cd%20")

    await waitFor(() => {
      expect(screen.getByLabelText("Room code")).toHaveValue("AB23CD")
    })
  })

  it("looks up an ACTIVE public room and shows metadata without a password field", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousWithLookup((url) => {
      if (url === "/rooms/AB23CD/lookup") {
        return jsonResponse(200, { code: "AB23CD", name: "Algorithms 101", isPrivate: false, status: "ACTIVE" })
      }
      return undefined
    })
    renderApp("/join")

    const input = await screen.findByLabelText("Room code")
    await user.type(input, "ab23cd")
    await user.click(screen.getByRole("button", { name: "Look up room" }))

    expect(await screen.findByRole("heading", { name: "Algorithms 101" })).toBeInTheDocument()
    expect(screen.getByText("Public room")).toBeInTheDocument()
    expect(screen.queryByLabelText("Room password")).not.toBeInTheDocument()
    expect(screen.getByLabelText("Nickname")).toBeInTheDocument()
    expect(screen.getByRole("button", { name: "Join room" })).toBeEnabled()

    const lookups = callsTo(fetchMock, "/rooms/AB23CD/lookup")
    expect(lookups).toHaveLength(1)
    const [, init] = lookups[0]
    expect(init?.method ?? "GET").toBe("GET")
    expect(init?.credentials).toBe("include")
    expect(new Headers(init?.headers).has("Authorization")).toBe(false)
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it("reveals a room password field for ACTIVE private rooms", async () => {
    const user = userEvent.setup()
    anonymousWithLookup((url) => {
      if (url === "/rooms/PR2345/lookup") {
        return jsonResponse(200, { code: "PR2345", name: "Private Seminar", isPrivate: true, status: "ACTIVE" })
      }
      return undefined
    })
    renderApp("/join/PR2345")

    await user.click(await screen.findByRole("button", { name: "Look up room" }))

    expect(await screen.findByRole("heading", { name: "Private Seminar" })).toBeInTheDocument()
    expect(screen.getByText("Private room")).toBeInTheDocument()
    const password = screen.getByLabelText("Room password")
    expect(password).toHaveAttribute("type", "password")
    expect(password).toHaveAttribute("autocomplete", "off")
  })

  it("shows accessible alerts for unknown and inactive rooms", async () => {
    const user = userEvent.setup()
    anonymousWithLookup((url) => {
      if (url === "/rooms/ZZZZ23/lookup") return jsonResponse(404, { error: "ROOM_NOT_FOUND" })
      if (url === "/rooms/QQQQ23/lookup") return jsonResponse(410, { error: "ROOM_INACTIVE" })
      return undefined
    })

    const first = renderApp("/join/ZZZZ23")
    await user.click(await screen.findByRole("button", { name: "Look up room" }))
    const notFound = await screen.findByRole("alert")
    expect(notFound).toHaveTextContent("We couldn't find a room with that code. Check the code and try again.")
    first.unmount()

    renderApp("/join/QQQQ23")
    await user.click(await screen.findByRole("button", { name: "Look up room" }))
    const inactive = await screen.findByRole("alert")
    expect(inactive).toHaveTextContent("This room is inactive. Ask your host to start it again.")
    expect(screen.queryByRole("heading", { name: /room/i, level: 2 })).not.toBeInTheDocument()
  })

  it("does not refresh or retry when a public lookup returns 401", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousWithLookup((url) => {
      if (url === "/rooms/AB23CD/lookup") return jsonResponse(401, { error: "Unauthorized" })
      return undefined
    })
    renderApp("/join/AB23CD")

    await user.click(await screen.findByRole("button", { name: "Look up room" }))

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "We couldn't look up that room. Check your connection and try again.",
    )
    expect(callsTo(fetchMock, "/rooms/AB23CD/lookup")).toHaveLength(1)
    expect(callsTo(fetchMock, "/auth/refresh")).toHaveLength(1)
    expect(fetchMock.mock.calls.some(([, init]) => init?.method === "POST" && init?.body)).toBe(false)
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it("shows a field error and skips the lookup for invalid room codes", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousWithLookup(() => undefined)
    renderApp("/join")

    await user.type(await screen.findByLabelText("Room code"), "abc")
    await user.click(screen.getByRole("button", { name: "Look up room" }))

    expect(screen.getByText("Enter a 6-character room code.")).toBeInTheDocument()
    expect(fetchMock.mock.calls.some(([url]) => String(url).startsWith("/rooms/"))).toBe(false)
  })

  it("joins a public room and navigates to the spectator view", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousWithLookup((url, init) => {
      if (url === "/rooms/AB23CD/lookup") {
        return jsonResponse(200, { code: "AB23CD", name: "Algorithms 101", isPrivate: false, status: "ACTIVE" })
      }
      if (url === "/rooms/AB23CD/join" && init?.method === "POST") {
        return jsonResponse(200, { code: "AB23CD", nickname: "Alice" })
      }
      if (url === "/rooms/AB23CD/watch/items") return jsonResponse(200, { items: [] })
      return undefined
    })
    renderApp("/join/AB23CD")

    await user.click(await screen.findByRole("button", { name: "Look up room" }))
    await user.type(await screen.findByLabelText("Nickname"), "Alice")
    await user.click(screen.getByRole("button", { name: "Join room" }))

    expect(await screen.findByRole("heading", { name: "Spectator view" })).toBeInTheDocument()
    const joins = callsTo(fetchMock, "/rooms/AB23CD/join")
    expect(joins).toHaveLength(1)
    expect(joins[0][1]?.credentials).toBe("include")
    expect(JSON.parse(String(joins[0][1]?.body))).toEqual({ nickname: "Alice" })
  })

  it("sends the room password for private rooms and shows join errors", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousWithLookup((url, init) => {
      if (url === "/rooms/PR2345/lookup") {
        return jsonResponse(200, { code: "PR2345", name: "Private Seminar", isPrivate: true, status: "ACTIVE" })
      }
      if (url === "/rooms/PR2345/join" && init?.method === "POST") {
        return jsonResponse(409, { error: "NICKNAME_TAKEN" })
      }
      return undefined
    })
    renderApp("/join/PR2345")

    await user.click(await screen.findByRole("button", { name: "Look up room" }))
    await user.type(await screen.findByLabelText("Nickname"), "Alice")
    await user.type(screen.getByLabelText("Room password"), "secret")
    await user.click(screen.getByRole("button", { name: "Join room" }))

    expect(await screen.findByRole("alert")).toHaveTextContent(
      "That nickname is already taken in this room. Try another one.",
    )
    const joins = callsTo(fetchMock, "/rooms/PR2345/join")
    expect(JSON.parse(String(joins[0][1]?.body))).toEqual({ nickname: "Alice", password: "secret" })
  })

  it("links to /join from login and register pages", async () => {
    anonymousWithLookup(() => undefined)
    const first = renderApp("/login")
    expect(
      await screen.findByRole("link", { name: "Joining a class? Enter a room code" }),
    ).toHaveAttribute("href", "/join")
    first.unmount()

    renderApp("/register")
    expect(
      await screen.findByRole("link", { name: "Joining a class? Enter a room code" }),
    ).toHaveAttribute("href", "/join")
  })
})
