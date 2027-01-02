# Workflow

Run phases in order. Stop on any blocker or cap hit.

## 1. Branch

- Ensure clean Git tree (`git status`).
- `git checkout develop && git pull`
- Create branch: `git checkout -b <type>/<short-slug>` (e.g., `feat/room-heartbeat`).

## 2. Plan (Grounded in `SPEC.md`)

- Read relevant `SPEC.md` section + existing code. Never guess paths/APIs.
- Ask concise clarifying questions until intent + edge cases are locked.
- Create `.planning/phases/<phase-name>.md`:
  - **Goal**: 1 sentence.
  - **Scope**: files to add/edit (max 2 files per commit, ~100 lines).
  - **Tests**: failing test cases to write first (unit/integration/E2E).
  - **Out of scope**: explicit exclusions.
- Wait for user approval before Step 3.

## 3. Implement (TDD)

- Write failing test(s) first. Run target test and confirm red.
- Write minimal code to pass. Reuse existing helpers; keep interfaces deep.
- No drive-by refactors. No weakening assertions.

## 4. Verify & Review

- Run affected checks from `AGENTS.md`: lint, typecheck, tests, build, `git diff --check`.
- On failure: read full log, fix root cause, re-run (max 3 retries, then stop & escalate).
- Review `git diff`: catch unused imports, stray deps, edge cases, secrets.
- Re-verify after any fix. Report commands run + results only.
