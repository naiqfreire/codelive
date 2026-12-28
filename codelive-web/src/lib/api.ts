let refreshInFlight: Promise<boolean> | null = null

export function refreshSession(): Promise<boolean> {
  refreshInFlight ??= fetch("/auth/refresh", { method: "POST", credentials: "include" })
    .then((res) => res.ok)
    .finally(() => {
      refreshInFlight = null
    })
  return refreshInFlight
}

function requestInit(input: string, init: RequestInit): RequestInit {
  const headers = new Headers(init.headers)
  if (input !== "/auth/refresh" && !headers.has("Content-Type")) {
    headers.set("Content-Type", "application/json")
  }
  return { ...init, credentials: "include", headers }
}

export function publicFetch(input: string, init: RequestInit = {}): Promise<Response> {
  return fetch(input, requestInit(input, init))
}

export async function apiFetch(input: string, init: RequestInit = {}): Promise<Response> {
  let res = await fetch(input, requestInit(input, init))
  const refreshable = res.status === 401 && input !== "/auth/refresh" && input !== "/auth/login"
  if (refreshable && (await refreshSession())) {
    res = await fetch(input, requestInit(input, init))
  }
  return res
}
