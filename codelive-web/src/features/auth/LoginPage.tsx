import { useEffect, useRef, useState, type FormEvent } from "react"
import { Link, useNavigate } from "react-router"
import { SignIn } from "@phosphor-icons/react"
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

const INVALID_CREDENTIALS = "Invalid email or password. Check your details and try again."
const NETWORK_ERROR = "We couldn't reach the server. Check your connection and try again."
const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

type FormErrors = { email?: string; password?: string }
type LoginValues = { email: string; password: string }

export function LoginPage() {
  const navigate = useNavigate()
  const { authenticate, sessionExpired } = useAuth()
  const errorRef = useRef<HTMLDivElement>(null)

  const [email, setEmail] = useState("")
  const [password, setPassword] = useState("")
  const [errors, setErrors] = useState<FormErrors>({})
  const [attempted, setAttempted] = useState(false)
  const [formError, setFormError] = useState<string | null>(null)

  const validate = (values: LoginValues): FormErrors => {
    const next: FormErrors = {}
    if (!values.email.trim()) {
      next.email = "Enter your email address."
    } else if (!EMAIL_PATTERN.test(values.email.trim())) {
      next.email = "Enter a valid email address."
    }
    if (!values.password) {
      next.password = "Enter your password."
    }
    return next
  }

  const mutation = useMutation({
    mutationFn: async (values: LoginValues): Promise<User> => {
      let res: Response
      try {
        res = await apiFetch("/auth/login", {
          method: "POST",
          body: JSON.stringify(values),
        })
      } catch {
        throw new Error("network")
      }
      if (res.status === 401) {
        throw new Error("invalid")
      }
      if (!res.ok) {
        throw new Error("network")
      }
      return (await res.json()) as User
    },
    onSuccess: (user) => {
      authenticate(user)
      navigate("/", { replace: true })
    },
    onError: (error: Error) => {
      setFormError(error.message === "invalid" ? INVALID_CREDENTIALS : NETWORK_ERROR)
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
            <h1 className="text-xl leading-tight font-semibold break-words">Sign in to Codelive</h1>
            <p className="text-base break-words text-muted-foreground">
              Share and follow live code in your classroom.
            </p>
          </div>

          {sessionExpired ? (
            <Alert variant="destructive" className="border-destructive/50">
              <AlertDescription className="break-words text-destructive">
                Your session has expired. Sign in again to continue.
              </AlertDescription>
            </Alert>
          ) : null}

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
              autoComplete="current-password"
              error={errors.password}
            />

            <Button
              type="submit"
              disabled={mutation.isPending}
              aria-busy={mutation.isPending}
              className="h-11 w-full text-base font-semibold"
            >
              {mutation.isPending ? (
                "Signing in…"
              ) : (
                <>
                  <SignIn size={18} aria-hidden="true" />
                  <span>Sign in</span>
                </>
              )}
            </Button>
          </form>

          <p className="text-center text-sm break-words">
            <Link to="/register" className="text-foreground underline underline-offset-4">
              New to Codelive? Create an account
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
