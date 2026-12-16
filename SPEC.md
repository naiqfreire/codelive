# Codelive: Real-Time Classroom Code Sharing Platform — Technical Specification

## 1. Project Overview & Problem Statement

### 1.1 Context

In college classrooms and academic environments, professors and instructors frequently share source code through presentation slides or screen shares. The presentation view is strictly controlled by the presenter, who dictates zoom levels, page transitions, visual themes, and scrolling.

### 1.2 Problem Statement

Students face significant friction attempting to follow, read, and comprehend live code during lectures:

- **Legibility & Distance**: Code rendered on projection screens is often unreadable for students seated far from the screen.
- **Pacing & Recovery**: Students who arrive late or miss a slide transition cannot recover previous code snippets without disrupting the lecture.
- **Visual Constraints**: Students cannot adjust visual themes or font sizes to accommodate personal visual preferences or accessibility needs.

### 1.3 Proposed Solution

**Codelive** is a real-time, low-latency code-sharing web platform designed for educational environments. Hosts (instructors) broadcast their active code workspace in real time while spectators (students) follow along in read-only mode using personal viewer settings (themes, font sizes, independent scrolling, and file navigation).

---

## 2. Technical Stack & Pinned Standards

To ensure deterministic builds, guard against breaking API changes, and provide clear boundaries for AI-assisted development tools, all core runtime environments and primary libraries are explicitly pinned.

### 2.1 Technology Stack

| Layer                      | Technology               | Pinned Version / Requirement    | Purpose                                              |
| :------------------------- | :----------------------- | :------------------------------ | :--------------------------------------------------- |
| **Frontend Framework**     | React                    | 19.x                            | Component UI rendering                               |
| **Frontend Language**      | TypeScript               | 7.x                             | Strict static typing (`strict: true`)                |
| **Build Tooling**          | Vite                     | latest                          | HMR and production bundle optimization               |
| **Code Editor**            | Monaco Editor            | `@monaco-editor/react`          | Browser code rendering & read-only spectator view    |
| **Backend Runtime**        | Java                     | 25 LTS                          | Server runtime environment                           |
| **Backend Framework**      | Spring Boot              | 4.x                             | REST API, WebSocket server, and Security             |
| **Real-Time Transport**    | WebSockets + STOMP       | `spring-boot-starter-websocket` | Full-duplex room update broadcasting                 |
| **Security & Auth**        | Spring Security + JWT    | `jjwt` / Argon2id               | Token management & password hashing                  |
| **Database & Persistence** | PostgreSQL / Redis       | Production DB                   | Room metadata and workspace tree persistence         |
| **Frontend Testing**       | ESLint + Vitest          | Standard ruleset                | Static analysis and unit test suite                  |
| **Backend Testing**        | JUnit 5 + Testcontainers | Testcontainers Java 25          | Database and protocol integration tests              |
| **E2E Testing**            | Playwright               | latest                          | Multi-context host/spectator real-time UI validation |

---

## 3. Architecture & Real-Time Sync Strategy

### 3.1 Network Protocol

Real-time code and room updates are transmitted over **WebSockets with STOMP messaging** powered by Spring WebSocket.

- **Client Connection Handshake**: `ws://<host>/ws-codelive`
- **Host Publish Endpoint**: `/app/room/{roomCode}/editor`
- **Spectator Subscribe Channel**: `/topic/room/{roomCode}/updates`
- **Heartbeat & Presence Channel**: `/app/room/{roomCode}/heartbeat`

### 3.2 Update Granularity & Debouncing

1. **Keystroke Synchronization**: Code edits in the host editor trigger WebSocket STOMP messages debounced at **300ms** to prevent network flooding while maintaining live responsiveness.
2. **Payload Structure**: Updates carry the targeted `fileId`, operational offset or full line diff, updated file checksum, and timestamp.
3. **Local Spectator Viewport Independence**: Spectators consume raw code updates into their local Monaco Editor instance. Local cursor positions, scroll offsets, font scaling, and visual themes remain entirely client-side and unconstrained by the host.

---

## 4. Authentication & Security Specification

### 4.1 Host Authentication (Registered Users)

- **Registration**: Requires valid email and password.
- **Password Hashing**: Passwords must be hashed using **Argon2id** with high memory cost parameters before storage.
- **Dual-Token Architecture**:
  - **Access Token**: Short-lived JWT (`maxAge: 15 minutes`), sent on path `'/'`. Used for authenticating REST requests and WebSocket handshakes.
  - **Refresh Token**: Long-lived JWT (`maxAge: 7 days`), sent on restricted path `'/auth/refresh'`. Stored as a SHA-256 hash in the database to enable instant session revocation on logout.
- **Cookie Security Flags**: Both tokens are delivered exclusively in HTTP response headers using `httpOnly: true`, `secure: true`, and `sameSite: strict`.

### 4.2 Spectator Access (Account-Free)

- **Anonymous Access**: Spectators join rooms without creating an account by providing a valid room code, a room-unique nickname, and the room password (if private).
- **Spectator Session Token**: Upon joining, the backend issues an ephemeral room-scoped JWT stored in `sessionStorage` or a session cookie.

---

## 5. Functional System Invariants & Business Logic

### 5.1 Room Lifecycle & State Management

1. **Creation**: Registered hosts specify a room name and access mode (`PUBLIC` or `PRIVATE`). Private rooms require an Argon2id-hashed password.
2. **Room Code Normalization**:
   - Each room receives a unique **6-character normalized code**.
   - Character Set: Uppercase alphanumeric `[A-Z, 2-9]`, excluding visually ambiguous characters (`0`, `O`, `1`, `I`).
3. **Room Status Lifecycle**:
   - `ACTIVE`: Assigned when the host is actively connected and sending heartbeats.
   - `INACTIVE`: Assigned when the host disconnects or fails the **30-second ping/pong heartbeat timeout**.
4. **Room Discovery & Join Restraints**: Spectators cannot discover, view, or join `INACTIVE` rooms.
5. **Room Deletion**: Deletion requires explicit confirmation and is permitted **only** when the room is currently in `INACTIVE` state.
6. **Presence Monitoring**: Active rooms expose a live spectator list and real-time spectator count.

### 5.2 Spectator Access & Constraints

1. **Read-Only Enforcement**: Spectators are strictly forbidden from modifying room files, folder structures, or room configuration.
2. **Nickname Uniqueness**: Spectator nicknames must be unique within a given active room. Joining with an existing nickname returns a validation error.
3. **Single-Room Invariant**:
   - A single user session cannot join or maintain access to multiple rooms simultaneously.
   - **Backend Enforcement**: When a client issues a room join request, the backend invalidates any prior active spectator session token associated with that client session ID.

### 5.3 File & Directory Management

1. **File System Operations**: Hosts can create, rename, move, and delete files and folders within their room workspace.
2. **Filename Uniqueness Invariant**: Two files of the same type/extension (e.g., `.js`, `.md`) cannot share the exact same case-insensitive name within the same folder directory.

### 5.4 System Resource Boundaries

To prevent backend memory exhaustion and WebSocket frame congestion, the system enforces hard operational caps:

- **Max File Size**: **5,000 lines** per file.
- **Max Workspace Items**: **50 total items** (files + folders) per room.
- **Max Active Capacity**: **30 spectators** per active room. Joining attempts beyond 30 return a `ROOM_FULL` capacity error.

## 6. Data Model & Dual-Database Persistence Specifications

Codelive employs a dual-database polyglot architecture combining **PostgreSQL** (relational core + JSON document storage) and **Redis** (in-memory caching + real-time presence engine).

### 6.1 Database Strategy & Responsibilities

| Engine            | Storage Paradigm    | Primary Responsibilities                                                                                                                                    |
| :---------------- | :------------------ | :---------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **PostgreSQL 18** | Relational + JSONB  | Persistent relational domain models (`users`, `rooms`, `refresh_tokens`, `workspace_items`) and semi-structured `user_settings` (stored as native `JSONB`). |
| **Redis 7+**      | In-Memory Key-Value | 30-second host heartbeats (with TTL auto-expiration), spectator presence lists, WebSocket connection state, and token bucket rate limiters.                 |

### 6.2 Relational Entities & JSONB Schemas (PostgreSQL)

#### `user`

- `id` (UUID, Primary Key)
- `email` (VARCHAR, Unique, Not Null)
- `password_hash` (VARCHAR, Argon2id)
- `created_at` (TIMESTAMP WITH TIME ZONE)

#### `user_settings`

- `user_id` (UUID, Primary Key, Foreign Key -> `users.id`)
- `preferences` (JSONB, Default `'{"theme": "vs-dark", "fontSize": 14, "minimap": true, "tabSize": 2}'::jsonb`)
- `updated_at` (TIMESTAMP WITH TIME ZONE)

#### `room`

- `id` (UUID, Primary Key)
- `host_id` (UUID, Foreign Key -> `users.id`)
- `code` (VARCHAR(6), Unique, Indexed)
- `name` (VARCHAR(100), Not Null)
- `is_private` (BOOLEAN, Default False)
- `password_hash` (VARCHAR, Nullable, Argon2id)
- `status` (ENUM: `ACTIVE`, `INACTIVE`)
- `created_at` (TIMESTAMP WITH TIME ZONE)
- `updated_at` (TIMESTAMP WITH TIME ZONE)

#### `refresh_token`

- `id` (UUID, Primary Key)
- `user_id` (UUID, Foreign Key -> `users.id`)
- `token_hash` (VARCHAR(64), SHA-256)
- `expires_at` (TIMESTAMP WITH TIME ZONE)
- `revoked` (BOOLEAN, Default False)

#### `workspace_item`

- `id` (UUID, Primary Key)
- `room_id` (UUID, Foreign Key -> `rooms.id`)
- `parent_id` (UUID, Nullable Foreign Key -> `workspace_items.id`)
- `name` (VARCHAR(255), Not Null)
- `type` (ENUM: `FILE`, `FOLDER`)
- `extension` (VARCHAR(20), Nullable)
- `content` (TEXT, Nullable for files, max 5,000 lines)
- `created_at` (TIMESTAMP WITH TIME ZONE)
- `updated_at` (TIMESTAMP WITH TIME ZONE)

### 6.3 In-Memory Key-Value Schemas (Redis)

#### Host Heartbeat Key

- **Pattern**: `room:{code}:heartbeat`
- **Type**: String / Timestamp
- **TTL**: 30 seconds (Key expiration automatically sets room status to `INACTIVE`).

#### Spectator Presence & Nicknames

- **Pattern**: `room:{code}:spectators`
- **Type**: Hash (`clientSessionId` -> `nickname`)
- **Usage**: Fast nickname uniqueness checks and live spectator counts without touching SQL.

#### Spectator Single-Room Binding

- **Pattern**: `session:{clientSessionId}:active_room`
- **Type**: String (`roomCode`)
- **Usage**: Server-side validation enforcing the single-room invariant.

#### Rate Limiting Buckets

- **Pattern**: `ratelimit:{clientIp}:{endpoint}`
- **Type**: String / Token Bucket counter (TTL: 60s)

## 7. Automated Testing Strategy & Acceptance Criteria

### 7.1 Static & Component Testing (Frontend)

- **ESLint**: Zero lint warnings under strict TypeScript rules.
- **Vitest / React Testing Library**: Component unit tests verifying that spectator Monaco instances mount with `readOnly: true` and local theme controls operate independently of host props.

### 7.2 Backend & Infrastructure Integration Testing

- **JUnit 5 & Spring Boot Test**:
  - Verify token issuing, refresh rotation, and cookie header security flags.
  - Test STOMP protocol handlers for room join, message broadcasting, and disconnection handlers.
- **Testcontainers (Java 25)**:
  - Spin up isolated PostgreSQL containers during build execution (`./gradlew test`).
  - Validate database migrations, unique index constraints (room codes, unique filenames per directory), and SHA-256 refresh token lookup operations.

### 7.3 End-to-End (E2E) Acceptance Criteria (Playwright)

#### Test Scenario 1: Real-Time Keystroke Sync & Viewer Independence

- **Given** Host A creates a room and Spectator B joins via Room Code.
- **When** Host A types code into `main.ts` in Monaco Editor.
- **Then** Spectator B sees `main.ts` updated in real-time within 300ms.
- **And** Spectator B can switch viewer theme to `vs-dark` and scroll to line 100 without affecting Host A's viewport.

#### Test Scenario 2: Heartbeat & Inactive Room Transition

- **Given** an active room with 5 spectators.
- **When** Host A closes their browser tab unexpectedly.
- **Then** after 30 seconds of failed heartbeat pings, the backend marks the room status as `INACTIVE`.
- **And** attempts by new spectators to join using the room code are rejected with `ROOM_INACTIVE`.

#### Test Scenario 3: Single-Room Invariant Enforcement

- **Given** Spectator B is active in Room X.
- **When** Spectator B opens a new tab and attempts to join Room Y with the same client session.
- **Then** Spectator B's active session in Room X is terminated by the backend, allowing only Room Y access.

#### Test Scenario 4: Resource Limit Rejection

- **Given** a room containing 50 files/folders or 30 connected spectators.
- **When** Host A attempts to create the 51st file OR Spectator 31 attempts to join.
- **Then** the backend rejects the request with a descriptive validation payload (`LIMIT_EXCEEDED`).

```

```
