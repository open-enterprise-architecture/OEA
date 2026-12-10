-- The setting "Entity search in Draw.io labels" (change us-077-drawio-entity-search D5; docs/data-model.puml, ADR-015).
-- Runs as oea_owner.

-- Off by default: the editor URL then stays as it was (offline=1, no plugin). The rule "only with a Draw.io editor URL"
-- is checked by the service and, as a last line of defence, here.
ALTER TABLE diagram_rendering_settings
    ADD COLUMN drawio_entity_search BOOLEAN NOT NULL DEFAULT FALSE,
    ADD CONSTRAINT diagram_rendering_entity_search_needs_editor
        CHECK (NOT drawio_entity_search OR drawio_editor_url IS NOT NULL);
