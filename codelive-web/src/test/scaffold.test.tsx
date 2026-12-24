import { render, screen } from "@testing-library/react"
import { describe, expect, it } from "vitest"
import { Button } from "@/components/ui/button"

describe("scaffold", () => {
  it("renders a shadcn button through the @ alias", () => {
    render(<Button>Sign in</Button>)
    expect(screen.getByRole("button", { name: "Sign in" })).toBeInTheDocument()
  })
})
