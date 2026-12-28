import { render, screen, waitFor } from "@testing-library/react"
import userEvent from "@testing-library/user-event"
import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { MemoryRouter } from "react-router"
import { afterEach, describe, expect, it, vi } from "vitest"
import App from "@/App"
import { AuthProvider } from "@/features/auth/AuthContext"
import { apiFetch } from "@/lib/api"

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

const anonymousUntilLogin = (extra?: (url: string, init?: RequestInit) => Response | undefined) =>
  mockFetch((url, init) => {
    const handled = extra?.(url, init)
    if (handled) return handled
    if (url === "/auth/refresh") return jsonResponse(401, { error: "Unauthorized" })
    if (url === "/rooms" && (init?.method ?? "GET") === "GET") return jsonResponse(200, [])
    return jsonResponse(404, { error: "Not found" })
  })

afterEach(() => {
  vi.unstubAllGlobals()
  localStorage.clear()
  sessionStorage.clear()
})

describe("apiFetch transport", () => {
  it("sends credentials include, no Authorization header, and retries once after refresh on 401", async () => {
    let meCalls = 0
    const fetchMock = mockFetch((url) => {
      if (url === "/auth/refresh") return jsonResponse(200, { id: "u1", email: "a@example.com" })
      if (url === "/auth/me") {
        meCalls += 1
        return meCalls === 1
          ? jsonResponse(401, { error: "Unauthorized" })
          : jsonResponse(200, { id: "u1", email: "a@example.com" })
      }
      return jsonResponse(404)
    })

    const res = await apiFetch("/auth/me")
    expect(res.status).toBe(200)
    expect(callsTo(fetchMock, "/auth/refresh")).toHaveLength(1)
    expect(callsTo(fetchMock, "/auth/me")).toHaveLength(2)

    for (const [, init] of fetchMock.mock.calls as FetchArgs[]) {
      expect(init?.credentials).toBe("include")
      expect(new Headers(init?.headers).has("Authorization")).toBe(false)
    }
  })

  it("dedupes concurrent refresh calls into a single flight", async () => {
    let resolveRefresh: ((res: Response) => void) | undefined
    const fetchMock = mockFetch((url) => {
      if (url === "/auth/refresh") {
        return new Promise<Response>((resolve) => {
          resolveRefresh = resolve
        })
      }
      if (url === "/auth/me") {
        return jsonResponse(401, { error: "Unauthorized" })
      }
      return jsonResponse(404)
    })

    const first = apiFetch("/auth/me")
    const second = apiFetch("/auth/me")
    await waitFor(() => {
      expect(callsTo(fetchMock, "/auth/me")).toHaveLength(2)
    })
    resolveRefresh?.(jsonResponse(200, { id: "u1", email: "a@example.com" }))
    await Promise.all([first, second])

    expect(callsTo(fetchMock, "/auth/refresh")).toHaveLength(1)
  })

  it("sets Content-Type application/json for JSON requests", async () => {
    const fetchMock = mockFetch(() => jsonResponse(201, { id: "u1", email: "a@example.com" }))
    await apiFetch("/auth/register", { method: "POST", body: "{}" })

    const [, init] = fetchMock.mock.calls[0] as FetchArgs
    expect(new Headers(init?.headers).get("Content-Type")).toBe("application/json")
    expect(init?.credentials).toBe("include")
  })

  it("does not refresh or retry when /auth/login returns 401", async () => {
    const fetchMock = mockFetch((url) => {
      if (url === "/auth/login") {
        return jsonResponse(401, { error: "Invalid email or password. Check your details and try again." })
      }
      if (url === "/auth/refresh") return jsonResponse(200, { id: "u1", email: "a@example.com" })
      return jsonResponse(404)
    })

    const res = await apiFetch("/auth/login", {
      method: "POST",
      body: JSON.stringify({ email: "a@example.com", password: "wrong" }),
    })

    expect(res.status).toBe(401)
    expect(callsTo(fetchMock, "/auth/login")).toHaveLength(1)
    expect(callsTo(fetchMock, "/auth/refresh")).toHaveLength(0)
  })
})

describe("Auth bootstrap and guard", () => {
  it("ends anonymous and redirects / to the join page when refresh fails", async () => {
    anonymousUntilLogin()
    renderApp("/")

    expect(screen.getByRole("status")).toHaveTextContent("Checking your session…")
    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "Join a room" })).toBeInTheDocument()
    })
    expect(
      screen.queryByText("Your session has expired. Sign in again to continue."),
    ).not.toBeInTheDocument()
  })

  it("renders the protected host shell when refresh and /auth/me succeed", async () => {
    let resolveRefresh: ((res: Response) => void) | undefined
    mockFetch((url) => {
      if (url === "/auth/refresh") {
        return new Promise<Response>((resolve) => {
          resolveRefresh = resolve
        })
      }
      if (url === "/auth/me") return jsonResponse(200, { id: "u1", email: "host@example.com" })
      if (url === "/rooms") return jsonResponse(200, [])
      return jsonResponse(404)
    })

    renderApp("/")
    expect(screen.getByRole("status")).toHaveTextContent("Checking your session…")

    resolveRefresh?.(jsonResponse(200, { id: "u1", email: "host@example.com" }))
    await waitFor(() => {
      expect(screen.getByText("Signed in as host@example.com")).toBeInTheDocument()
    })
    expect(await screen.findByText("No rooms yet")).toBeInTheDocument()
    expect(screen.getByText("Create your first room above to start sharing code.")).toBeInTheDocument()
  })

  it("shows the session-expired notice on login when /auth/me fails after refresh", async () => {
    mockFetch((url) => {
      if (url === "/auth/refresh") return jsonResponse(200, { id: "u1", email: "host@example.com" })
      if (url === "/auth/me") return jsonResponse(401, { error: "Unauthorized" })
      return jsonResponse(404)
    })

    renderApp("/login")
    await waitFor(() => {
      expect(
        screen.getByText("Your session has expired. Sign in again to continue."),
      ).toBeInTheDocument()
    })
    expect(screen.getByRole("heading", { name: "Sign in to Codelive" })).toBeInTheDocument()
  })

  it("shows the loading status on /login during bootstrap", async () => {
    let resolveRefresh: ((res: Response) => void) | undefined
    mockFetch((url) => {
      if (url === "/auth/refresh") {
        return new Promise<Response>((resolve) => {
          resolveRefresh = resolve
        })
      }
      return jsonResponse(404)
    })

    renderApp("/login")
    expect(screen.getByRole("status")).toHaveTextContent("Checking your session…")
    expect(screen.queryByRole("heading", { name: "Sign in to Codelive" })).not.toBeInTheDocument()

    resolveRefresh?.(jsonResponse(401, { error: "Unauthorized" }))
    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "Sign in to Codelive" })).toBeInTheDocument()
    })
  })

  it("redirects authenticated users away from /login and /register", async () => {
    mockFetch((url) => {
      if (url === "/auth/refresh") return jsonResponse(200, { id: "u1", email: "host@example.com" })
      if (url === "/auth/me") return jsonResponse(200, { id: "u1", email: "host@example.com" })
      if (url === "/rooms") return jsonResponse(200, [])
      return jsonResponse(404)
    })

    renderApp("/login")
    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "No rooms yet" })).toBeInTheDocument()
    })
    expect(screen.getByText("Signed in as host@example.com")).toBeInTheDocument()
  })
})

describe("LoginPage", () => {
  it("renders empty labeled fields with no errors and submits credentials", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousUntilLogin((url) => {
      if (url === "/auth/login") return jsonResponse(200, { id: "u1", email: "host@example.com" })
      return undefined
    })

    renderApp("/login")
    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "Sign in to Codelive" })).toBeInTheDocument()
    })
    const email = screen.getByLabelText("Email")
    const password = screen.getByLabelText("Password")
    expect(email).toHaveValue("")
    expect(password).toHaveValue("")
    expect(screen.queryByRole("alert")).not.toBeInTheDocument()
    expect(screen.getByRole("button", { name: "Sign in" })).toBeEnabled()

    await user.type(email, "host@example.com")
    await user.type(password, "correct horse battery")
    await user.click(screen.getByRole("button", { name: "Sign in" }))

    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "No rooms yet" })).toBeInTheDocument()
    })
    const loginCalls = callsTo(fetchMock, "/auth/login")
    expect(loginCalls).toHaveLength(1)
    const [, init] = loginCalls[0]
    expect(init?.method).toBe("POST")
    expect(init?.credentials).toBe("include")
    expect(JSON.parse(String(init?.body))).toEqual({
      email: "host@example.com",
      password: "correct horse battery",
    })
    expect(localStorage.length).toBe(0)
    expect(sessionStorage.length).toBe(0)
  })

  it("shows generic invalid-credentials alert and moves focus to it on 401", async () => {
    const user = userEvent.setup()
    anonymousUntilLogin((url) => {
      if (url === "/auth/login") return jsonResponse(401, { error: "Invalid email or password. Check your details and try again." })
      return undefined
    })

    renderApp("/login")
    const email = await screen.findByLabelText("Email")
    await user.type(email, "host@example.com")
    await user.type(screen.getByLabelText("Password"), "wrong password!")
    await user.click(screen.getByRole("button", { name: "Sign in" }))

    const alert = await screen.findByRole("alert")
    expect(alert).toHaveTextContent("Invalid email or password. Check your details and try again.")
    await waitFor(() => {
      expect(alert).toHaveFocus()
    })
    expect(screen.getByRole("heading", { name: "Sign in to Codelive" })).toBeInTheDocument()
  })

  it("shows pending label with aria-busy while submitting", async () => {
    const user = userEvent.setup()
    let resolveLogin: ((res: Response) => void) | undefined
    anonymousUntilLogin((url) => {
      if (url === "/auth/login") {
        return new Promise<Response>((resolve) => {
          resolveLogin = resolve
        }) as unknown as Response
      }
      return undefined
    })

    renderApp("/login")
    await user.type(await screen.findByLabelText("Email"), "host@example.com")
    await user.type(screen.getByLabelText("Password"), "correct horse battery")
    await user.click(screen.getByRole("button", { name: "Sign in" }))

    const pending = await screen.findByRole("button", { name: "Signing in…" })
    expect(pending).toBeDisabled()
    expect(pending).toHaveAttribute("aria-busy", "true")

    resolveLogin?.(jsonResponse(200, { id: "u1", email: "host@example.com" }))
    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "No rooms yet" })).toBeInTheDocument()
    })
  })

  it("validates empty password only on that field and preserves typed email", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousUntilLogin()

    renderApp("/login")
    const email = await screen.findByLabelText("Email")
    await user.type(email, "host@example.com")
    await user.click(screen.getByRole("button", { name: "Sign in" }))

    const password = screen.getByLabelText("Password")
    expect(password).toHaveAttribute("aria-invalid", "true")
    expect(password).toHaveAttribute("aria-describedby", "password-error")
    expect(screen.getByText("Enter your password.")).toHaveAttribute("id", "password-error")
    expect(email).not.toHaveAttribute("aria-invalid", "true")
    expect(email).toHaveValue("host@example.com")
    expect(callsTo(fetchMock, "/auth/login")).toHaveLength(0)
  })

  it("toggles password visibility with accessible names and aria-pressed", async () => {
    const user = userEvent.setup()
    anonymousUntilLogin()
    renderApp("/login")

    const password = await screen.findByLabelText("Password")
    expect(password).toHaveAttribute("type", "password")
    const show = screen.getByRole("button", { name: "Show password" })
    expect(show).toHaveAttribute("aria-pressed", "false")

    await user.click(show)
    expect(password).toHaveAttribute("type", "text")
    const hide = screen.getByRole("button", { name: "Hide password" })
    expect(hide).toHaveAttribute("aria-pressed", "true")
  })
})

describe("RegisterPage", () => {
  it("renders labels and helper text, then registers and navigates", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousUntilLogin((url) => {
      if (url === "/auth/register") return jsonResponse(201, { id: "u2", email: "new@example.com" })
      return undefined
    })

    renderApp("/register")
    expect(await screen.findByRole("heading", { name: "Create your host account" })).toBeInTheDocument()
    expect(screen.getByLabelText("Email")).toHaveValue("")
    expect(screen.getByLabelText("Password")).toHaveValue("")
    expect(screen.getByText("Use a strong password you don't reuse elsewhere.")).toBeInTheDocument()
    expect(screen.getByRole("button", { name: "Create account" })).toBeEnabled()
    expect(screen.queryByRole("alert")).not.toBeInTheDocument()

    await user.type(screen.getByLabelText("Email"), "new@example.com")
    await user.type(screen.getByLabelText("Password"), "correct horse battery")
    await user.click(screen.getByRole("button", { name: "Create account" }))

    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "No rooms yet" })).toBeInTheDocument()
    })
    const registerCalls = callsTo(fetchMock, "/auth/register")
    expect(registerCalls).toHaveLength(1)
    expect(registerCalls[0][1]?.credentials).toBe("include")
    expect(JSON.parse(String(registerCalls[0][1]?.body))).toEqual({
      email: "new@example.com",
      password: "correct horse battery",
    })
  })

  it("blocks short passwords with a field error and no request", async () => {
    const user = userEvent.setup()
    const fetchMock = anonymousUntilLogin()
    renderApp("/register")

    await user.type(await screen.findByLabelText("Email"), "new@example.com")
    await user.type(screen.getByLabelText("Password"), "short")
    await user.click(screen.getByRole("button", { name: "Create account" }))

    const password = screen.getByLabelText("Password")
    expect(password).toHaveAttribute("aria-invalid", "true")
    expect(password.getAttribute("aria-describedby")?.split(" ")).toEqual(
      expect.arrayContaining(["password-error", "password-helper"]),
    )
    expect(screen.getByText("Password must be between 8 and 128 characters.")).toHaveAttribute(
      "id",
      "password-error",
    )
    expect(callsTo(fetchMock, "/auth/register")).toHaveLength(0)
  })

  it("shows registration failure alert and pending label with aria-busy", async () => {
    const user = userEvent.setup()
    let resolveRegister: ((res: Response) => void) | undefined
    let registerCall = 0
    anonymousUntilLogin((url) => {
      if (url === "/auth/register") {
        registerCall += 1
        if (registerCall === 1) {
          return new Promise<Response>((resolve) => {
            resolveRegister = resolve
          }) as unknown as Response
        }
      }
      return undefined
    })

    renderApp("/register")
    await user.type(await screen.findByLabelText("Email"), "taken@example.com")
    await user.type(screen.getByLabelText("Password"), "correct horse battery")
    await user.click(screen.getByRole("button", { name: "Create account" }))

    const pending = await screen.findByRole("button", { name: "Creating account…" })
    expect(pending).toBeDisabled()
    expect(pending).toHaveAttribute("aria-busy", "true")

    resolveRegister?.(jsonResponse(409, { error: "duplicate" }))
    const alert = await screen.findByRole("alert")
    expect(alert).toHaveTextContent(
      "We couldn't create your account. Check your email and password and try again.",
    )
    await waitFor(() => {
      expect(alert).toHaveFocus()
    })
    expect(screen.getByRole("heading", { name: "Create your host account" })).toBeInTheDocument()
  })
})

describe("Host shell", () => {
  it("omits signed-in label when email is missing and signs out to join", async () => {
    const user = userEvent.setup()
    const fetchMock = mockFetch((url, init) => {
      if (url === "/auth/refresh") return jsonResponse(200, { id: "u1" })
      if (url === "/auth/me") return jsonResponse(200, { id: "u1" })
      if (url === "/rooms") return jsonResponse(200, [])
      if (url === "/auth/logout" && init?.method === "POST") return jsonResponse(204)
      return jsonResponse(404)
    })

    renderApp("/")
    await waitFor(() => {
      expect(screen.getByRole("button", { name: "Sign out" })).toBeInTheDocument()
    })
    expect(screen.queryByText(/Signed in as/)).not.toBeInTheDocument()
    expect(await screen.findByRole("heading", { name: "No rooms yet" })).toBeInTheDocument()

    await user.click(screen.getByRole("button", { name: "Sign out" }))
    await waitFor(() => {
      expect(screen.getByRole("heading", { name: "Join a room" })).toBeInTheDocument()
    })
    const logoutCalls = callsTo(fetchMock, "/auth/logout")
    expect(logoutCalls).toHaveLength(1)
    expect(logoutCalls[0][1]?.credentials).toBe("include")
  })
})
