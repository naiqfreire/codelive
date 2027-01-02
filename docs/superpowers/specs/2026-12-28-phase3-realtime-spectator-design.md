# Phase 3 Design: Real-Time Spectator Experience

**Date:** 2026-12-28  
**Phase:** 3 – Real-Time Spectator Experience  
**Status:** Implemented (approved in conversation)

---

## Intent & Why

Spectators must join active rooms anonymously (room code + nickname + optional private password), with server-enforced constraints (nickname uniqueness, room capacity, single-room invariant), receive code updates over STOMP within 300 ms of host edits, and use an independent read-only Monaco viewer (own theme, font size, scroll). Phase 2 shipped the entry surface and host workspace; nothing in this phase exists yet.

## Goals / Non-goals / Anti-goals

**Goals:**
- Anonymous join via REST with room-code lookup; server validates room ACTIVE, nickname unique in room, private password if required, ≤30 active spectators, single-room binding per client session.
- Issue an ephemeral room-scoped JWT delivered in an `HttpOnly` + `Secure` + `SameSite=Strict` session cookie (no Max-Age), plus a stable client-session identifier for the single-room invariant (D-16). No token in JS/web storage.
- Host publishes editor changes to `/app/room/{code}/editor` (client debounced at 300 ms); spectator subscribes to `/topic/room/{code}/updates`.
- Spectator Monaco viewer is read-only, with independent theme, font size, and scroll; no mutation of host viewport.

**Non-goals:** E2E (Phase 4), public directory, rate-limit buckets, spectator presence keys beyond heartbeat, explicit stop/deactivate endpoint.

**Anti-goals:** any spectator path that can modify files, room config, or the host's editor; any storage of spectator tokens outside the HttpOnly session cookie.

## Constraints

Grounded in SPEC.md, AGENTS.md, and Phase 2 decisions (D-01, D-05, D-06, D-13, D-15, D-16):
- Code normalization: trim + uppercase; 6 chars, alphabet `[A-Z,2-9]` minus `0/O/1/I`.
- Heartbeat: Redis `room:{code}:heartbeat` key, 30 s TTL; room ACTIVE only with live heartbeat.
- STOMP endpoints: handshake `/ws-codelive`; app prefix `/app`; host publish `/app/room/{code}/heartbeat` (existing) and `/app/room/{code}/editor` (new); broker prefix `/topic`.
- Security: dual-JWT for hosts only; spectator JWT is session-scoped; access to STOMP handshake is authenticated for hosts.
- Caps: max 5,000 lines/file, max 50 workspace items/room, max 30 spectators per active room.
- Tests: JUnit 5 + Testcontainers Postgres/Redis; Vitest/RTL for frontend; Playwright only in Phase 4.

## Approaches

**Option A — Full integration (chosen).** Add:
1. `POST /rooms/{code}/join` (or `/join` with code+nickname+password in body) — validates ACTIVE room, password (Argon2id compare), nickname uniqueness (Redis hash `room:{code}:spectators`), capacity (≤30), single-room binding (invalidate prior `session:{clientSessionId}:active_room`), then issues the spectator session cookie and a client-session id (e.g. generated on join, returned via a public endpoint or embedded in a cookie with no JS storage).
2. STOMP editor publish from host frontend; spectator subscribes to `/topic/room/{code}/updates`; backend relays payload (fileId, offset/line diff or full content, checksum, timestamp).
3. Frontend: join form completion, STOMP client (`@stomp/stompjs`), spectator Monaco wrapper with read-only option, per-spectator theme/font/scroll settings.

**Option B — Stub/minimal.** Only UI join form + lookup; no token, no STOMP, no viewer. Rejected: leaves SPEC §5.2/§5.4 and the 300 ms sync requirement unmet.

**Option C — STOMP-only broadcast.** Host publishes to `/app/room/{code}/editor`; spectator connects via `@stomp/stompjs` to `/ws-codelive` and joins topic. Rejected: lacks authentication, JWT, session cookies, single-room enforcement, and independent viewer settings.

Trade-off: A is the largest, but it is the only one that satisfies every Phase 3 requirement using existing auth/STOMP plumbing.

## How Decided

- Join REST path: `POST /rooms/{code}/join` with body `{nickname, password?}` returning `{code, nickname}`; public (no host auth).
- Error codes: `ROOM_NOT_FOUND` (404), `ROOM_INACTIVE` (410), `INVALID_NICKNAME` (400), `NICKNAME_TAKEN` (409), `ROOM_FULL` (409), `WRONG_PASSWORD` (401), `FORBIDDEN` (403), `INVALID_REQUEST` (400).
- Spectator JWT: 12 h TTL, signed with the access JWT secret, `token_type=spectator`, claims `room_code` and `nickname`, stored only in the `spectator_token` cookie (HttpOnly + Secure + SameSite=Strict, session cookie/no Max-Age).
- Client session id: UUID in the `client_session_id` cookie (HttpOnly, 7-day Max-Age); server stores `room:{code}:spectators` hash (`clientSessionId -> nickname`) and `session:{clientSessionId}:active_room`. Joining a new room removes the client from the prior room hash and overwrites `active_room`; `JwtAuthenticationFilter` re-checks Redis so prior tokens stop authenticating immediately.
- Editor broadcast: host frontend debounces edits at 300 ms and publishes to `/app/room/{code}/editor`; backend validates host ownership and that `fileId` is a file in the room, computes a SHA-256 checksum, and relays `EditorUpdate(fileId, content, checksum, timestamp)` to `/topic/room/{code}/updates`.
- Spectator watch REST: `GET /rooms/{code}/watch/items` and `GET /rooms/{code}/watch/items/{id}/content` (spectator JWT only, room-scoped, ACTIVE-room check).
- Viewer: route `/watch/:code`; read-only Monaco with local theme/font-size controls; no host configuration shared.

## What's Left

- Phase 4: Playwright multi-context E2E validation of the full host/spectator flow and invariants.
- Frontend unit/integration coverage is in Vitest; backend integration coverage is in `RoomJoinIntegrationTest`.
