-- Settings of the diagram rendering (change us-078-plantuml-drawio D1; docs/data-model.puml, ADR-015, ADR-030).
-- Runs as oea_owner.

-- One row: the PlantUML server URL, the internal hosts it may resolve to, the Draw.io editor URL (REQ-178, REQ-078).
-- Neither URL is preconfigured (owner decision Q9). The version serves optimistic locking, like diagram_settings (V51).
CREATE TABLE diagram_rendering_settings (
    id                  SMALLINT    PRIMARY KEY CHECK (id = 1),
    plantuml_server_url TEXT        NULL CHECK (char_length(plantuml_server_url) BETWEEN 1 AND 2000),
    allowed_hosts       TEXT[]      NOT NULL DEFAULT '{}' CHECK (cardinality(allowed_hosts) <= 20),
    drawio_editor_url   TEXT        NULL CHECK (char_length(drawio_editor_url) BETWEEN 1 AND 2000),
    version             BIGINT      NOT NULL DEFAULT 1,
    updated_at          TIMESTAMPTZ NULL,
    updated_by          BIGINT      NULL REFERENCES persons (id)
);
INSERT INTO diagram_rendering_settings (id) VALUES (1);

REVOKE ALL ON diagram_rendering_settings FROM PUBLIC;
GRANT SELECT, UPDATE ON diagram_rendering_settings TO oea_app;
