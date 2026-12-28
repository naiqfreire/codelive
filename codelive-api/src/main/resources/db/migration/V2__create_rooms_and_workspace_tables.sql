CREATE TABLE rooms (
    id            UUID PRIMARY KEY,
    host_id       UUID          NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    code          VARCHAR(6)    NOT NULL UNIQUE,
    name          VARCHAR(100)  NOT NULL,
    is_private    BOOLEAN       NOT NULL DEFAULT FALSE,
    password_hash VARCHAR(255),
    status        VARCHAR(10)   NOT NULL CHECK (status IN ('ACTIVE', 'INACTIVE')),
    created_at    TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_rooms_host_id ON rooms (host_id);
CREATE INDEX idx_rooms_status ON rooms (status);

CREATE TABLE workspace_items (
    id         UUID PRIMARY KEY,
    room_id    UUID          NOT NULL REFERENCES rooms (id) ON DELETE CASCADE,
    parent_id  UUID          REFERENCES workspace_items (id) ON DELETE CASCADE,
    name       VARCHAR(255)  NOT NULL,
    type       VARCHAR(10)   NOT NULL CHECK (type IN ('FILE', 'FOLDER')),
    extension  VARCHAR(20),
    content    TEXT,
    created_at TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ   NOT NULL DEFAULT now()
);

CREATE INDEX idx_workspace_items_room_id ON workspace_items (room_id);
CREATE INDEX idx_workspace_items_parent_id ON workspace_items (parent_id);

CREATE UNIQUE INDEX uq_workspace_items_sibling_name ON workspace_items (
    room_id,
    COALESCE(parent_id, '00000000-0000-0000-0000-000000000000'::uuid),
    lower(CASE WHEN type = 'FILE' AND extension IS NOT NULL AND extension <> ''
               THEN name || '.' || extension ELSE name END)
);
