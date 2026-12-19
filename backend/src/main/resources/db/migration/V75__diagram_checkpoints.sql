-- Checkpoints and restores of diagrams (change us-166-diagram-checkpoints D1, D2, D5, D7; US-166, REQ-204;
-- docs/data-model.puml, business-objects/diagram.md). Runs as oea_owner.

-- A named state of a diagram: the position of the operation log after the last applied operation when it was named.
-- A checkpoint is only renamed, never deleted (BR-DG-06); it goes with its diagram.
CREATE TABLE diagram_checkpoints (
    id            UUID        PRIMARY KEY,
    diagram_id    UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    -- trimmed by the service, 1 to 200 characters (code points)
    name          TEXT        NOT NULL CONSTRAINT diagram_checkpoints_name_check CHECK (char_length(name) BETWEEN 1 AND 200),
    operation_seq BIGINT      NOT NULL CONSTRAINT diagram_checkpoints_seq_check CHECK (operation_seq >= 0),
    -- raised by every rename (ADR-052)
    version       INTEGER     NOT NULL DEFAULT 1 CONSTRAINT diagram_checkpoints_version_check CHECK (version >= 1),
    created_by    BIGINT      NOT NULL REFERENCES persons (id),
    created_at    TIMESTAMPTZ NOT NULL,
    renamed_by    BIGINT      NULL REFERENCES persons (id),
    renamed_at    TIMESTAMPTZ NULL,
    CONSTRAINT diagram_checkpoints_renamed CHECK ((renamed_by IS NULL) = (renamed_at IS NULL))
);

-- the name is unique within the diagram regardless of case
CREATE UNIQUE INDEX diagram_checkpoints_name ON diagram_checkpoints (diagram_id, lower(name));
CREATE INDEX diagram_checkpoints_list ON diagram_checkpoints (diagram_id, operation_seq DESC, id);

-- The marker of a restore: the versions of the restore lie between first_seq and last_seq (design D5). The state restored
-- to is a checkpoint (shown with its current name) or the end of a version.
CREATE TABLE diagram_restores (
    id              UUID        PRIMARY KEY,
    diagram_id      UUID        NOT NULL REFERENCES diagrams (id) ON DELETE CASCADE,
    person_id       BIGINT      NOT NULL REFERENCES persons (id),
    restored_at     TIMESTAMPTZ NOT NULL,
    -- the position of the operation log the diagram was restored to
    restored_seq    BIGINT      NOT NULL CONSTRAINT diagram_restores_restored_seq CHECK (restored_seq >= 0),
    checkpoint_id   UUID        NULL REFERENCES diagram_checkpoints (id) ON DELETE CASCADE,
    state_version_id BIGINT     NULL,
    -- the operations the restore wrote; both are the last position when it wrote none
    first_seq       BIGINT      NOT NULL,
    last_seq        BIGINT      NOT NULL,
    operation_count INTEGER     NOT NULL CONSTRAINT diagram_restores_count CHECK (operation_count BETWEEN 0 AND 20000),
    skipped         JSONB       NOT NULL DEFAULT '[]'::jsonb,
    CONSTRAINT diagram_restores_state CHECK ((checkpoint_id IS NULL) <> (state_version_id IS NULL))
);

CREATE INDEX diagram_restores_diagram ON diagram_restores (diagram_id, last_seq DESC);

-- The position of the operation log from which the state of a diagram can be reconstructed: rows logged before this change can
-- lack old values (design D2). Diagrams that exist now get their current position, new ones start at 0.
ALTER TABLE diagrams
    ADD COLUMN reconstructable_from_seq BIGINT NOT NULL DEFAULT 0
        CONSTRAINT diagrams_reconstructable_from_seq_check CHECK (reconstructable_from_seq >= 0);
UPDATE diagrams SET reconstructable_from_seq = operation_seq;

-- A restore closes the versions it opens (design D5).
ALTER TABLE diagram_versions DROP CONSTRAINT diagram_versions_close_reason;
ALTER TABLE diagram_versions ADD CONSTRAINT diagram_versions_close_reason
    CHECK (close_reason IN ('idle', 'max', 'left', 'restore'));

REVOKE ALL ON diagram_checkpoints, diagram_restores FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE ON diagram_checkpoints TO oea_app;
GRANT SELECT, INSERT ON diagram_restores TO oea_app;
