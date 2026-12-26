-- Writing a document together (US-178, design D4 and D6 of change us-178-document-co-editing).
--
-- The shared text of a chapter is stored as Yjs updates the server does not read. A state exists while a chapter
-- has writers and is dropped at the end of its last session; an epoch is one continuous run of updates.
CREATE TABLE documentation_text_states (
    id                 UUID        PRIMARY KEY,
    entity_chapter_id  UUID        REFERENCES entity_document_chapters (id) ON DELETE CASCADE,
    solution_chapter_id UUID       REFERENCES solution_document_chapters (id) ON DELETE CASCADE,
    epoch              UUID        NOT NULL,
    -- the version of the chapter the seed was taken from; null until the first writer seeded the state
    seed_version       BIGINT      NULL,
    snapshot           BYTEA       NULL,
    snapshot_seq       BIGINT      NOT NULL DEFAULT 0 CONSTRAINT documentation_text_states_snapshot_seq CHECK (snapshot_seq >= 0),
    seq                BIGINT      NOT NULL DEFAULT 0 CONSTRAINT documentation_text_states_seq CHECK (seq >= snapshot_seq),
    -- the highest seq a saved version covers, the chapter version and the text of the last save of the session; a
    -- chapter version beyond it was written from elsewhere and is merged into the shared text (design D7)
    saved_seq          BIGINT      NOT NULL DEFAULT 0 CONSTRAINT documentation_text_states_saved_seq CHECK (saved_seq >= 0),
    saved_version      BIGINT      NOT NULL,
    saved_content      TEXT        NOT NULL CONSTRAINT documentation_text_states_saved_content CHECK (length(saved_content) <= 100000),
    created_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT documentation_text_states_one_chapter CHECK ((entity_chapter_id IS NULL) <> (solution_chapter_id IS NULL))
);
CREATE UNIQUE INDEX documentation_text_states_entity ON documentation_text_states (entity_chapter_id)
    WHERE entity_chapter_id IS NOT NULL;
CREATE UNIQUE INDEX documentation_text_states_solution ON documentation_text_states (solution_chapter_id)
    WHERE solution_chapter_id IS NOT NULL;

CREATE TABLE documentation_text_updates (
    state_id   UUID    NOT NULL REFERENCES documentation_text_states (id) ON DELETE CASCADE,
    seq        BIGINT  NOT NULL CONSTRAINT documentation_text_updates_seq CHECK (seq >= 1),
    client     BIGINT  NOT NULL,
    counter    BIGINT  NOT NULL,
    -- empty once a snapshot replaced the update; the row stays to recognize a message sent again
    data       BYTEA   NOT NULL,
    person_id  BIGINT  NULL REFERENCES persons (id),
    PRIMARY KEY (state_id, seq),
    -- a message is stored once
    CONSTRAINT documentation_text_updates_message UNIQUE (state_id, client, counter)
);

-- The open version of a person (design D6): it changes with every save until it closes. A version closed before this
-- change is its own begin and end.
ALTER TABLE entity_document_chapter_versions
    ADD COLUMN opened_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN closed_at     TIMESTAMPTZ NULL DEFAULT now(),
    ADD COLUMN idle_minutes  INTEGER     NULL,
    ADD COLUMN max_minutes   INTEGER     NULL,
    ADD COLUMN close_reason  TEXT        NULL,
    -- the fields (title, alias, content) changed since the version opened, for the audit event of its close
    ADD COLUMN changed_fields TEXT[]     NOT NULL DEFAULT '{}';
UPDATE entity_document_chapter_versions SET opened_at = saved_at, closed_at = saved_at;
ALTER TABLE entity_document_chapter_versions
    ADD CONSTRAINT entity_document_chapter_versions_closed CHECK (close_reason IS NULL OR closed_at IS NOT NULL),
    ADD CONSTRAINT entity_document_chapter_versions_reason CHECK (close_reason IN ('idle', 'max', 'left', 'restore',
        'write', 'go-live', 'read-only'));
CREATE UNIQUE INDEX entity_document_chapter_versions_open ON entity_document_chapter_versions (chapter_id, saved_by)
    WHERE closed_at IS NULL;

ALTER TABLE solution_document_chapter_versions
    ADD COLUMN opened_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN closed_at     TIMESTAMPTZ NULL DEFAULT now(),
    ADD COLUMN idle_minutes  INTEGER     NULL,
    ADD COLUMN max_minutes   INTEGER     NULL,
    ADD COLUMN close_reason  TEXT        NULL,
    -- the fields (title, alias, content) changed since the version opened, for the audit event of its close
    ADD COLUMN changed_fields TEXT[]     NOT NULL DEFAULT '{}';
UPDATE solution_document_chapter_versions SET opened_at = saved_at, closed_at = saved_at;
ALTER TABLE solution_document_chapter_versions
    ADD CONSTRAINT solution_document_chapter_versions_closed CHECK (close_reason IS NULL OR closed_at IS NOT NULL),
    ADD CONSTRAINT solution_document_chapter_versions_reason CHECK (close_reason IN ('idle', 'max', 'left', 'restore',
        'write', 'go-live', 'read-only'));
CREATE UNIQUE INDEX solution_document_chapter_versions_open ON solution_document_chapter_versions (chapter_id, saved_by)
    WHERE closed_at IS NULL;

REVOKE ALL ON documentation_text_states, documentation_text_updates FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE, DELETE ON documentation_text_states, documentation_text_updates TO oea_app;
