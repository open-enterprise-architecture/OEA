-- Documentation in a solution (change us-071-solution-documentation D1; US-071, US-158, REQ-069, REQ-206,
-- UC-09; docs/data-model.puml, business-objects/document-collection.md). Runs as oea_owner.

-- A solution document: a copy of the repository document of an entity (or the seeded templates), or the document
-- of a delta new. One per solution, subject and collection. Deleted with the solution and with its delta.
CREATE TABLE solution_documents (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    solution_id      UUID        NOT NULL REFERENCES solutions (id) ON DELETE CASCADE,
    collection_id    UUID        NOT NULL REFERENCES document_collections (id) ON DELETE RESTRICT,
    entity_id        INTEGER     REFERENCES entities (id) ON DELETE CASCADE,
    delta_id         UUID        REFERENCES entity_deltas (id) ON DELETE CASCADE,
    -- the repository document copied; null when seeded from the templates; no foreign key
    base_document_id UUID,
    version          BIGINT      NOT NULL DEFAULT 1 CONSTRAINT solution_documents_version CHECK (version >= 1),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by       BIGINT      NOT NULL REFERENCES persons (id),
    CONSTRAINT solution_documents_subject CHECK ((entity_id IS NULL) <> (delta_id IS NULL))
);

CREATE UNIQUE INDEX solution_documents_entity_unique ON solution_documents (solution_id, entity_id, collection_id)
    WHERE entity_id IS NOT NULL;
CREATE UNIQUE INDEX solution_documents_delta_unique ON solution_documents (solution_id, delta_id, collection_id)
    WHERE delta_id IS NOT NULL;
-- the notice and the warnings of an entity and collection
CREATE INDEX solution_documents_entity ON solution_documents (entity_id, collection_id) WHERE entity_id IS NOT NULL;
CREATE INDEX solution_documents_delta ON solution_documents (delta_id) WHERE delta_id IS NOT NULL;
-- the count of documented entities of a collection and the check of the foreign key
CREATE INDEX solution_documents_collection ON solution_documents (collection_id);

-- A chapter of a solution document: the columns of entity_document_chapters, and where it came from
CREATE TABLE solution_document_chapters (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id     UUID        NOT NULL REFERENCES solution_documents (id) ON DELETE CASCADE,
    parent_id       UUID,
    template_id     UUID        REFERENCES document_chapter_templates (id) ON DELETE SET NULL,
    title           TEXT        NOT NULL CONSTRAINT solution_document_chapters_title
                                CHECK (length(title) BETWEEN 1 AND 200),
    alias           TEXT        CONSTRAINT solution_document_chapters_alias
                                CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content         TEXT        NOT NULL DEFAULT '' CONSTRAINT solution_document_chapters_content
                                CHECK (length(content) <= 100000),
    position        INT         NOT NULL CONSTRAINT solution_document_chapters_position CHECK (position BETWEEN 0 AND 499),
    version         BIGINT      NOT NULL DEFAULT 1 CONSTRAINT solution_document_chapters_version CHECK (version >= 1),
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by      BIGINT      NOT NULL REFERENCES persons (id),
    -- the repository chapter copied; null for a chapter added in the solution and for a seeded one; no foreign key
    base_chapter_id UUID,
    -- the version of that chapter at the copy, or the one a resolution merged against; null for a chapter added
    base_version    BIGINT      CONSTRAINT solution_document_chapters_base_version CHECK (base_version >= 1),
    -- the text copied, or the repository text a resolution merged against
    base_title      TEXT        CONSTRAINT solution_document_chapters_base_title
                                CHECK (length(base_title) BETWEEN 1 AND 200),
    base_alias      TEXT        CONSTRAINT solution_document_chapters_base_alias
                                CHECK (length(base_alias) BETWEEN 1 AND 60 AND base_alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    base_content    TEXT        CONSTRAINT solution_document_chapters_base_content
                                CHECK (length(base_content) <= 100000),
    -- title, alias or content differ from the base text; always true for a chapter added in the solution
    changed         BOOLEAN     NOT NULL DEFAULT TRUE,
    -- the chapter itself was moved in the solution
    moved           BOOLEAN     NOT NULL DEFAULT FALSE,
    CONSTRAINT solution_document_chapters_base_shape CHECK (
        (base_version IS NULL) = (base_title IS NULL) AND (base_version IS NULL) = (base_content IS NULL)),
    CONSTRAINT solution_document_chapters_document_id UNIQUE (document_id, id),
    CONSTRAINT solution_document_chapters_parent FOREIGN KEY (document_id, parent_id)
        REFERENCES solution_document_chapters (document_id, id) ON DELETE CASCADE,
    CONSTRAINT solution_document_chapters_position_unique UNIQUE NULLS NOT DISTINCT (document_id, parent_id, position)
        DEFERRABLE INITIALLY DEFERRED
);

CREATE UNIQUE INDEX solution_document_chapters_alias_unique ON solution_document_chapters (document_id, lower(alias))
    WHERE alias IS NOT NULL;
CREATE UNIQUE INDEX solution_document_chapters_template_unique ON solution_document_chapters (document_id, template_id)
    WHERE template_id IS NOT NULL;
CREATE INDEX solution_document_chapters_template ON solution_document_chapters (template_id)
    WHERE template_id IS NOT NULL;

-- Every state of a chapter's text, as for the repository; the copy writes version 1
CREATE TABLE solution_document_chapter_versions (
    chapter_id UUID        NOT NULL REFERENCES solution_document_chapters (id) ON DELETE CASCADE,
    version    BIGINT      NOT NULL CONSTRAINT solution_document_chapter_versions_version CHECK (version >= 1),
    title      TEXT        NOT NULL CONSTRAINT solution_document_chapter_versions_title
                           CHECK (length(title) BETWEEN 1 AND 200),
    alias      TEXT        CONSTRAINT solution_document_chapter_versions_alias
                           CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content    TEXT        NOT NULL CONSTRAINT solution_document_chapter_versions_content
                           CHECK (length(content) <= 100000),
    saved_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    saved_by   BIGINT      NOT NULL REFERENCES persons (id),
    PRIMARY KEY (chapter_id, version)
);

-- The copied chapters the solution deleted, also those deleted with their parent
CREATE TABLE solution_document_removed_chapters (
    document_id     UUID   NOT NULL REFERENCES solution_documents (id) ON DELETE CASCADE,
    base_chapter_id UUID   NOT NULL,
    base_version    BIGINT NOT NULL CONSTRAINT solution_document_removed_chapters_base_version CHECK (base_version >= 1),
    PRIMARY KEY (document_id, base_chapter_id)
);

-- the version written by a go-live names the solution; kept when the solution is deleted
ALTER TABLE entity_document_chapter_versions
    ADD COLUMN solution_id UUID REFERENCES solutions (id) ON DELETE SET NULL;

REVOKE ALL ON solution_documents, solution_document_chapters, solution_document_chapter_versions,
    solution_document_removed_chapters FROM PUBLIC;
GRANT SELECT, INSERT, UPDATE, DELETE ON solution_documents, solution_document_chapters,
    solution_document_chapter_versions, solution_document_removed_chapters TO oea_app;
