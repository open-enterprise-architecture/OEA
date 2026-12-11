-- The deprecated value of the continuum model (change us-118-abb-coverage D5; US-119 AC1; docs/data-model.puml,
-- business-objects/solution-building-block.md). Runs as oea_owner.

-- One more part of the continuum model (V66, V68): the enum value of the SBB governance status that means
-- deprecated, which the standards drift of the conformance analysis lists. Nullable like the other parts; a deleted
-- enum value unsets it. The table grants of oea_app on continuum_model cover the new column.
ALTER TABLE continuum_model
    ADD COLUMN deprecated_status_value_id UUID NULL REFERENCES property_enum_values (id) ON DELETE SET NULL;
