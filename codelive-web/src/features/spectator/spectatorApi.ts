import { publicFetch } from "@/lib/api"
import { normalizeRoomCode, RoomApiError, type WorkspaceItem } from "@/features/rooms/roomApi"

export type JoinResult = {
  code: string
  nickname: string
}

async function toError(res: Response): Promise<RoomApiError> {
  let code = "REQUEST_FAILED"
  try {
    const body = (await res.json()) as { error?: string }
    if (body?.error) {
      code = body.error
    }
  } catch {
    code = "REQUEST_FAILED"
  }
  return new RoomApiError(res.status, code)
}

async function expectJson<T>(res: Response): Promise<T> {
  if (!res.ok) {
    throw await toError(res)
  }
  return (await res.json()) as T
}

function roomPath(code: string, suffix: string): string {
  return `/rooms/${encodeURIComponent(normalizeRoomCode(code))}${suffix}`
}

export async function joinRoom(
  code: string,
  nickname: string,
  password?: string,
): Promise<JoinResult> {
  const body = password ? { nickname, password } : { nickname }
  const res = await publicFetch(roomPath(code, "/join"), {
    method: "POST",
    body: JSON.stringify(body),
  })
  return expectJson<JoinResult>(res)
}

export async function fetchWatchTree(code: string): Promise<WorkspaceItem[]> {
  const data = await expectJson<{ items: WorkspaceItem[] }>(await publicFetch(roomPath(code, "/watch/items")))
  return data.items
}

export async function fetchWatchContent(code: string, id: string): Promise<string> {
  const data = await expectJson<{ content: string }>(
    await publicFetch(roomPath(code, `/watch/items/${encodeURIComponent(id)}/content`)),
  )
  return data.content
}
