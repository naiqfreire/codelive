# Agent Rules (AGENTS.md)

## 1. Scope & Stack

Codelive = real-time classroom code-sharing platform. This file = source of truth for agents.

Stack:

- Frontend: React 19, TypeScript 7 (`strict: true`), Vite, Monaco Editor (`@monaco-editor/react`).
- Backend: Java 25 LTS, Spring Boot 4.x, WebSockets + STOMP (`spring-boot-starter-websocket`).
- Security: Dual-JWT (short access token, long refresh token SHA-256 hashed in DB), HttpOnly/Secure/SameSite=Strict cookies, Argon2id passwords.
- Data: PostgreSQL 18 / Redis. Test via Testcontainers.

## 2. Core Rules

- Working code only. Plausibility != correctness. Verify with real tests + builds. No "done" without green checks.
- Absolute grounding. Never invent file paths, APIs, versions, hashes, test outputs. Read real files. Run real tools.
- Minimal surgical edits. Touch only what task needs. No drive-by refactors. No format sweeps. No unrelated changes.
- Concise + direct. No filler, no flattery, no ceremonial openings. Report facts, diffs, test results only.
- Preserve invariants from SPEC.md.

## 3. Verification Commands

Run at key milestones. Never claim done without clean pass on affected checks.

| Scope          | Command                                     | Purpose                                    |
| :------------- | :------------------------------------------ | :----------------------------------------- |
| Frontend lint  | `npm --prefix codelive-web run lint`        | oxlint static code analysis                |
| Frontend types | `npm --prefix codelive-web run typecheck`   | TS 7 compiler                              |
| Frontend unit  | `npm --prefix codelive-web run test`        | Vitest + RTL                               |
| Frontend build | `npm --prefix codelive-web run build`       | Vite prod bundle                           |
| Backend        | `cd codelive-api && ./mvnw test`            | JUnit 5 + Testcontainers                   |
| E2E            | `npx playwright test`                       | Multi-context host/spectator browser tests |
| Git hygiene    | `git diff --check`                          | Whitespace + merge markers                 |

`codelive-web/` is a standalone npm package with no root `package.json` or workspaces; run frontend commands from the repo root. On Windows shells, `npm.cmd`/`npx.cmd` may be used instead of `npm`/`npx`.

### On Failure

1. Read full error log + stack trace + failing line context.
2. Fix root cause in code. Never suppress lint, deelte tests, weaken assertions.
3. Re-run target command. Confirm pass.

## 4. Doc Routing

- `SPEC.md` = functional authority: requirements, API contracts, WS topics, DB schema, security rules, acceptance criteria.
- `AGENTS.md` = workflow authority: commands, style, security rules, guardrails.

## 5. System Invariants (Non-Negotiable)

1. Room codes: 6 chars, uppercase `[A-Z, 2-9]`. Exclude `0`, `O`, `1`, `I`.
2. Heartbeat: 30s ping/pong timeout => room `ACTIVE` -> `INACTIVE`. Spectators cannot discover/join `INACTIVE` rooms.
3. One room per spectator session. Server invalidates previous room token on join.
4. Filename uniqueness: same extension + same case-insensitive name in same folder = forbidden.
5. Caps: max 5,000 lines/file. Max 50 files/folders per room. Max 30 active spectators per room.
6. Spectator viewer independence: read-only Monaco config (font scale, theme, scroll) per spectator. Never mutate host viewport.

## 6. Workflow

Plan -> Test Harness -> Small Impl -> Local Validate -> Review -> Merge.

1. Plan task. Ground in SPEC.md + AGENTS.md.
2. Write failing test first (JUnit / Vitest / Playwright).
3. Implement minimal code.
4. Run lint, typecheck, tests, build.
5. Review diff. Fix edge cases. Re-verify.

Rules:

- Small phases. No mega-prompts. No unconstrained rewrites.
- Test harness first. No feature code before failing test exists.
- Review diffs. Catch unused imports, stray deps, unintended edits.

## 7. Commits (Conventional Commits — Mandatory)

Format: `type(scope): subject`

Types: `feat`, `fix`, `refactor`, `test`, `docs`, `chore`, `style`, `perf`, `build`, `ci`.

Scope = context folder/feature. Examples:

- `auth/` folder => `feat(auth): add refresh token rotation`
- `room/` folder => `fix(room): normalize room code casing`
- `editor/` folder => `refactor(editor): extract monaco config`
- Cross-cutting => `chore(ci): pin gradle wrapper`

Small commits. Human-reviewable. Hard limits:

- Max 2 files per commit.
- ~100 lines changed per commit (add + del).
- Reviewer must never need to open more than 3 files to review a commit.

If change exceeds limits: split commit. One logical change per commit. No bundling. No "WIP" commits on shared branches.

## 8. Security

- No hardcoded secrets. No JWT keys, DB passwords, API tokens in source.
- Passwords: Argon2id only.
- Auth cookies: `httpOnly: true`, `secure: true`, `sameSite: strict`.
- Refresh tokens: store SHA-256 hash in DB. Must support instant revocation.
