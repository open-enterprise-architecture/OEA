-- Editing a proposed entity, a delta `new` (US-177, design D3 of us-177-edit-proposed-entity): the person who last
-- set the name and the description (the person of a value is `entity_delta_property_values.edited_by`, V76).
-- NULL: not known (rows from before this migration, which stay NULL) or the capturing person of an empty description.
ALTER TABLE entity_deltas
    ADD COLUMN name_edited_by        BIGINT REFERENCES persons (id),
    ADD COLUMN description_edited_by BIGINT REFERENCES persons (id);

-- The application may replace name and description of a delta and the persons at them. The metatype stays without a
-- grant: another type is another entity. `updated_at`, `updated_by`, `entity_id` and `version` are granted in V27,
-- V35 and V60.
GRANT UPDATE (name, description, name_edited_by, description_edited_by) ON entity_deltas TO oea_app;
