# Codelive: Repository Instructions & AI Agent Guidelines (AGENTS.md)

## 1. Scope & Architecture Overview

This repository is the single source of truth for **Codelive**, a real-time classroom code-sharing platform. The root `AGENTS.md` provides durable operating instructions, architectural boundaries, validation commands, and code quality guardrails for AI coding agents and human developers.

### 1.1 Architecture Core

- **Frontend**: React 19, TypeScript 7 (`strict: true`), Vite, Monaco Editor (`@monaco-editor/react`).
- **Backend**: Java 25 LTS, Spring Boot 4.x, WebSockets with STOMP (`spring-boot-starter-websocket`).
- **Security**: Dual-JWT (Short-lived Access Token, Long-lived Refresh Token SHA-256 hashed in DB), HttpOnly/Secure/SameSite=Strict cookies, Argon2id password hashing.
- **Database & Persistence**: PostgreSQL 18/ Redis (integration tested via Testcontainers).

---

## 2. Operating Principles & Guardrails

- **Working Code Only**: Plausibility is not correctness. Verify every implementation with automated tests and builds before marking a task complete.
- **Absolute Grounding**: Never fabricate file paths, APIs, library versions, commit hashes, or test outputs. Read real files and execute actual tools.
- **Minimal Surgical Edits**: Touch only what the specific task requires. Avoid drive-by refactoring, formatting sweeps, or modifying unrelated code.
- **Concise & Direct Communication**: Skip ceremonial openings, flattery, filler, and unnecessary emojis. Focus strictly on architectural facts, test results, and diffs.
- **Preserve Invariants**: Respect all structural invariants and operational limits defined in `SPEC.md`.

---

## 3. Command Execution & Local Verification Pipeline

Coding agents must run local verification tools at key milestones during task execution. Never report completion without a clean pass on affected checks.

### 3.1 Verification Commands

| Scope                     | Command               | Purpose                                                  |
| :------------------------ | :-------------------- | :------------------------------------------------------- |
| **Frontend Linting**      | `npm run lint`        | ESLint static code analysis                              |
| **Frontend Typechecking** | `npm run typecheck`   | TypeScript 7 compiler verification                       |
| **Frontend Unit Tests**   | `npm run test`        | Vitest / React Testing Library UI component checks       |
| **Frontend Build**        | `npm run build`       | Vite production bundle verification                      |
| **Backend Integration**   | `./gradlew test`      | JUnit 5 + Testcontainers Java 25 database/protocol tests |
| **End-to-End E2E**        | `npx playwright test` | Multi-context host/spectator real-time browser tests     |
| **Git Safety Check**      | `git diff --check`    | Detect whitespace errors and broken merge markers        |

### 3.2 Error Diagnosis Protocol

When a test, build, or linter command fails:

1. Read the complete error log, stack trace, and failing line context before making edits.
2. Fix the underlying root cause in code—never suppress rules, delete tests, or weaken assertion thresholds to force a pass.
3. Re-run the targeted verification command to confirm resolution.

---

## 4. Documentation Routing & Grounding

For all planning, implementation, and review tasks:s

- **`SPEC.md`**: Primary authority for functional requirements, API contracts, WebSocket topics, database schemas, security rules, and acceptance criteria.
- **`AGENTS.md`**: Primary authority for developer workflow, execution commands, coding style, security rules, and operational guardrails.

---

## 5. System Invariants & Non-Negotiable Rules

AI agents must strictly uphold the following system boundaries defined in `SPEC.md`:

1. **Room Code Normalization**: 6-character uppercase alphanumeric `[A-Z, 2-9]`, excluding ambiguous characters (`0`, `O`, `1`, `I`).
2. **Heartbeat & Inactive State**: 30-second ping/pong timeout transitions rooms from `ACTIVE` to `INACTIVE`. Spectators cannot discover or join `INACTIVE` rooms.
3. **Single-Room Spectator Limit**: A client session can join only one room at a time. Server invalidates previous room session tokens upon joining a new room.
4. **Filename Uniqueness**: Two files of the same extension cannot share the exact same case-insensitive name within the same folder.
5. **System Operational Caps**:
   - Maximum file size: **5,000 lines**.
   - Maximum workspace items: **50 files/folders** per room.
   - Maximum room capacity: **30 active spectators** per room.
6. **Spectator Viewer Independence**: Spectators maintain independent read-only Monaco Editor configurations (font scale, theme, scrolling) without altering the host's viewport.

---

## 6. Development & Review Workflow

Following the structured AI development workflow (Plan -> Test Harness -> Small Implementation -> Local Validation -> Independent Review -> Merge):

```
  +-----------------------+
  |  1. Plan Task (GSD)   |  <-- Grounded in SPEC.md & AGENTS.md
  +-----------------------+
              ||
              \/
  +-----------------------+
  | 2. Build Test Harness |  <-- Write failing JUnit / Vitest / Playwright test
  +-----------------------+
              ||
              \/
  +-----------------------+
  | 3. Implement Feature  |  <-- Minimal surgical code edits
  +-----------------------+
              ||
              \/
  +-----------------------+
  | 4. Local Validation   |  <-- Run lint, typecheck, tests, build
  +-----------------------+
              ||
              \/
  +-----------------------+
  | 5. Review & Refine    |  <-- Inspect diffs, fix edge cases, re-verify
  +-----------------------+
```

1. **Work in Small Phases**: Break complex features into small, reviewable tasks. Avoid single massive prompts or unconstrained rewrites.
2. **Test Harness First**: Establish validation checks or failing test cases before writing feature logic.
3. **Review Diffs Thoroughly**: Inspect generated diffs for unintended changes, unused imports, or extra dependencies.

---

## 7. Security & Secret Protection

- **No Hardcoded Secrets**: Secrets, JWT signing keys, database passwords, API tokens, and credentials must never be committed to source control.
- **Password Hashing**: Always enforce **Argon2id** for host and room passwords.
- **Cookie Security**: Ensure `httpOnly: true`, `secure: true`, and `sameSite: strict` flags are set on authentication token cookies.
- **Token Storage**: Store SHA-256 hashed refresh tokens in the database for instant revocation capability.
