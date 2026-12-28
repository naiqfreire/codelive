import { useEffect, useRef, useState, type FormEvent } from "react"
import { Plus } from "@phosphor-icons/react"
import { useMutation, useQueryClient } from "@tanstack/react-query"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { Field, FieldError, FieldLabel, FieldSet, FieldLegend } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import { Label } from "@/components/ui/label"
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group"
import { PasswordField } from "@/features/auth/PasswordField"
import { createRoom, RoomApiError } from "./roomApi"

type AccessMode = "PUBLIC" | "PRIVATE"
type FormErrors = { name?: string; password?: string }

const CREATE_FAILED = "We couldn't create the room. Check your details and try again."

function validate(name: string, accessMode: AccessMode, password: string): FormErrors {
  const errors: FormErrors = {}
  const trimmed = name.trim()
  if (!trimmed) {
    errors.name = "Enter a room name."
  } else if (trimmed.length > 100) {
    errors.name = "Room name must be 100 characters or fewer."
  }
  if (accessMode === "PRIVATE" && (password.length < 8 || password.length > 128)) {
    errors.password = "Password must be between 8 and 128 characters."
  }
  return errors
}

export function CreateRoomForm() {
  const queryClient = useQueryClient()
  const [name, setName] = useState("")
  const [accessMode, setAccessMode] = useState<AccessMode>("PUBLIC")
  const [password, setPassword] = useState("")
  const [errors, setErrors] = useState<FormErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const errorRef = useRef<HTMLDivElement>(null)

  const mutation = useMutation({
    mutationFn: (values: { name: string; accessMode: AccessMode; password: string }) =>
      createRoom({
        name: values.name.trim(),
        accessMode: values.accessMode,
        ...(values.accessMode === "PRIVATE" ? { password: values.password } : {}),
      }),
    onSuccess: () => {
      setName("")
      setPassword("")
      setAccessMode("PUBLIC")
      setErrors({})
      setFormError(null)
      void queryClient.invalidateQueries({ queryKey: ["rooms"] })
    },
    onError: (error: unknown) => {
      setFormError(
        error instanceof RoomApiError
          ? CREATE_FAILED
          : "We couldn't reach the server. Check your connection and try again.",
      )
    },
  })

  useEffect(() => {
    if (formError) {
      errorRef.current?.focus()
    }
  }, [formError])

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setFormError(null)
    const nextErrors = validate(name, accessMode, password)
    setErrors(nextErrors)
    if (Object.keys(nextErrors).length > 0) {
      return
    }
    mutation.mutate({ name, accessMode, password })
  }

  return (
    <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-4">
      {formError ? (
        <Alert ref={errorRef} variant="destructive" tabIndex={-1} className="border-destructive/50">
          <AlertDescription className="break-words text-destructive">{formError}</AlertDescription>
        </Alert>
      ) : null}

      <Field data-invalid={Boolean(errors.name)}>
        <FieldLabel htmlFor="room-name">Room name</FieldLabel>
        <Input
          id="room-name"
          value={name}
          onChange={(event) => setName(event.target.value)}
          aria-invalid={Boolean(errors.name)}
          aria-describedby={errors.name ? "room-name-error" : undefined}
          maxLength={120}
          className="h-11"
        />
        {errors.name ? (
          <FieldError id="room-name-error" className="break-words">
            {errors.name}
          </FieldError>
        ) : null}
      </Field>

      <FieldSet>
        <FieldLegend variant="label">Access mode</FieldLegend>
        <RadioGroup
          value={accessMode}
          onValueChange={(value) => setAccessMode(value as AccessMode)}
          aria-label="Access mode"
          className="gap-1"
        >
          <div className="flex min-h-11 items-center gap-2">
            <RadioGroupItem id="access-public" value="PUBLIC" />
            <Label htmlFor="access-public" className="cursor-pointer">
              Public — anyone with the code can join
            </Label>
          </div>
          <div className="flex min-h-11 items-center gap-2">
            <RadioGroupItem id="access-private" value="PRIVATE" />
            <Label htmlFor="access-private" className="cursor-pointer">
              Private — requires a room password
            </Label>
          </div>
        </RadioGroup>
      </FieldSet>

      {accessMode === "PRIVATE" ? (
        <PasswordField
          id="room-password"
          label="Room password"
          value={password}
          onChange={setPassword}
          autoComplete="new-password"
          helper="Use 8 to 128 characters."
          error={errors.password}
        />
      ) : null}

      <Button
        type="submit"
        disabled={mutation.isPending}
        aria-busy={mutation.isPending}
        className="h-11 w-full text-base font-semibold"
      >
        {mutation.isPending ? (
          "Creating room…"
        ) : (
          <>
            <Plus size={18} aria-hidden="true" />
            <span>Create room</span>
          </>
        )}
      </Button>
    </form>
  )
}
