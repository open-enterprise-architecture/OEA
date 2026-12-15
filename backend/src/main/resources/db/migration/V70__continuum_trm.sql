-- The TRM parts of the continuum model (change us-115-trm-categories D1; US-115, US-116, US-117;
-- docs/data-model.puml, business-objects/trm-category.md). Runs as oea_owner.

-- Seven more parts of the continuum model (V66, V68, V69): the element metatype of the TRM
-- category, the connection metatypes classified-in, preferred standard, accepted alternative and
-- deprecated option, the property of the evaluation criteria and the date property of the last
-- review. Nullable like the other parts; a deleted metatype or property definition unsets its part.
-- The table grants of oea_app on continuum_model cover the new columns.
ALTER TABLE continuum_model
    ADD COLUMN trm_category_metatype_id         UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN classified_in_metatype_id        UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN preferred_standard_metatype_id   UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN accepted_alternative_metatype_id UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN deprecated_option_metatype_id    UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN evaluation_criteria_property_id  UUID NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    ADD COLUMN last_reviewed_property_id        UUID NULL REFERENCES property_definitions (id) ON DELETE SET NULL;
