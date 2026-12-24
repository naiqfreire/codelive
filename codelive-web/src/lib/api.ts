let refreshInFlight: Promise<boolean> | null = null

export function refreshSession(): Promise<boolean> {
  refreshInFlight ??= fetch("/auth/refresh", { method: "POST", credentials: "include" })
    .then((res) => res.ok)
    .finally(() => {
      refreshInFlight = null
    })
  return refreshInFlight
}

export async function apiFetch(input: string, init: RequestInit = {}): Promise<Response> {
  const send = () => {
    const headers = new Headers(init.headers)
    if (input !== "/auth/refresh" && !headers.has("Content-Type")) {
      headers.set("Content-Type", "application/json")
    }
    return fetch(input, {
      ...init,
      credentials: "include",
      headers,
    })
  }
  let res = await send()
  const refreshable = res.status === 401 && input !== "/auth/refresh" && input !== "/auth/login"
  if (refreshable && (await refreshSession())) {
    res = await send()
  }
  return res
}
