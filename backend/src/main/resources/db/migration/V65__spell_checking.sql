-- Spell checking (change us-082-spell-checking D1, D8; docs/data-model.puml, ADR-015, ADR-030).
-- Runs as oea_owner.

-- One row: the LanguageTool server URL and the internal hosts it may resolve to (REQ-080 AC6, REQ-178). The URL is not
-- preconfigured. The version serves optimistic locking, like diagram_rendering_settings (V57).
CREATE TABLE spell_checking_settings (
    id                 SMALLINT    PRIMARY KEY CHECK (id = 1),
    language_tool_url  TEXT        NULL CHECK (char_length(language_tool_url) BETWEEN 1 AND 2000),
    allowed_hosts      TEXT[]      NOT NULL DEFAULT '{}' CHECK (cardinality(allowed_hosts) <= 20),
    version            BIGINT      NOT NULL DEFAULT 1,
    updated_at         TIMESTAMPTZ NULL,
    updated_by         BIGINT      NULL REFERENCES persons (id)
);
INSERT INTO spell_checking_settings (id) VALUES (1);

REVOKE ALL ON spell_checking_settings FROM PUBLIC;
GRANT SELECT, UPDATE ON spell_checking_settings TO oea_app;

-- The spell checking preferences of a person (REQ-080 AC2 AC4 AC7); like ui_language they do not raise persons.version.
ALTER TABLE persons
    ADD COLUMN spell_check_enabled     BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN spell_check_style_hints BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN spell_check_language    TEXT    NULL
        CONSTRAINT persons_spell_check_language_check
        CHECK (spell_check_language IN ('en-US', 'en-GB', 'de-DE', 'de-AT', 'de-CH', 'fr', 'it'));
