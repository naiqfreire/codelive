import { apiFetch, publicFetch } from "@/lib/api"

export type RoomStatus = "ACTIVE" | "INACTIVE"

export type Room = {
  id: string
  code: string
  name: string
  isPrivate: boolean
  status: RoomStatus
  createdAt?: string
}

export type RoomLookup = {
  code: string
  name: string
  isPrivate: boolean
  status: RoomStatus
}

export type WorkspaceItemType = "FILE" | "FOLDER"

export type WorkspaceItem = {
  id: string
  parentId: string | null
  name: string
  type: WorkspaceItemType
  extension: string | null
  createdAt?: string
  updatedAt?: string
}

export type CreateRoomInput = {
  name: string
  accessMode: "PUBLIC" | "PRIVATE"
  password?: string
}

export type CreateItemInput = {
  name: string
  type: WorkspaceItemType
  parentId?: string | null
  extension?: string | null
}

export class RoomApiError extends Error {
  status: number
  code: string

  constructor(status: number, code: string) {
    super(code)
    this.name = "RoomApiError"
    this.status = status
    this.code = code
  }
}

export function normalizeRoomCode(code: string): string {
  return code.trim().toUpperCase()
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

async function expectNoContent(res: Response): Promise<void> {
  if (!res.ok) {
    throw await toError(res)
  }
}

export async function lookupRoom(code: string): Promise<RoomLookup> {
  const res = await publicFetch(`/rooms/${encodeURIComponent(normalizeRoomCode(code))}/lookup`)
  return expectJson<RoomLookup>(res)
}

export async function listRooms(): Promise<Room[]> {
  return expectJson<Room[]>(await apiFetch("/rooms"))
}

export async function createRoom(input: CreateRoomInput): Promise<Room> {
  return expectJson<Room>(await apiFetch("/rooms", { method: "POST", body: JSON.stringify(input) }))
}

export async function deleteRoom(code: string): Promise<void> {
  await expectNoContent(
    await apiFetch(`/rooms/${encodeURIComponent(normalizeRoomCode(code))}`, { method: "DELETE" }),
  )
}

function itemsUrl(code: string, suffix = ""): string {
  return `/rooms/${encodeURIComponent(normalizeRoomCode(code))}/items${suffix}`
}

export async function fetchTree(code: string): Promise<WorkspaceItem[]> {
  const data = await expectJson<{ items: WorkspaceItem[] }>(await apiFetch(itemsUrl(code)))
  return data.items
}

export async function createItem(code: string, input: CreateItemInput): Promise<WorkspaceItem> {
  return expectJson<WorkspaceItem>(
    await apiFetch(itemsUrl(code), { method: "POST", body: JSON.stringify(input) }),
  )
}

export async function renameItem(code: string, id: string, name: string): Promise<WorkspaceItem> {
  return expectJson<WorkspaceItem>(
    await apiFetch(itemsUrl(code, `/${encodeURIComponent(id)}`), {
      method: "PATCH",
      body: JSON.stringify({ name }),
    }),
  )
}

export async function moveItem(
  code: string,
  id: string,
  parentId: string | null,
): Promise<WorkspaceItem> {
  return expectJson<WorkspaceItem>(
    await apiFetch(itemsUrl(code, `/${encodeURIComponent(id)}/move`), {
      method: "POST",
      body: JSON.stringify({ parentId }),
    }),
  )
}

export async function deleteItem(code: string, id: string): Promise<void> {
  await expectNoContent(
    await apiFetch(itemsUrl(code, `/${encodeURIComponent(id)}`), { method: "DELETE" }),
  )
}

export async function fetchContent(code: string, id: string): Promise<string> {
  const data = await expectJson<{ content: string }>(
    await apiFetch(itemsUrl(code, `/${encodeURIComponent(id)}/content`)),
  )
  return data.content
}

export async function saveContent(code: string, id: string, content: string): Promise<string> {
  const data = await expectJson<{ content: string }>(
    await apiFetch(itemsUrl(code, `/${encodeURIComponent(id)}/content`), {
      method: "PUT",
      body: JSON.stringify({ content }),
    }),
  )
  return data.content
}
