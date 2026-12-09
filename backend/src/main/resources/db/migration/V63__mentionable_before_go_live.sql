-- Entity mentions (change us-073-entity-mentions D5; US-073, REQ-070; docs/data-model.puml,
-- business-objects/metamodel-configuration.md). Runs as oea_owner.

-- Whether the search for entity mentions in a solution document offers the proposed entities (deltas "new") of the
-- metatype before the go-live; off by default, not inherited, kept by a package re-import (owner decision 2026-12-07).
ALTER TABLE metatypes
    ADD COLUMN mentionable_before_go_live BOOLEAN NOT NULL DEFAULT false;
