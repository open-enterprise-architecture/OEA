---
id: REQ-062
title: Lineage graph API (traversable paths, upstream/downstream/impact)
type: functional
priority: should
status: realized
version: 0.4.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-08
  business_objects:
    - entity
  business_rules: []
  stakeholders:
    - SH-02
  concept:
    - concept/20-entities/06-core-entity-types.md
    - concept/30-dynamics/13-business-technology-linking.md
  adrs:
    - ADR-010
supersedes: []
superseded_by: []
---

# REQ-062: Lineage graph API (traversable paths, upstream/downstream/impact)

## Statement

The system MUST provide a dedicated lineage query (`queryLineage`, `POST /views/lineage/query`) that, for a given ArchitectureEntity ID, calculates all upstream and/or downstream connected entities by traversing the ArchitectureEntity graph via `carries-data` connections and adjacent `data-flow` connections; the traversal MUST detect cycles, MUST be limited in depth (1 to 100 hops, 50 by default) and return a complete path as a structured JSON graph.

## Rationale

A lineage diagram without a query API is merely a static visualization — not queryable by tooling, CI pipelines or compliance systems. The lineage API turns the modeled data flows into a genuine data foundation for impact analysis, compliance reports and change management.

## Context

The traversal follows this pattern:

1. Given: DataObject entity with id=X
2. Find all `carries-data` connections whose `targetEntityId=X`
3. For each found `carries-data` connection: `sourceEntityId` is a DataFlow
4. From the DataFlow: read `sourceEntityId` (source system) and `targetEntityId` (target system)
5. Recursively: continue searching from the target system (downstream) or backwards from the source system (upstream)

`direction=impact` returns the same traversal as `downstream`, but annotates each node with `impact: true` — useful for "which systems are affected if this data object changes?"

## Type-Specific Fields

### Query Parameters

| Parameter | Type | Optional | Default | Description |
|---|---|---|---|---|
| entityId | integer | required | | ID of the start entity (typically: data-object or system) |
| direction | enum | optional | `both` | `upstream` (sources), `downstream` (consumers), `both`, `impact` |
| maxDepth | integer | optional | 50 | Maximum traversal depth; minimum 1, maximum 100 |
| entityTypeFilter | string[] | optional | | List only nodes of these EntityType IDs in the result |

### Response Structure

```json
{
  "startEntity": { "id": 42, "name": "Customer master data", "entityTypeId": "data-object" },
  "direction": "both",
  "cycleDetected": false,
  "nodes": [
    { "id": 1, "name": "SAP ERP", "entityTypeId": "application-component" },
    { "id": 2, "name": "Data Warehouse", "entityTypeId": "application-component" },
    { "id": 14, "name": "BI Tool", "entityTypeId": "application-component" }
  ],
  "edges": [
    { "id": 5, "entityTypeId": "data-flow", "sourceEntityId": 1, "targetEntityId": 2,
      "viaCarriesData": 103 },
    { "id": 6, "entityTypeId": "data-flow", "sourceEntityId": 2, "targetEntityId": 14,
      "viaCarriesData": 104 }
  ],
  "path": [1, 2, 14]
}
```

**Error Cases**:

- `entityId` not found → HTTP 404
- `maxDepth` outside 1 to 100, or more than 50 metatypes in the filter → HTTP 400
- A connection as start → HTTP 422 naming `startEntityId`
- The part data object, data flow or carries-data of the lineage model is unset → HTTP 422 `LINEAGE_MODEL_INCOMPLETE` naming `lineageModel`
- No permission for the entity → HTTP 403

## Acceptance Criteria

**AC1** (Downstream end-to-end):

- Given: SAP ERP(1) →[data-flow:5, carries-data:103→DataObject:42]→ DWH(2) →[data-flow:6, carries-data:104→DataObject:42]→ BI Tool(14)
- When: `GET /api/v1/lineage?entityId=42&direction=downstream`
- Then: `nodes` contains id=1 (SAP ERP), id=2 (DWH), id=14 (BI Tool); `path=[1,2,14]`; `cycleDetected=false`

**AC2** (Upstream):

- Given: same configuration as AC1
- When: `GET /api/v1/lineage?entityId=42&direction=upstream`
- Then: `nodes` contains id=1 (SAP ERP); DWH only as an intermediate node; path backwards

**AC3** (Cycle detection):

- Given: Cycle A→B→C→A with DataObject 42 in all flows
- When: `GET /api/v1/lineage?entityId=42&direction=downstream`
- Then: `cycleDetected=true`; response contains the traversed subgraph; no timeout/endless loop

**AC4** (EntityType filter):

- When: `entityTypeFilter=application-component`
- Then: Response contains only nodes with `entityTypeId=application-component`; DataFlows appear only in `edges`

**AC5** (Empty result):

- Given: DataObject id=42 is not referenced by any DataFlow via carries-data
- When: Lineage query for id=42
- Then: `nodes=[]`, `edges=[]`, HTTP 200; no error

**AC6** (Lineage model):

- When: the metamodel administrator (`metamodel:write`) sets which element type plays the data object and which connection types play data flow, carries-data, data input and data output
- Then: the choice is stored for the instance and audited as `metamodel.lineage-model-updated`; a type of the wrong kind, a carries-data type that cannot start at the data flow or a data output that cannot reach the data object is rejected with 422 naming the part; deleting a type unsets its part

**AC7** (Lineage model in a package):

- Given: one part is set by the instance, the others are unset
- When: a package that names its own types for the parts is imported
- Then: only the unset parts are filled, listed in the import result and audited; a type of another package gives 422, and nothing is stored

**AC8** (Lineage from a system):

- Given: DWH → BI Tool carries "Customer Master" and "Invoice", CRM → BI Tool only "Invoice"
- When: the lineage of BI Tool is queried upstream for the data object "Customer Master"
- Then: DWH and its sources are nodes, CRM is not; `both` is the union of the two directions and never turns around at a node; an edge names at most 50 carried data objects and says when there are more

**AC9** (Limits):

- When: a walk reaches 5,000 and 5,001 nodes, or 10,000 and 10,001 edges
- Then: the first result is complete, the second is cut to the limit with `truncated=true`

**AC10** (Subtypes in the filter):

- When: the filter names "Application Component", and DWH belongs to a subtype of it
- Then: DWH is a node; the edges stay complete

**AC11** (Visibility):

- Given: a reader may not read "Transformation type"
- When: the lineage contains a data output association
- Then: the edge has no transformation type and says that it is restricted; a value read only through an override role is recorded as `property-override-access` with the channel `lineage` (REQ-128)

**AC12** (Start and result on the page):

- When: a person searches the start by a part of its name and opens the lineage
- Then: elements are offered, connections are not (names up to 255 characters, 1 to 200 hits per page); start, direction, depth, filter and data object are part of the URL; origin, sink, impact and cycle are marked by text and not by colour alone; more than 500 nodes are listed in a table; without a flow the page says "No lineage for this entity"

## Verification Method

- [x] Method: test (automated)
- [x] Pass criterion: AC1–AC5 green
- [ ] Integrated in CI: yes, as soon as implementation exists

## Dependencies

- **Prerequisites**: REQ-061 (carries-data connections must exist for a meaningful traversal)
- **Downstream effects**: REQ-063 (canvas uses the lineage API to set the 3-dot indicator)

## Implementation Notes

- Realized by the change `us-065-lineage-model-and-query`: `POST /views/lineage/query` (`queryLineage`) replaces the planned `GET /api/v1/lineage`. Request: `startEntityId`, `direction` (`upstream`, `downstream`, `both`, `impact`), `maxDepth` 1 to 100 (default 50), `metatypeIds` (at most 50, instead of `entityTypeFilter`), `dataObjectId`. The walk is breadth-first in the service layer with one statement per hop and a visited set; at most 5000 nodes and 10000 edges (`truncated`). The response lists `nodes` with `roles` and `depth`, `edges` with `carriedBy`, `paths`, `cycleDetected`. Tasks of data input and data output associations join as readers (downstream) and writers (upstream). The page SCR-023 follows in `us-066-lineage-view`.

- Change `us-066-lineage-view` (S18, 2026-11-28): the page SCR-023 "Data lineage" draws the result in layers from left to right (systems as boxes, tasks as rounded boxes, data flows named by their carried data objects, data associations dashed with the transformation type, origins, sinks and cycles marked in text) with the controls direction, depth 1 to 100, a filter of at most 50 types and the data object of a system start; at most 500 nodes are drawn and the others listed in a table. `searchEntities` (`GET /views/entities`) finds the start by name. The lineage opens from the details of an entity (the tab "Lineage") and from the canvas menu ("Show lineage"). "Open in diagram" and the CSV export are not part of the change.

- BFS algorithm (breadth-first search); visited set for cycle detection
- The carries-data connection is the key: the traversal follows `carries-data.source → dataFlow → dataFlow.target`
- No ORM joins over n levels; graph traversal in the service layer (not in SQL)
- Caching: no cache in v1.0 (live query); in case of performance problems, optionally a Redis cache with TTL
- The parts of the lineage model (AC6, AC7) are types of the instance: TOGAF 1.5.0 fills data object, data flow and carries-data, BPMN 1.2.0 fills data input and data output. Without the input or output part, the tasks are left out of the result; the other three parts are required (owner decisions 2026-11-28).

## Implementation

- ADR(s): [ADR-010](../../adrs/ADR-010-n-connection-data-lineage.md) (proposed)
- Implemented by: –
- Tests: –
- Verification status: not-verified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-11-28 | Change us-065-lineage-model-and-query | Implementation note: `queryLineage` |
| 0.3.0 | 2026-11-28 | Change us-066-lineage-view | Implementation note: the page SCR-023, `searchEntities` |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Statement aligned with `queryLineage`; error cases and AC6 to AC12 from the specifications `lineage/*`: lineage model, start at a system, limits, visibility, page |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
