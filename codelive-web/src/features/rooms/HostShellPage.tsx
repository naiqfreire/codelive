import { useEffect, useRef, useState } from "react"
import { Link, useNavigate } from "react-router"
import { Plus, SignOut, Trash } from "@phosphor-icons/react"
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { Card } from "@/components/ui/card"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { useAuth } from "@/features/auth/useAuth"
import { CreateRoomForm } from "./CreateRoomForm"
import { deleteRoom, listRooms, RoomApiError, type Room } from "./roomApi"

const DELETE_ACTIVE = "This room is still active. Stop sharing before deleting it."
const DELETE_FAILED = "We couldn't delete this room. Check your connection and try again."

export function HostShellPage() {
  const navigate = useNavigate()
  const queryClient = useQueryClient()
  const { user, logout } = useAuth()
  const [pendingDelete, setPendingDelete] = useState<Room | null>(null)
  const [deleteError, setDeleteError] = useState<string | null>(null)
  const deleteErrorRef = useRef<HTMLDivElement>(null)

  const roomsQuery = useQuery({ queryKey: ["rooms"], queryFn: listRooms })

  const deleteMutation = useMutation({
    mutationFn: (code: string) => deleteRoom(code),
    onSuccess: () => {
      setPendingDelete(null)
      setDeleteError(null)
      void queryClient.invalidateQueries({ queryKey: ["rooms"] })
    },
    onError: (error: unknown) => {
      setDeleteError(error instanceof RoomApiError && error.code === "ROOM_ACTIVE" ? DELETE_ACTIVE : DELETE_FAILED)
    },
  })

  useEffect(() => {
    if (deleteError) {
      deleteErrorRef.current?.focus()
    }
  }, [deleteError])

  const handleSignOut = async () => {
    await logout()
    navigate("/join", { replace: true })
  }

  const openDelete = (room: Room) => {
    setDeleteError(null)
    setPendingDelete(room)
  }

  const confirmDelete = () => {
    if (pendingDelete) {
      deleteMutation.mutate(pendingDelete.code)
    }
  }

  const rooms = roomsQuery.data

  return (
    <div className="flex min-h-screen flex-col bg-background">
      <header className="h-16 border-b border-border">
        <div className="mx-auto flex h-full max-w-[1200px] items-center justify-between gap-4 px-4">
          <span className="flex shrink-0 items-center gap-2 text-lg font-semibold">
            <span aria-hidden="true" className="inline-block size-2.5 rounded-full bg-primary" />
            Codelive
          </span>
          <div className="flex min-w-0 flex-1 items-center justify-end gap-3">
            {user?.email ? (
              <span className="min-w-0 truncate text-sm text-muted-foreground">
                Signed in as {user.email}
              </span>
            ) : null}
            <Button
              type="button"
              variant="ghost"
              onClick={() => void handleSignOut()}
              className="h-11 shrink-0"
            >
              <SignOut size={18} aria-hidden="true" />
              <span>Sign out</span>
            </Button>
          </div>
        </div>
      </header>

      <main className="mx-auto flex w-full max-w-[1200px] flex-1 flex-col gap-6 px-4 py-8">
        <div className="flex flex-col gap-1">
          <h1 className="text-xl leading-tight font-semibold break-words">Your rooms</h1>
          <p className="text-base break-words text-muted-foreground">
            Create a room, share its code, and open the workspace to start writing code.
          </p>
        </div>

        <section aria-labelledby="create-room-heading">
          <Card className="px-5 py-5 sm:px-6">
            <h2 id="create-room-heading" className="mb-4 flex items-center gap-2 text-lg font-semibold">
              <Plus size={20} aria-hidden="true" />
              Create a room
            </h2>
            <CreateRoomForm />
          </Card>
        </section>

        <section aria-labelledby="rooms-list-heading" className="flex flex-col gap-3">
          <h2 id="rooms-list-heading" className="text-lg font-semibold">
            Rooms
          </h2>

          {roomsQuery.isPending ? (
            <p role="status" className="text-base text-muted-foreground">
              Loading your rooms…
            </p>
          ) : null}

          {roomsQuery.isError ? (
            <Alert variant="destructive" className="border-destructive/50">
              <AlertDescription className="flex flex-wrap items-center gap-3 break-words text-destructive">
                <span>We couldn't load your rooms. Check your connection and try again.</span>
                <Button
                  type="button"
                  variant="outline"
                  onClick={() => void roomsQuery.refetch()}
                  className="h-11"
                >
                  Try again
                </Button>
              </AlertDescription>
            </Alert>
          ) : null}

          {rooms && rooms.length === 0 ? (
            <Card className="px-5 py-6 sm:px-6">
              <h3 className="text-lg font-semibold break-words">No rooms yet</h3>
              <p className="mt-1 text-base break-words text-muted-foreground">
                Create your first room above to start sharing code.
              </p>
            </Card>
          ) : null}

          {rooms && rooms.length > 0 ? (
            <ul className="flex flex-col gap-3">
              {rooms.map((room) => (
                <li key={room.id}>
                  <Card className="flex flex-col gap-4 px-4 py-4 sm:flex-row sm:items-center sm:justify-between sm:px-5">
                    <div className="flex min-w-0 flex-col gap-1.5">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="font-mono text-sm font-semibold tracking-[0.15em]">
                          {room.code}
                        </span>
                        <span
                          className={
                            room.status === "ACTIVE"
                              ? "rounded-full bg-primary/10 px-2 py-0.5 text-xs font-medium text-primary"
                              : "rounded-full bg-muted px-2 py-0.5 text-xs font-medium text-muted-foreground"
                          }
                        >
                          {room.status}
                        </span>
                      </div>
                      <span className="text-base font-medium break-words">{room.name}</span>
                    </div>
                    <div className="flex flex-wrap items-center gap-2">
                      <Button asChild variant="outline" className="h-11">
                        <Link
                          to={`/rooms/${room.code}/workspace`}
                          aria-label={`Open workspace for ${room.name}`}
                        >
                          Open workspace
                        </Link>
                      </Button>
                      <Button
                        type="button"
                        variant="destructive"
                        onClick={() => openDelete(room)}
                        aria-label={`Delete ${room.name}`}
                        className="h-11"
                      >
                        <Trash size={18} aria-hidden="true" />
                        <span>Delete</span>
                      </Button>
                    </div>
                  </Card>
                </li>
              ))}
            </ul>
          ) : null}
        </section>
      </main>

      <Dialog
        open={pendingDelete !== null}
        onOpenChange={(open) => {
          if (!open && !deleteMutation.isPending) {
            setPendingDelete(null)
            setDeleteError(null)
          }
        }}
      >
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Delete room?</DialogTitle>
            <DialogDescription className="break-words">
              {pendingDelete
                ? `This permanently deletes "${pendingDelete.name}" (${pendingDelete.code}) and its files. This cannot be undone.`
                : ""}
            </DialogDescription>
          </DialogHeader>

          {deleteError ? (
            <Alert ref={deleteErrorRef} variant="destructive" tabIndex={-1} className="border-destructive/50">
              <AlertDescription className="break-words text-destructive">{deleteError}</AlertDescription>
            </Alert>
          ) : null}

          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => setPendingDelete(null)}
              disabled={deleteMutation.isPending}
              className="h-11"
            >
              Cancel
            </Button>
            <Button
              type="button"
              variant="destructive"
              onClick={confirmDelete}
              disabled={deleteMutation.isPending}
              aria-busy={deleteMutation.isPending}
              className="h-11"
            >
              {deleteMutation.isPending ? "Deleting…" : "Delete room"}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </div>
  )
}
