import { useEffect, useRef, useState, type FormEvent } from "react"
import { Link, useNavigate } from "react-router"
import { UserPlus } from "@phosphor-icons/react"
import { useMutation } from "@tanstack/react-query"
import { Alert, AlertDescription } from "@/components/ui/alert"
import { Button } from "@/components/ui/button"
import { Card } from "@/components/ui/card"
import { Field, FieldError, FieldLabel } from "@/components/ui/field"
import { Input } from "@/components/ui/input"
import { apiFetch } from "@/lib/api"
import { useAuth } from "./useAuth"
import type { User } from "./context"
import { PasswordField } from "./PasswordField"

const REGISTRATION_ERROR = "We couldn't create your account. Check your email and password and try again."
const NETWORK_ERROR = "We couldn't reach the server. Check your connection and try again."
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

type FormErrors = { email?: string; password?: string }
type RegisterValues = { email: string; password: string }

export function RegisterPage() {
  const navigate = useNavigate()
  const { authenticate } = useAuth()
  const errorRef = useRef<HTMLDivElement>(null)

  const [email, setEmail] = useState("")
  const [password, setPassword] = useState("")
  const [errors, setErrors] = useState<FormErrors>({})
  const [attempted, setAttempted] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)

  const validate = (values: RegisterValues): FormErrors => {
    const next: FormErrors = {}
    if (!values.email.trim()) {
      next.email = "Enter your email address."
    } else if (!EMAIL_PATTERN.test(values.email.trim())) {
      next.email = "Enter a valid email address."
    }
    if (values.password.length < 8 || values.password.length > 128) {
      next.password = "Password must be between 8 and 128 characters."
    }
    return next
  }

  const mutation = useMutation({
    mutationFn: async (values: RegisterValues): Promise<User> => {
      let res: Response
      try {
        res = await apiFetch("/auth/register", {
          method: "POST",
          body: JSON.stringify(values),
        })
      } catch {
        throw new Error("network")
      }
      if (res.status !== 201) {
        throw new Error("register")
      }
      return (await res.json()) as User
    },
    onSuccess: (user) => {
      authenticate(user)
      navigate("/", { replace: true })
    },
    onError: (error: Error) => {
      setFormError(error.message === "network" ? NETWORK_ERROR : REGISTRATION_ERROR)
    },
  })

  useEffect(() => {
    if (formError) {
      errorRef.current?.focus()
    }
  }, [formError])

  const handleSubmit = (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    setAttempted(true)
    setFormError(null)
    const values = { email, password }
    const nextErrors = validate(values)
    setErrors(nextErrors)
    if (Object.keys(nextErrors).length > 0) {
      return
    }
    mutation.mutate(values)
  }

  const handleBlur = (field: keyof FormErrors) => {
    if (!attempted) {
      return
    }
    const nextErrors = validate({ email, password })
    setErrors((current) => ({ ...current, [field]: nextErrors[field] }))
  }

  return (
    <main className="flex min-h-screen items-center justify-center bg-background px-4 py-8">
      <Card className="w-full max-w-[400px] px-6 py-6 sm:px-8 sm:py-8">
        <div className="flex flex-col gap-5">
          <div className="flex flex-col gap-2">
            <h1 className="text-xl leading-tight font-semibold break-words">Create your host account</h1>
            <p className="text-base break-words text-muted-foreground">
              Host a room and share your workspace in real time.
            </p>
          </div>

          {formError ? (
            <Alert
              ref={errorRef}
              variant="destructive"
              tabIndex={-1}
              className="border-destructive/50"
            >
              <AlertDescription className="break-words text-destructive">{formError}</AlertDescription>
            </Alert>
          ) : null}

          <form onSubmit={handleSubmit} noValidate className="flex flex-col gap-4">
            <Field data-invalid={Boolean(errors.email)}>
              <FieldLabel htmlFor="email">Email</FieldLabel>
              <Input
                id="email"
                type="email"
                autoComplete="email"
                value={email}
                onChange={(event) => setEmail(event.target.value)}
                onBlur={() => handleBlur("email")}
                aria-invalid={Boolean(errors.email)}
                aria-describedby={errors.email ? "email-error" : undefined}
                className="h-11"
              />
              {errors.email ? (
                <FieldError id="email-error" className="break-words">
                  {errors.email}
                </FieldError>
              ) : null}
            </Field>

            <PasswordField
              id="password"
              label="Password"
              value={password}
              onChange={setPassword}
              onBlur={() => handleBlur("password")}
              autoComplete="new-password"
              error={errors.password}
              helper="Use a strong password you don't reuse elsewhere."
            />

            <Button
              type="submit"
              disabled={mutation.isPending}
              aria-busy={mutation.isPending}
              className="h-11 w-full text-base font-semibold"
            >
              {mutation.isPending ? (
                "Creating account…"
              ) : (
                <>
                  <UserPlus size={18} aria-hidden="true" />
                  <span>Create account</span>
                </>
              )}
            </Button>
          </form>

          <p className="text-center text-sm break-words">
            <Link to="/login" className="text-foreground underline underline-offset-4">
              Already have an account? Sign in
            </Link>
          </p>

          <p className="text-center text-sm break-words">
            <Link to="/join" className="text-foreground underline underline-offset-4">
              Joining a class? Enter a room code
            </Link>
          </p>
        </div>
      </Card>
    </main>
  )
}
