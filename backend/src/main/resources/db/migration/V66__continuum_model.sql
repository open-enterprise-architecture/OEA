-- Continuum model (change us-107-continuum-building-blocks D2; REQ-107, REQ-108, ADR-002;
-- docs/data-model.puml and business-objects/architecture-building-block.md). Runs as oea_owner.

-- Which metatypes play ABB, SBB, refines, implements, instance-of and conforms-to, which
-- properties play the continuum level, the industry and the SBB governance status, and which enum
-- values mean the industry level and prohibited; one row like lineage_model (V54), a part is unset
-- (NULL) until set. A deleted metatype, property definition or enum value unsets its part.
CREATE TABLE continuum_model (
    id                          SMALLINT    PRIMARY KEY CHECK (id = 1),
    abb_metatype_id             UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    sbb_metatype_id             UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    refines_metatype_id         UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    implements_metatype_id      UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    instance_of_metatype_id     UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    conforms_to_metatype_id     UUID        NULL REFERENCES metatypes (id) ON DELETE SET NULL,
    continuum_level_property_id UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    industry_level_value_id     UUID        NULL REFERENCES property_enum_values (id) ON DELETE SET NULL,
    industry_property_id        UUID        NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    governance_status_property_id UUID      NULL REFERENCES property_definitions (id) ON DELETE SET NULL,
    prohibited_status_value_id  UUID        NULL REFERENCES property_enum_values (id) ON DELETE SET NULL,
    version                     INTEGER     NOT NULL DEFAULT 1,
    updated_at                  TIMESTAMPTZ NULL,
    updated_by                  BIGINT      NULL REFERENCES persons (id)
);
INSERT INTO continuum_model (id) VALUES (1);

REVOKE ALL ON continuum_model FROM PUBLIC;
GRANT SELECT, UPDATE ON continuum_model TO oea_app;
