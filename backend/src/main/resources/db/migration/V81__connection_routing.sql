-- Course of a connection (change us-122-connection-routing; docs/data-model.puml, business-objects/diagram.md,
-- ADR-019, ADR-030). Runs as oea_owner.

-- The course of an edge. The default only fills the rows that exist; it is dropped again, so that every write names it.
ALTER TABLE diagram_edges ADD COLUMN routing TEXT NOT NULL DEFAULT 'straight'
    CONSTRAINT diagram_edges_routing_check CHECK (routing IN ('straight', 'curved', 'orthogonal'));
ALTER TABLE diagram_edges ALTER COLUMN routing DROP DEFAULT;

-- The course of new connections per viewpoint
ALTER TABLE viewpoints ADD COLUMN default_routing TEXT NOT NULL DEFAULT 'orthogonal'
    CONSTRAINT viewpoints_default_routing_check CHECK (default_routing IN ('straight', 'curved', 'orthogonal'));
