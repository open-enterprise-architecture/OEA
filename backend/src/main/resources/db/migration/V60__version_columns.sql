-- Versions of the shared mutable resources for optimistic locking (change api-2-if-match-shared-resources D2;
-- ADR-052; docs/data-model.puml). Existing rows get version 1. Runs as oea_owner.

ALTER TABLE plateaus ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);
GRANT UPDATE (version) ON plateaus TO oea_app;

-- the values in entity_delta_property_values count as part of the delta
ALTER TABLE entity_deltas ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);
GRANT UPDATE (version) ON entity_deltas TO oea_app;

-- columns, joins, saved filters and saved views are parts of the JSONB config: one version per catalog
ALTER TABLE catalogs ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);

-- a folder: name, parent and position; an entry: folder and position
ALTER TABLE tree_nodes ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);
ALTER TABLE tree_node_items ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);

-- one version for each independent part of the administration of visibility
ALTER TABLE visibility_settings
    ADD COLUMN property_visibility_version INTEGER NOT NULL DEFAULT 1 CHECK (property_visibility_version >= 1),
    ADD COLUMN override_roles_version      INTEGER NOT NULL DEFAULT 1 CHECK (override_roles_version >= 1),
    ADD COLUMN person_metatype_version     INTEGER NOT NULL DEFAULT 1 CHECK (person_metatype_version >= 1),
    ADD COLUMN history_visibility_version  INTEGER NOT NULL DEFAULT 1 CHECK (history_visibility_version >= 1);

ALTER TABLE person_link_mapping ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);
ALTER TABLE auth_providers ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);
ALTER TABLE idp_group_mappings ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);
-- a login (last_login_at) does not raise it
ALTER TABLE person_identities ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);
ALTER TABLE persons ADD COLUMN version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1);

ALTER TABLE system_settings
    ADD COLUMN password_policy_version      INTEGER NOT NULL DEFAULT 1 CHECK (password_policy_version >= 1),
    ADD COLUMN second_factor_policy_version INTEGER NOT NULL DEFAULT 1 CHECK (second_factor_policy_version >= 1);

-- the labels of one language are rows of i18n_entries; this table holds their version
CREATE TABLE metamodel_label_versions (
    locale  TEXT    PRIMARY KEY CHECK (locale IN ('de', 'en', 'fr', 'it')),
    version INTEGER NOT NULL DEFAULT 1 CHECK (version >= 1)
);
INSERT INTO metamodel_label_versions (locale) VALUES ('de'), ('en'), ('fr'), ('it');

REVOKE ALL ON metamodel_label_versions FROM PUBLIC;
GRANT SELECT, UPDATE ON metamodel_label_versions TO oea_app;
