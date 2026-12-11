-- Origin marking of entities and connections (change us-108-sbb-governance-protection D4; REQ-111, ADR-002;
-- docs/data-model.puml). Runs as oea_owner.

-- An entity or connection is imported when it carries the package it came from: the package ID,
-- its version and its display name at the import. Only the content import (S21) sets the columns; no
-- operation of the API does, so an entity created by any write path is own. All three are set or
-- none. The existing grants of oea_app on entities cover the columns.
ALTER TABLE entities
    ADD COLUMN source_package_id      TEXT NULL,
    ADD COLUMN source_package_version TEXT NULL,
    ADD COLUMN source_package_name    TEXT NULL,
    ADD CONSTRAINT entities_source_package_all_or_none CHECK (
        (source_package_id IS NULL AND source_package_version IS NULL AND source_package_name IS NULL)
        OR (source_package_id IS NOT NULL AND source_package_version IS NOT NULL AND source_package_name IS NOT NULL)),
    ADD CONSTRAINT entities_source_package_id_format CHECK (source_package_id ~ '^[a-z0-9][a-z0-9-]{1,62}$'),
    ADD CONSTRAINT entities_source_package_version_length CHECK (char_length(source_package_version) BETWEEN 1 AND 32),
    ADD CONSTRAINT entities_source_package_name_length CHECK (char_length(source_package_name) BETWEEN 1 AND 200);
