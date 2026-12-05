-- Documentation of entities (change us-071-entity-documentation D1; US-071, US-129, US-130, REQ-069,
-- REQ-132, REQ-133, UC-09; docs/data-model.puml, business-objects/document-collection.md). Runs as oea_owner.

-- A document: one per entity and document collection. The version grows with every change of the
-- structure (create, move, delete of a chapter). A deleted entity keeps its rows (soft delete, ADR-019);
-- the cascade covers only a physical purge.
CREATE TABLE entity_documents (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_id     INTEGER     NOT NULL REFERENCES entities (id) ON DELETE CASCADE,
    collection_id UUID        NOT NULL REFERENCES document_collections (id) ON DELETE RESTRICT,
    version       BIGINT      NOT NULL DEFAULT 1 CONSTRAINT entity_documents_version CHECK (version >= 1),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by    BIGINT      NOT NULL REFERENCES persons (id),
    CONSTRAINT entity_documents_unique UNIQUE (entity_id, collection_id)
);

-- the count of documented entities of a collection (D9) and the check of the foreign key
CREATE INDEX entity_documents_collection ON entity_documents (collection_id);

-- A chapter: free, nested and ordered; seeded from a template, which the chapter outlives
CREATE TABLE entity_document_chapters (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id UUID        NOT NULL REFERENCES entity_documents (id) ON DELETE CASCADE,
    parent_id   UUID,
    template_id UUID        REFERENCES document_chapter_templates (id) ON DELETE SET NULL,
    title       TEXT        NOT NULL CONSTRAINT entity_document_chapters_title
                            CHECK (length(title) BETWEEN 1 AND 200),
    alias       TEXT        CONSTRAINT entity_document_chapters_alias
                            CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content     TEXT        NOT NULL DEFAULT '' CONSTRAINT entity_document_chapters_content
                            CHECK (length(content) <= 100000),
    position    INT         NOT NULL CONSTRAINT entity_document_chapters_position CHECK (position BETWEEN 0 AND 499),
    version     BIGINT      NOT NULL DEFAULT 1 CONSTRAINT entity_document_chapters_version CHECK (version >= 1),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by  BIGINT      NOT NULL REFERENCES persons (id),
    -- the parent lies in the same document; a null parent_id skips the FK (MATCH SIMPLE)
    CONSTRAINT entity_document_chapters_document_id UNIQUE (document_id, id),
    CONSTRAINT entity_document_chapters_parent FOREIGN KEY (document_id, parent_id)
        REFERENCES entity_document_chapters (document_id, id) ON DELETE CASCADE,
    -- deferred, so that a move or delete renumbers the siblings in one transaction; the root siblings
    -- share parent_id NULL, which NULLS NOT DISTINCT (PostgreSQL 15) compares as equal
    CONSTRAINT entity_document_chapters_position_unique UNIQUE NULLS NOT DISTINCT (document_id, parent_id, position)
        DEFERRABLE INITIALLY DEFERRED
);

-- the alias is unique in the document ignoring case
CREATE UNIQUE INDEX entity_document_chapters_alias_unique ON entity_document_chapters (document_id, lower(alias))
    WHERE alias IS NOT NULL;

-- a template is linked at most once per document; that it belongs to the collection of the document
-- is checked by the service
CREATE UNIQUE INDEX entity_document_chapters_template_unique ON entity_document_chapters (document_id, template_id)
    WHERE template_id IS NOT NULL;

CREATE INDEX entity_document_chapters_template ON entity_document_chapters (template_id)
    WHERE template_id IS NOT NULL;

-- Every state of a chapter's text: written at creation, on every change of title, alias or content and
-- on every restore; immutable. The primary key also serves the paging newest first.
CREATE TABLE entity_document_chapter_versions (
    chapter_id UUID        NOT NULL REFERENCES entity_document_chapters (id) ON DELETE CASCADE,
    version    BIGINT      NOT NULL CONSTRAINT entity_document_chapter_versions_version CHECK (version >= 1),
    title      TEXT        NOT NULL CONSTRAINT entity_document_chapter_versions_title
                           CHECK (length(title) BETWEEN 1 AND 200),
    alias      TEXT        CONSTRAINT entity_document_chapter_versions_alias
                           CHECK (length(alias) BETWEEN 1 AND 60 AND alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    content    TEXT        NOT NULL CONSTRAINT entity_document_chapter_versions_content
                           CHECK (length(content) <= 100000),
    saved_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    saved_by   BIGINT      NOT NULL REFERENCES persons (id),
    PRIMARY KEY (chapter_id, version)
);

REVOKE ALL ON entity_documents, entity_document_chapters, entity_document_chapter_versions FROM PUBLIC;
-- Runtime role: a chapter is deleted for real, with its versions (cascade); the limits are checked by the service
GRANT SELECT, INSERT, UPDATE, DELETE ON entity_documents, entity_document_chapters,
    entity_document_chapter_versions TO oea_app;
