import { render, screen, waitFor, within } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { MemoryRouter } from "react-router"
import { afterEach, describe, expect, it, vi } from "vitest"
import App from "@/App"
import { AuthProvider } from "@/features/auth/AuthContext"
import type { Room } from "@/features/rooms/roomApi"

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

function renderApp(initialPath = "/") {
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

function room(overrides: Partial<Room> = {}): Room {
  return {
    id: "r1",
    code: "ABC234",
    name: "Algorithms 101",
    isPrivate: false,
    status: "ACTIVE",
    createdAt: "2026-12-28T10:00:00Z",
    ...overrides,
  }
}

function hostFetch(
  extra: (url: string, init?: RequestInit) => Response | Promise<Response> | undefined,
) {
  return mockFetch((url, init) => {
    const handled = extra(url, init)
    if (handled) return handled
    if (url === "/auth/refresh") return jsonResponse(200, { id: "u1", email: "host@example.com" })
    if (url === "/auth/me") return jsonResponse(200, { id: "u1", email: "host@example.com" })
    if (url === "/rooms") return jsonResponse(200, [])
    return jsonResponse(404, { error: "Not found" })
  })
}

afterEach(() => {
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
})

describe("Host dashboard", () => {
  it("lists ACTIVE and INACTIVE rooms with status badges and workspace links", async () => {
    const rooms = [
      room({ id: "r1", code: "ABC234", name: "Algorithms 101", status: "ACTIVE" }),
      room({ id: "r2", code: "XYZ789", name: "Old Class", status: "INACTIVE", isPrivate: true }),
    ]
    const fetchMock = hostFetch((url, init) => {
      if (url === "/rooms" && (init?.method ?? "GET") === "GET") return jsonResponse(200, rooms)
      return undefined
    })
    renderApp()

    expect(await screen.findByText("Algorithms 101")).toBeInTheDocument()
    expect(screen.getByText("Old Class")).toBeInTheDocument()
    expect(screen.getByText("ABC234")).toBeInTheDocument()
    expect(screen.getByText("XYZ789")).toBeInTheDocument()
    expect(screen.getByText("ACTIVE")).toBeInTheDocument()
    expect(screen.getByText("INACTIVE")).toBeInTheDocument()
    expect(screen.getByRole("link", { name: "Open workspace for Algorithms 101" })).toHaveAttribute(
      "href",
      "/rooms/ABC234/workspace",
    )
    expect(screen.getByRole("link", { name: "Open workspace for Old Class" })).toHaveAttribute(
      "href",
      "/rooms/XYZ789/workspace",
    )
    expect(callsTo(fetchMock, "/rooms")).toHaveLength(1)
    expect(screen.getByRole("button", { name: "Delete Algorithms 101" })).toBeEnabled()
    expect(screen.getByRole("button", { name: "Delete Old Class" })).toBeEnabled()
  })

  it("shows a loading status until the room list resolves", async () => {
    let resolveRooms: ((res: Response) => void) | undefined
    hostFetch((url, init) => {
      if (url === "/rooms" && (init?.method ?? "GET") === "GET") {
        return new Promise<Response>((resolve) => {
          resolveRooms = resolve
        })
      }
      return undefined
    })
    renderApp()

    expect(await screen.findByText("Loading your rooms…")).toBeInTheDocument()
    resolveRooms?.(jsonResponse(200, []))
    expect(await screen.findByText("No rooms yet")).toBeInTheDocument()
  })

  it("surfaces a load error with a retry action", async () => {
    const user = userEvent.setup()
    let calls = 0
    hostFetch((url, init) => {
      if (url === "/rooms" && (init?.method ?? "GET") === "GET") {
        calls += 1
        if (calls === 1) return jsonResponse(500, { error: "REQUEST_FAILED" })
        return jsonResponse(200, [room()])
      }
      return undefined
    })
    renderApp()

    const alert = await screen.findByRole("alert")
    expect(alert).toHaveTextContent("We couldn't load your rooms. Check your connection and try again.")
    await user.click(screen.getByRole("button", { name: "Try again" }))
    expect(await screen.findByText("Algorithms 101")).toBeInTheDocument()
  })

  it("shows the empty state when the host has no rooms", async () => {
    hostFetch(() => undefined)
    renderApp()

    expect(await screen.findByText("No rooms yet")).toBeInTheDocument()
    expect(screen.getByText("Create your first room above to start sharing code.")).toBeInTheDocument()
  })
})

describe("CreateRoomForm", () => {
  it("validates the room name and does not post invalid input", async () => {
    const user = userEvent.setup()
    const fetchMock = hostFetch(() => undefined)
    renderApp()

    await user.click(await screen.findByRole("button", { name: "Create room" }))
    expect(screen.getByText("Enter a room name.")).toHaveAttribute("id", "room-name-error")
    expect(callsTo(fetchMock, "/rooms", "POST")).toHaveLength(0)

    await user.type(screen.getByLabelText("Room name"), "x".repeat(101))
    await user.click(screen.getByRole("button", { name: "Create room" }))
    expect(screen.getByText("Room name must be 100 characters or fewer.")).toBeInTheDocument()
    expect(callsTo(fetchMock, "/rooms", "POST")).toHaveLength(0)
  })

  it("creates a public room with a trimmed name and refreshes the list", async () => {
    const user = userEvent.setup()
    const rooms: Room[] = []
    const fetchMock = hostFetch((url, init) => {
      if (url === "/rooms" && (init?.method ?? "GET") === "GET") return jsonResponse(200, rooms)
      if (url === "/rooms" && init?.method === "POST") {
        const created = room({ id: "r9", code: "NEW234", name: "Algorithms 101" })
        rooms.push(created)
        return jsonResponse(201, created)
      }
      return undefined
    })
    renderApp()

    const nameInput = await screen.findByLabelText("Room name")
    await user.type(nameInput, "  Algorithms 101  ")
    expect(screen.getByRole("radio", { name: /Public/ })).toBeChecked()
    expect(screen.queryByLabelText("Room password")).not.toBeInTheDocument()
    await user.click(screen.getByRole("button", { name: "Create room" }))

    expect(await screen.findByText("NEW234")).toBeInTheDocument()
    const posts = callsTo(fetchMock, "/rooms", "POST")
    expect(posts).toHaveLength(1)
    const [, init] = posts[0]
    expect(init?.credentials).toBe("include")
    expect(new Headers(init?.headers).has("Authorization")).toBe(false)
    expect(JSON.parse(String(init?.body))).toEqual({ name: "Algorithms 101", accessMode: "PUBLIC" })
    expect(nameInput).toHaveValue("")
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it("reveals a conditional password field for private rooms and validates it", async () => {
    const user = userEvent.setup()
    const rooms: Room[] = []
    const fetchMock = hostFetch((url, init) => {
      if (url === "/rooms" && (init?.method ?? "GET") === "GET") return jsonResponse(200, rooms)
      if (url === "/rooms" && init?.method === "POST") {
        const created = room({ id: "r8", code: "PRV234", name: "Private Seminar", isPrivate: true })
        rooms.push(created)
        return jsonResponse(201, created)
      }
      return undefined
    })
    renderApp()

    await user.type(await screen.findByLabelText("Room name"), "Private Seminar")
    await user.click(screen.getByRole("radio", { name: /Private/ }))
    const password = screen.getByLabelText("Room password")
    expect(password).toHaveAttribute("type", "password")
    expect(password).toHaveAttribute("autocomplete", "new-password")

    await user.click(screen.getByRole("button", { name: "Create room" }))
    expect(screen.getByText("Password must be between 8 and 128 characters.")).toBeInTheDocument()
    expect(callsTo(fetchMock, "/rooms", "POST")).toHaveLength(0)

    await user.type(password, "short")
    await user.click(screen.getByRole("button", { name: "Create room" }))
    expect(callsTo(fetchMock, "/rooms", "POST")).toHaveLength(0)
    expect(password).toHaveAttribute("aria-invalid", "true")

    await user.type(password, " horse battery")
    await user.click(screen.getByRole("button", { name: "Create room" }))
    expect(await screen.findByText("PRV234")).toBeInTheDocument()
    const posts = callsTo(fetchMock, "/rooms", "POST")
    expect(posts).toHaveLength(1)
    expect(JSON.parse(String(posts[0][1]?.body))).toEqual({
      name: "Private Seminar",
      accessMode: "PRIVATE",
      password: "short horse battery",
    })
  })

  it("shows a focused error alert when room creation fails", async () => {
    const user = userEvent.setup()
    hostFetch((url, init) => {
      if (url === "/rooms" && init?.method === "POST") {
        return jsonResponse(400, { error: "INVALID_REQUEST" })
      }
      return undefined
    })
    renderApp()

    await user.type(await screen.findByLabelText("Room name"), "Algorithms 101")
    await user.click(screen.getByRole("button", { name: "Create room" }))

    const form = screen.getByRole("button", { name: "Create room" }).closest("form")
    const alert = await within(form as HTMLElement).findByRole("alert")
    expect(alert).toHaveTextContent("We couldn't create the room. Check your details and try again.")
    await waitFor(() => {
      expect(alert).toHaveFocus()
    })
  })
})

describe("Room deletion", () => {
  it("requires confirmation dialog before deleting and refreshes the list on success", async () => {
    const user = userEvent.setup()
    const rooms = [room({ code: "XYZ789", name: "Old Class", status: "INACTIVE" })]
    const fetchMock = hostFetch((url, init) => {
      if (url === "/rooms" && (init?.method ?? "GET") === "GET") return jsonResponse(200, rooms)
      if (url === "/rooms/XYZ789" && init?.method === "DELETE") {
        rooms.length = 0
        return jsonResponse(204)
      }
      return undefined
    })
    renderApp()

    await user.click(await screen.findByRole("button", { name: "Delete Old Class" }))
    const dialog = await screen.findByRole("dialog")
    expect(within(dialog).getByRole("heading", { name: "Delete room?" })).toBeInTheDocument()
    expect(dialog).toHaveTextContent(
      'This permanently deletes "Old Class" (XYZ789) and its files. This cannot be undone.',
    )
    expect(callsTo(fetchMock, "/rooms/XYZ789", "DELETE")).toHaveLength(0)

    await user.click(within(dialog).getByRole("button", { name: "Cancel" }))
    await waitFor(() => {
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument()
    })
    expect(callsTo(fetchMock, "/rooms/XYZ789", "DELETE")).toHaveLength(0)

    await user.click(screen.getByRole("button", { name: "Delete Old Class" }))
    const reopened = await screen.findByRole("dialog")
    await user.click(within(reopened).getByRole("button", { name: "Delete room" }))

    expect(await screen.findByText("No rooms yet")).toBeInTheDocument()
    const deletes = callsTo(fetchMock, "/rooms/XYZ789", "DELETE")
    expect(deletes).toHaveLength(1)
    expect(deletes[0][1]?.credentials).toBe("include")
    await waitFor(() => {
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument()
    })
  })

  it("surfaces ROOM_ACTIVE as an accessible alert inside the dialog", async () => {
    const user = userEvent.setup()
    hostFetch((url, init) => {
      if (url === "/rooms" && (init?.method ?? "GET") === "GET") {
        return jsonResponse(200, [room({ code: "ABC234", name: "Live Room", status: "ACTIVE" })])
      }
      if (url === "/rooms/ABC234" && init?.method === "DELETE") {
        return jsonResponse(409, { error: "ROOM_ACTIVE" })
      }
      return undefined
    })
    renderApp()

    await user.click(await screen.findByRole("button", { name: "Delete Live Room" }))
    const dialog = await screen.findByRole("dialog")
    await user.click(within(dialog).getByRole("button", { name: "Delete room" }))

    const alert = await within(dialog).findByRole("alert")
    expect(alert).toHaveTextContent("This room is still active. Stop sharing before deleting it.")
    await waitFor(() => {
      expect(alert).toHaveFocus()
    })
    expect(screen.getByRole("dialog")).toBeInTheDocument()
    expect(screen.getByText("Live Room")).toBeInTheDocument()
  })
})
