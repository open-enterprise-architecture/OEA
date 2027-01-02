# US-069: Capture an entity in the catalog

## Why

Entities are created on a diagram or by an import, not where they are listed. Mandatory connections (US-189) can only be added by drawing them on a diagram or by an import, so an incomplete entity cannot be completed where it is shown.

## What Changes

- The plus icon at the top of a catalog opens a new row. Tab moves through the columns that can be filled. The mandatory information is marked; what has no column is filled in the properties panel, which shows the same new entity.
- Nothing is saved while mandatory information is missing. Entity and connections are then written together. Esc discards the row.
- Before saving, entities of the type with the same name are named.
- A missing mandatory connection of an existing entity is added in the properties panel, in the panel of the diagram too.
- **Changed contract:** `createEntity` is implemented, with the connections of the new entity; `searchEntities` finds the candidates of a mandatory connection and exact names; the details list the missing rules in `missingConnections`.

Not included: editing existing rows (US-190); capturing connections in a connection catalog; capturing in a solution.

## Capabilities

### New Capabilities

- `catalog/catalog-capture`: the new row with its panel

### Modified Capabilities

- `repository/entity-write`: creation of one entity with its connections
- `repository/mandatory-connections`: candidates, and adding a missing connection in the panel
- `diagram/diagram-entity-details`: the missing connection in the panel of the canvas

## Impact

- Contract: `createEntity`, `searchEntities`, `EntityDetails`, `DiagramEntityDetails`
- Backend: `app/entity`, `app/entitydetails`, `app/diagramview`, `api/entity`, `api/lineage`; no schema change
- Frontend: `features/catalog`, `features/entity`, `features/diagram`
- Documentation: US-069, REQ-066, UC-06, SCREENS.md, manual
