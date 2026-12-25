-- Deletions and restores of deleted entities for the recent changes of the message log (US-172, REQ-224; design D4 of
-- us-172-message-log). A deletion and an undeletion write no version (ADR-019), so they get a row of their own here:
-- one row per operation, for the entity deleted or restored on its own; what the cascade took along is only counted.
-- Append-only for the runtime role, as the version headers. The audit log is not the source: only auditors read it.
CREATE TABLE entity_lifecycle_events (
    id              BIGSERIAL   PRIMARY KEY,
    entity_id       INTEGER     NOT NULL REFERENCES entities (id),
    kind            TEXT        NOT NULL CHECK (kind IN ('deleted', 'undeleted')),
    changed_by      BIGINT      NOT NULL REFERENCES persons (id),
    changed_at      TIMESTAMPTZ NOT NULL,
    cascaded_count  INTEGER     NOT NULL DEFAULT 0 CHECK (cascaded_count >= 0)
);

-- The merge with the version headers reads both newest first by (changed_at, id) (design D4)
CREATE INDEX entity_lifecycle_events_recent ON entity_lifecycle_events (changed_at DESC, id DESC);
CREATE INDEX entity_lifecycle_events_entity ON entity_lifecycle_events (entity_id);
CREATE INDEX entity_version_headers_recent ON entity_version_headers (changed_at DESC, id DESC);

-- The entities deleted today, with their cascade; earlier restores cannot be reconstructed (the deletion data is
-- cleared by a restore), so they have no row.
INSERT INTO entity_lifecycle_events (entity_id, kind, changed_by, changed_at, cascaded_count)
SELECT e.id, 'deleted', e.deleted_by, e.deleted_at,
       (SELECT count(*) FROM entities c WHERE c.deleted_with_entity_id = e.id AND c.deleted_at = e.deleted_at)
FROM entities e
WHERE e.deleted_at IS NOT NULL AND e.deleted_with_entity_id IS NULL AND e.deleted_by IS NOT NULL
ORDER BY e.deleted_at, e.id;

REVOKE ALL ON entity_lifecycle_events FROM PUBLIC;
GRANT SELECT, INSERT ON entity_lifecycle_events TO oea_app;
GRANT USAGE ON SEQUENCE entity_lifecycle_events_id_seq TO oea_app;
