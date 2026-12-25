-- Dashboards as entries of the navigation tree (change us-176-dashboards-in-explorer D3; US-176,
-- REQ-221, REQ-095; docs/data-model.puml, business-objects/tree-node.md). Runs as oea_owner.
-- The item type 'dashboard' references its target by reference_id like a catalog; the check
-- tree_node_items_reference of V40 already demands reference_id and no entity_id for it. The
-- reference stays soft (REQ-095): deleting a dashboard deletes the row of the dashboard only.
-- No data changes.
ALTER TABLE tree_node_items DROP CONSTRAINT tree_node_items_item_type_check;
ALTER TABLE tree_node_items ADD CONSTRAINT tree_node_items_item_type_check
    CHECK (item_type IN ('tree-node', 'entity', 'diagram', 'catalog', 'solution', 'dashboard'));
