-- Documentation in plateau solutions (change us-071-plateau-documentation D1; US-159, REQ-206, UC-09;
-- docs/data-model.puml, business-objects/document-collection.md). Runs as oea_owner.

-- Where a solution document came from: the repository, a solution document of a predecessor plateau, or the templates
ALTER TABLE solution_documents ADD COLUMN source_kind TEXT;
UPDATE solution_documents SET source_kind = CASE WHEN base_document_id IS NOT NULL THEN 'repository' ELSE 'templates' END;
ALTER TABLE solution_documents ALTER COLUMN source_kind SET NOT NULL;
ALTER TABLE solution_documents ADD CONSTRAINT solution_documents_source_kind
    CHECK (source_kind IN ('repository', 'solution', 'templates'));
-- the solution document copied; null after it was discarded or deleted
ALTER TABLE solution_documents ADD COLUMN source_document_id UUID REFERENCES solution_documents (id) ON DELETE SET NULL;
ALTER TABLE solution_documents ADD CONSTRAINT solution_documents_source
    CHECK (source_document_id IS NULL OR source_kind = 'solution');
CREATE INDEX solution_documents_source ON solution_documents (source_document_id) WHERE source_document_id IS NOT NULL;

-- A document whose delta is removed stays, without a subject: it is orphaned. The name and metatype of the subject
-- are kept for display.
ALTER TABLE solution_documents DROP CONSTRAINT solution_documents_delta_id_fkey;
ALTER TABLE solution_documents ADD CONSTRAINT solution_documents_delta_id_fkey
    FOREIGN KEY (delta_id) REFERENCES entity_deltas (id) ON DELETE SET NULL;
ALTER TABLE solution_documents DROP CONSTRAINT solution_documents_subject;
ALTER TABLE solution_documents ADD CONSTRAINT solution_documents_subject
    CHECK (NOT (entity_id IS NOT NULL AND delta_id IS NOT NULL));
ALTER TABLE solution_documents ADD COLUMN subject_name TEXT CONSTRAINT solution_documents_subject_name
    CHECK (length(subject_name) BETWEEN 1 AND 255);
ALTER TABLE solution_documents ADD COLUMN subject_metatype_id UUID REFERENCES metatypes (id) ON DELETE SET NULL;
UPDATE solution_documents d SET subject_name = dl.name, subject_metatype_id = dl.metatype_id
    FROM entity_deltas dl WHERE dl.id = d.delta_id;

-- A chapter copied from a solution document: its source, the repository chapter it became at the go-live, and the
-- repository text the chain of copies started from (used when the source never goes live)
ALTER TABLE solution_document_chapters
    ADD COLUMN source_chapter_id UUID,
    ADD COLUMN live_chapter_id UUID,
    ADD COLUMN origin_title TEXT CONSTRAINT solution_document_chapters_origin_title
        CHECK (length(origin_title) BETWEEN 1 AND 200),
    ADD COLUMN origin_alias TEXT CONSTRAINT solution_document_chapters_origin_alias
        CHECK (length(origin_alias) BETWEEN 1 AND 60 AND origin_alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    ADD COLUMN origin_content TEXT CONSTRAINT solution_document_chapters_origin_content
        CHECK (length(origin_content) <= 100000),
    ADD CONSTRAINT solution_document_chapters_origin_shape CHECK (
        (origin_title IS NULL) = (origin_content IS NULL) AND (origin_title IS NULL OR source_chapter_id IS NOT NULL));
-- the base text of a chapter copied from a solution has no repository version
ALTER TABLE solution_document_chapters DROP CONSTRAINT solution_document_chapters_base_shape;
ALTER TABLE solution_document_chapters ADD CONSTRAINT solution_document_chapters_base_shape CHECK (
    (base_title IS NULL) = (base_content IS NULL) AND (base_version IS NULL OR base_title IS NOT NULL));
CREATE INDEX solution_document_chapters_source ON solution_document_chapters (source_chapter_id)
    WHERE source_chapter_id IS NOT NULL;

-- A removed chapter gets a key of its own and the text it had; a plateau solution compares by text
ALTER TABLE solution_document_removed_chapters DROP CONSTRAINT solution_document_removed_chapters_pkey;
ALTER TABLE solution_document_removed_chapters ADD COLUMN id UUID NOT NULL DEFAULT gen_random_uuid();
ALTER TABLE solution_document_removed_chapters ADD CONSTRAINT solution_document_removed_chapters_pkey PRIMARY KEY (id);
ALTER TABLE solution_document_removed_chapters ALTER COLUMN base_chapter_id DROP NOT NULL;
ALTER TABLE solution_document_removed_chapters ALTER COLUMN base_version DROP NOT NULL;
ALTER TABLE solution_document_removed_chapters
    ADD COLUMN source_chapter_id UUID,
    ADD COLUMN base_title TEXT CONSTRAINT solution_document_removed_chapters_base_title
        CHECK (length(base_title) BETWEEN 1 AND 200),
    ADD COLUMN base_alias TEXT CONSTRAINT solution_document_removed_chapters_base_alias
        CHECK (length(base_alias) BETWEEN 1 AND 60 AND base_alias ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    ADD COLUMN base_content TEXT CONSTRAINT solution_document_removed_chapters_base_content
        CHECK (length(base_content) <= 100000),
    -- a removal copied from the source's removed chapters; applied only when the source never went live
    ADD COLUMN inherited BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT solution_document_removed_chapters_origin CHECK (base_chapter_id IS NOT NULL OR source_chapter_id IS NOT NULL),
    ADD CONSTRAINT solution_document_removed_chapters_base_shape CHECK (
        (base_title IS NULL) = (base_content IS NULL) AND (base_version IS NOT NULL OR base_title IS NOT NULL));
CREATE UNIQUE INDEX solution_document_removed_chapters_base_unique
    ON solution_document_removed_chapters (document_id, base_chapter_id) WHERE base_chapter_id IS NOT NULL;
CREATE UNIQUE INDEX solution_document_removed_chapters_source_unique
    ON solution_document_removed_chapters (document_id, source_chapter_id) WHERE source_chapter_id IS NOT NULL;
