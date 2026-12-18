-- Co-editing of diagrams (change us-162-diagram-co-editing D4, D7; US-162, REQ-199; docs/data-model.puml,
-- business-objects/diagram.md). Runs as oea_owner.

-- The counter of the operations of a diagram: gap-free, because a rollback also reverts it (design D4). The row lock
-- of the diagram serializes its writers.
ALTER TABLE diagrams
    ADD COLUMN operation_seq BIGINT NOT NULL DEFAULT 0 CONSTRAINT diagrams_operation_seq_check CHECK (operation_seq >= 0);

-- The versions per author: the operations of one author on one object (the layout of the diagram, or an entity or a
-- connection changed through it) while the idle and the maximum window allow (design D7). A close is not an operation.
CREATE TABLE diagram_versions (
    id                BIGSERIAL   PRIMARY KEY,
    diagram_id        UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    person_id         BIGINT      NOT NULL REFERENCES persons (id),
    object_type       TEXT        NOT NULL CONSTRAINT diagram_versions_object_type CHECK (object_type IN ('layout', 'entity')),
    -- the entity or connection; null for the layout
    object_id         INTEGER     NULL REFERENCES entities (id),
    opened_at         TIMESTAMPTZ NOT NULL,
    last_operation_at TIMESTAMPTZ NOT NULL,
    closed_at         TIMESTAMPTZ NULL,
    first_seq         BIGINT      NOT NULL,
    last_seq          BIGINT      NOT NULL,
    operation_count   INTEGER     NOT NULL CONSTRAINT diagram_versions_operation_count CHECK (operation_count >= 1),
    -- the windows when the version opened
    idle_minutes      INTEGER     NOT NULL,
    max_minutes       INTEGER     NOT NULL,
    close_reason      TEXT        NULL CONSTRAINT diagram_versions_close_reason CHECK (close_reason IN ('idle', 'max', 'left')),
    CONSTRAINT diagram_versions_object CHECK ((object_type = 'layout') = (object_id IS NULL)),
    CONSTRAINT diagram_versions_closed CHECK ((closed_at IS NULL) = (close_reason IS NULL))
);

-- at most one open version per diagram, person and object
CREATE UNIQUE INDEX diagram_versions_open ON diagram_versions (diagram_id, person_id, COALESCE(object_id, 0))
    WHERE closed_at IS NULL;
CREATE INDEX diagram_versions_list ON diagram_versions (diagram_id, id DESC);

-- The operation log: one row per attribute written, with the old and new value. Append-only for the runtime role.
CREATE TABLE diagram_operations (
    id            BIGSERIAL   PRIMARY KEY,
    diagram_id    UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    server_seq    BIGINT      NOT NULL CONSTRAINT diagram_operations_server_seq CHECK (server_seq >= 1),
    kind          TEXT        NOT NULL,
    target_type   TEXT        NOT NULL CONSTRAINT diagram_operations_target_type
                              CHECK (target_type IN ('shape', 'edge', 'line', 'entity', 'connection')),
    target_id     TEXT        NOT NULL,
    attribute     TEXT        NULL,
    old_value     JSONB       NULL,
    new_value     JSONB       NULL,
    -- the entity version an entity operation wrote (grouping of the entity history, design D7)
    entity_version INTEGER    NULL,
    person_id     BIGINT      NOT NULL REFERENCES persons (id),
    applied_at    TIMESTAMPTZ NOT NULL,
    version_id    BIGINT      NOT NULL REFERENCES diagram_versions (id),
    undo_of       BIGINT      NULL
);

CREATE UNIQUE INDEX diagram_operations_seq ON diagram_operations (diagram_id, server_seq, COALESCE(attribute, ''), target_id);
CREATE INDEX diagram_operations_target ON diagram_operations (target_type, target_id, entity_version);
CREATE INDEX diagram_operations_version ON diagram_operations (version_id, id);

-- The windows of the versions (design D7), a resource of its own with a version like the four-eyes setting (V72).
ALTER TABLE system_settings
    ADD COLUMN collaboration_version_idle_minutes INTEGER NOT NULL DEFAULT 2
        CONSTRAINT system_settings_collab_idle CHECK (collaboration_version_idle_minutes BETWEEN 1 AND 60),
    ADD COLUMN collaboration_version_max_minutes INTEGER NOT NULL DEFAULT 15
        CONSTRAINT system_settings_collab_max CHECK (collaboration_version_max_minutes BETWEEN 5 AND 240),
    ADD COLUMN collaboration_versions_version INTEGER NOT NULL DEFAULT 1
        CONSTRAINT system_settings_collab_version CHECK (collaboration_versions_version >= 1),
    ADD CONSTRAINT system_settings_collab_window CHECK (collaboration_version_max_minutes >= collaboration_version_idle_minutes);

REVOKE ALL ON diagram_versions, diagram_operations FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE ON diagram_versions TO oea_app;
GRANT SELECT, INSERT ON diagram_operations TO oea_app;
GRANT USAGE ON SEQUENCE diagram_versions_id_seq, diagram_operations_id_seq TO oea_app;
