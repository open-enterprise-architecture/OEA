-- Patterns, reference architectures and the blueprint of a plateau (change
-- us-109-patterns-reference-architectures D2, D7; REQ-109, REQ-110, ADR-002; docs/data-model.puml,
-- business-objects/architecture-pattern.md, reference-architecture.md and plateau.md). Runs as oea_owner.

-- Seven more parts of the continuum model (V66): the metatypes of the architecture pattern and of the
-- reference architecture, the connection metatypes composed-of and related-to, the property of the
-- problem of a pattern, the enum property of the architecture governance status and its approved value.
-- Nullable like the parts of V66; a deleted metatype, property definition or enum value unsets its part.
ALTER TABLE continuum_model
    ADD COLUMN pattern_metatype_id                       UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN reference_architecture_metatype_id        UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN composed_of_metatype_id                   UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN related_to_metatype_id                    UUID NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    ADD COLUMN problem_property_id                       UUID NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    ADD COLUMN architecture_governance_status_property_id UUID NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    ADD COLUMN approved_status_value_id                  UUID NULL REFERENCES property_enum_values (id) ON DELETE SET NULL;

-- The blueprint of a plateau: the reference architecture it links to. No check on the status of the plateau
-- or of the reference architecture (the service checks the approval at the write); a link to an entity that is
-- removed for good is cleared. The column grants of oea_app on plateaus (V37, V60) do not cover the new column.
ALTER TABLE plateaus
    ADD COLUMN blueprint_entity_id INTEGER NULL REFERENCES entities (id) ON DELETE SET NULL;
CREATE INDEX plateaus_blueprint_entity ON plateaus (blueprint_entity_id);
GRANT UPDATE (blueprint_entity_id) ON plateaus TO oea_app;
