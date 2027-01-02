# AGENTS.md

Codelive = real-time classroom code-sharing app.
`SPEC.md` = functional truth. `AGENTS.md` = agent rules.

## Stack

- Web (`codelive-web/`): React 19, TS 7 (`strict: true`), Vite, Monaco (`@monaco-editor/react`). Standalone npm pkg, no root `package.json`.
- API (`codelive-api/`): Java 25 LTS, Spring Boot 4.x, WebSockets + STOMP, Spring Security + JWT, Argon2id, PostgreSQL 18, Redis 7+.
- Tests: oxlint, Vitest + RTL, JUnit 5 + Testcontainers, Playwright.

## Commands

Run from repo root (Windows: `npm.cmd`/`npx.cmd`):

- Web lint: `npm --prefix codelive-web run lint`
- Web typecheck: `npm --prefix codelive-web run typecheck`
- Web test: `npm --prefix codelive-web run test`
- Web build: `npm --prefix codelive-web run build`
- API test: `cd codelive-api && ./mvnw test`
- E2E: `npx playwright test`
- Diff check: `git diff --check`

## Rules

- Prompt only on clean Git tree. No mixed human/AI uncommitted edits.
- Tool/file access gated by `.agents/settings.json` (`permissions`). Never bypass.
- Search/reuse existing helpers before write new code.
- Respect layer boundaries. Never touch denied/protected files.
- Hide multi-step logic behind narrow interface. Keep caller thin.
- Fail check => fix spec/prompt, regenerate. No silent manual band-aids in generated seam.
- TS `strict: true` + Java 25 types. No `any`. Let compiler fail bad signatures.
- Run affected commands above after edits. Never claim done on red. Never suppress lint, delete tests, or weaken assertions.
- Max 3 failed attempts on same check. Stop and report root cause + failing log.
- Encode `SPEC.md` critical rules as executable tests, not prose.

## Hard Constraints

- Surgical edits only. No drive-by refactors.
- No invented paths, APIs, versions, hashes, or outputs. Read real files first.
- No hardcoded secrets, JWT keys, DB passwords, or tokens.
- Keep commits small (Conventional Commits: `type(scope): subject`, max 2 files, ~100 lines).
