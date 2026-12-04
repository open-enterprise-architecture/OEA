-- Document collections of the metamodel (change us-070-document-collections D1, D3; US-070, REQ-067,
-- UC-09; docs/data-model.puml, business-objects/document-collection.md). Runs as oea_owner.

-- A documentation type: a name unique ignoring case, a description and the texts' base locale;
-- archived_at is null while the collection is active (archiving instead of deleting, D2, D7)
CREATE TABLE document_collections (
    id          UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    name        TEXT        NOT NULL CONSTRAINT document_collections_name
                            CHECK (name = btrim(name) AND length(name) BETWEEN 1 AND 200),
    description TEXT        NOT NULL DEFAULT '' CONSTRAINT document_collections_description
                            CHECK (length(description) <= 2000),
    base_locale TEXT        NOT NULL CONSTRAINT document_collections_base_locale
                            CHECK (base_locale IN ('de', 'en', 'fr', 'it')),
    archived_at TIMESTAMPTZ,
    archived_by BIGINT      REFERENCES persons (id),
    version     BIGINT      NOT NULL DEFAULT 1 CONSTRAINT document_collections_version CHECK (version >= 1),
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by  BIGINT      REFERENCES persons (id),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by  BIGINT      REFERENCES persons (id),
    CONSTRAINT document_collections_archive CHECK ((archived_at IS NULL) = (archived_by IS NULL))
);

CREATE UNIQUE INDEX document_collections_name_unique ON document_collections (lower(name));

-- The element metatypes a collection is offered for (their subtypes included); an empty assignment
-- means no type. A deleted metatype or collection removes its rows.
CREATE TABLE document_collection_metatypes (
    collection_id UUID NOT NULL REFERENCES document_collections (id) ON DELETE CASCADE,
    metatype_id   UUID NOT NULL REFERENCES metatypes (id) ON DELETE CASCADE,
    PRIMARY KEY (collection_id, metatype_id)
);

CREATE INDEX document_collection_metatypes_metatype ON document_collection_metatypes (metatype_id);

-- The chapter templates in order; the UUID lets labels and, in change us-071, written chapters name a template
CREATE TABLE document_chapter_templates (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    collection_id UUID NOT NULL REFERENCES document_collections (id) ON DELETE CASCADE,
    chapter_id    TEXT NOT NULL CONSTRAINT document_chapter_templates_chapter_id
                  CHECK (length(chapter_id) BETWEEN 1 AND 60 AND chapter_id ~ '^[a-z0-9]+(-[a-z0-9]+)*$'),
    title         TEXT NOT NULL CONSTRAINT document_chapter_templates_title CHECK (length(title) BETWEEN 1 AND 200),
    prompt        TEXT NOT NULL DEFAULT '' CONSTRAINT document_chapter_templates_prompt CHECK (length(prompt) <= 2000),
    position      INT  NOT NULL CONSTRAINT document_chapter_templates_position CHECK (position BETWEEN 0 AND 99),
    CONSTRAINT document_chapter_templates_chapter UNIQUE (collection_id, chapter_id),
    -- deferred, so that a reorder can be written in one transaction
    CONSTRAINT document_chapter_templates_position_unique UNIQUE (collection_id, position)
        DEFERRABLE INITIALLY DEFERRED
);

-- The texts of collections and templates in another locale are organization labels in i18n_entries
-- (D3): wider entity types and fields, and 2000 characters for descriptions and prompts
ALTER TABLE i18n_entries DROP CONSTRAINT i18n_entries_entity_type_check;
ALTER TABLE i18n_entries ADD CONSTRAINT i18n_entries_entity_type_check
    CHECK (entity_type IN ('metatype', 'property_category', 'property_def', 'enum_value', 'architecture_layer',
                           'document_collection', 'document_chapter'));
ALTER TABLE i18n_entries DROP CONSTRAINT i18n_entries_field_check;
ALTER TABLE i18n_entries ADD CONSTRAINT i18n_entries_field_check
    CHECK (field IN ('name', 'label', 'description', 'title', 'prompt'));
ALTER TABLE i18n_entries DROP CONSTRAINT i18n_entries_value_check;
ALTER TABLE i18n_entries ADD CONSTRAINT i18n_entries_value_check
    CHECK (length(value) BETWEEN 1 AND CASE WHEN field IN ('description', 'prompt') THEN 2000 ELSE 200 END);

REVOKE ALL ON document_collections, document_collection_metatypes, document_chapter_templates FROM PUBLIC;
-- Runtime role: collections are deleted for real; the limits are checked by the service
GRANT SELECT, INSERT, UPDATE, DELETE ON document_collections, document_collection_metatypes,
    document_chapter_templates TO oea_app;
