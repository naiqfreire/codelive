import { useEffect, useRef, useState, type FormEvent } from "react"
import { Link, useNavigate, useParams } from "react-router"
import { DoorOpen, MagnifyingGlass } from "@phosphor-icons/react"
import { useMutation } from "@tanstack/react-query"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { Card } from "@/components/ui/card"
import { Field, FieldError, FieldLabel } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import { PasswordField } from "@/features/auth/PasswordField"
import { lookupRoom, normalizeRoomCode, RoomApiError, type RoomLookup } from "@/features/rooms/roomApi"
import { joinRoom } from "@/features/spectator/spectatorApi"

const CODE_PATTERN = /^[A-HJ-NP-Z2-9]{6}$/
const ROOM_NOT_FOUND = "We couldn't find a room with that code. Check the code and try again."
const ROOM_INACTIVE = "This room is inactive. Ask your host to start it again."
const LOOKUP_FAILED = "We couldn't look up that room. Check your connection and try again."
const JOIN_FAILED = "We couldn't join this room. Check your connection and try again."

function joinErrorMessage(error: unknown): string {
  if (error instanceof RoomApiError) {
    switch (error.code) {
      case "ROOM_NOT_FOUND":
        return ROOM_NOT_FOUND
      case "ROOM_INACTIVE":
        return ROOM_INACTIVE
      case "NICKNAME_TAKEN":
        return "That nickname is already taken in this room. Try another one."
      case "INVALID_NICKNAME":
        return "Enter a nickname up to 30 characters."
      case "ROOM_FULL":
        return "This room is full. Try again later."
      case "WRONG_PASSWORD":
        return "That room password isn't correct."
    }
  }
  return JOIN_FAILED
}

export function JoinPage() {
  const { code } = useParams()
  const initialCode = normalizeRoomCode(code ?? "")
  return <JoinPageContent key={initialCode} initialCode={initialCode} />
}

function JoinPageContent({ initialCode }: { initialCode: string }) {
  const navigate = useNavigate()
  const [code, setCode] = useState(initialCode)
  const [codeError, setCodeError] = useState<string | null>(null)
  const [lookupError, setLookupError] = useState<string | null>(null)
  const [joinError, setJoinError] = useState<string | null>(null)
  const [room, setRoom] = useState<RoomLookup | null>(null)
  const [password, setPassword] = useState("")
  const [nickname, setNickname] = useState("")
  const errorRef = useRef<HTMLDivElement>(null)
  const joinErrorRef = useRef<HTMLDivElement>(null)

  const mutation = useMutation({
    mutationFn: (normalized: string) => lookupRoom(normalized),
    onSuccess: (found) => {
      setLookupError(null)
      setJoinError(null)
      setRoom(found)
    },
    onError: (error: unknown) => {
      setRoom(null)
      if (error instanceof RoomApiError && error.code === "ROOM_NOT_FOUND") {
        setLookupError(ROOM_NOT_FOUND)
      } else if (error instanceof RoomApiError && error.code === "ROOM_INACTIVE") {
        setLookupError(ROOM_INACTIVE)
      } else {
        setLookupError(LOOKUP_FAILED)
      }
    },
  })

  const joinMutation = useMutation({
    mutationFn: () => {
      if (!room) {
        throw new RoomApiError(400, "ROOM_NOT_FOUND")
      }
      return joinRoom(room.code, nickname, room.isPrivate ? password : undefined)
    },
    onSuccess: (joined) => {
      setJoinError(null)
      navigate(`/watch/${joined.code}`)
    },
    onError: (error: unknown) => {
      setJoinError(joinErrorMessage(error))
    },
  })

  useEffect(() => {
    if (lookupError) {
      errorRef.current?.focus()
    }
  }, [lookupError])

  useEffect(() => {
    if (joinError) {
      joinErrorRef.current?.focus()
    }
  }, [joinError])

  const handleJoin = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setJoinError(null)
    if (!room) {
      return
    }
    if (!nickname.trim()) {
      setJoinError("Enter a nickname.")
      return
    }
    joinMutation.mutate()
  }

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setLookupError(null)
    setRoom(null)
    const normalized = normalizeRoomCode(code)
    setCode(normalized)
    if (!CODE_PATTERN.test(normalized)) {
      setCodeError("Enter a 6-character room code.")
      return
    }
    setCodeError(null)
    mutation.mutate(normalized)
  }

  return (
    <main className="flex min-h-screen items-center justify-center bg-background px-4 py-8">
      <Card className="w-full max-w-[400px] px-6 py-6 sm:px-8 sm:py-8">
        <div className="flex flex-col gap-5">
          <div className="flex flex-col gap-2">
            <h1 className="text-xl leading-tight font-semibold break-words">Join a room</h1>
            <p className="text-base break-words text-muted-foreground">
              Enter the room code your host shared with you.
            </p>
          </div>

          <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-4">
            <Field data-invalid={Boolean(codeError)}>
              <FieldLabel htmlFor="room-code">Room code</FieldLabel>
              <Input
                id="room-code"
                value={code}
                onChange={(event) => setCode(event.target.value.toUpperCase())}
                autoComplete="off"
                autoCapitalize="characters"
                spellCheck={false}
                placeholder="ABC234"
                maxLength={6}
                aria-invalid={Boolean(codeError)}
                aria-describedby={codeError ? "room-code-error" : undefined}
                className="h-11 font-mono tracking-[0.2em] uppercase"
              />
              {codeError ? (
                <FieldError id="room-code-error" className="break-words">
                  {codeError}
                </FieldError>
              ) : null}
            </Field>

            <Button
              type="submit"
              disabled={mutation.isPending}
              aria-busy={mutation.isPending}
              className="h-11 w-full text-base font-semibold"
            >
              {mutation.isPending ? (
                "Looking up room…"
              ) : (
                <>
                  <MagnifyingGlass size={18} aria-hidden="true" />
                  <span>Look up room</span>
                </>
              )}
            </Button>
          </form>

          {lookupError ? (
            <Alert
              ref={errorRef}
              variant="destructive"
              tabIndex={-1}
              className="border-destructive/50"
            >
              <AlertDescription className="break-words text-destructive">{lookupError}</AlertDescription>
            </Alert>
          ) : null}

          {room ? (
            <form
              onSubmit={handleJoin}
              noValidate
              className="flex flex-col gap-4 border-t border-border pt-5"
            >
              <div className="flex flex-col gap-1">
                <p className="text-xs font-medium tracking-wide text-muted-foreground uppercase">
                  {room.isPrivate ? "Private room" : "Public room"}
                </p>
                <h2 className="text-lg font-semibold break-words">{room.name}</h2>
              </div>

              <Field>
                <FieldLabel htmlFor="nickname">Nickname</FieldLabel>
                <Input
                  id="nickname"
                  value={nickname}
                  onChange={(event) => setNickname(event.target.value)}
                  autoComplete="off"
                  maxLength={30}
                  className="h-11"
                />
              </Field>

              {room.isPrivate ? (
                <PasswordField
                  id="room-password"
                  label="Room password"
                  value={password}
                  onChange={setPassword}
                  autoComplete="off"
                />
              ) : null}

              {joinError ? (
                <Alert
                  ref={joinErrorRef}
                  variant="destructive"
                  tabIndex={-1}
                  className="border-destructive/50"
                >
                  <AlertDescription className="break-words text-destructive">
                    {joinError}
                  </AlertDescription>
                </Alert>
              ) : null}

              <Button
                type="submit"
                disabled={joinMutation.isPending}
                aria-busy={joinMutation.isPending}
                className="h-11 w-full text-base font-semibold"
              >
                <DoorOpen size={18} aria-hidden="true" />
                <span>{joinMutation.isPending ? "Joining…" : "Join room"}</span>
              </Button>
            </form>
          ) : null}

          <div className="flex flex-col gap-2 border-t border-border pt-5">
            <p className="text-center text-sm break-words">
              <Link to="/login" className="text-foreground underline underline-offset-4">
                Hosting a class? Sign in
              </Link>
            </p>
            <p className="text-center text-sm break-words">
              <Link to="/register" className="text-foreground underline underline-offset-4">
                New host? Create an account
              </Link>
            </p>
          </div>
        </div>
      </Card>
    </main>
  )
}
