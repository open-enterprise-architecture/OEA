---
id: REQ-063
title: n-Connection canvas rendering (3-dot indicator + connection panel)
type: functional
priority: should
status: proposed
version: 0.5.0
created: 2026-06-26
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-08
  business_objects:
    - entity
    - viewpoint
  business_rules: []
  stakeholders:
    - SH-02
    - SH-03
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-010
    - ADR-007
    - ADR-054
supersedes: []
superseded_by: []
---

# REQ-063: n-Connection canvas rendering (3-dot indicator + connection panel)

## Statement

In the canvas editor of the client, the system MUST display, for each connection entity that is referenced as `sourceEntityId` in at least one further connection (n-connection), a **circular 3-dot indicator** (`•••`) on the connection line; double-clicking this indicator MUST open a **connection panel** that lists all n-connections of this connection and is filterable by connection type at the top edge.

## Rationale

A connection that is itself the source of further connections would be invisibly complex without a visual cue — the user would not notice that additional information hangs on a line. The 3-dot indicator signals: "This connection has more". The connection panel with type filters makes it possible to view different kinds of n-connections (carries-data, security-control, compliance-requirement) separately. Reference: Obsidian (graph view / backlink panel).

## Context

Affected by this REQ:

- **Client**: full canvas editor (Vue Flow, ADR-007); the 3-dot indicator and connection panel are implemented here
- **Web portal**: read-only; also shows the indicator (but no edit mode in the panel)

The indicator is precalculated server-side when a diagram is loaded: for each connection in the diagram, the system checks whether it occurs as `sourceEntityId` in an n-connection (`SELECT * FROM architecture_entities WHERE source_entity_id = ?`). The result flows into the diagram response as `hasNConnections: bool`.

## Type-Specific Fields

### 3-Dot Indicator

| Property | Value |
|---|---|
| Shape | Circle (radius ≈ 10px); subtle color (gray or the viewpoint's secondary color) |
| Content | `•••` (three dots); alternatively an icon |
| Position | Centered on the connection line; slightly offset if there are several indicators on one line |
| Visibility | Always visible when `hasNConnections=true`; does not disappear on zoom |
| Interaction | Single click: highlight indicator; double click: open connection panel |

### Connection Panel

| Element | Description |
|---|---|
| Header | Name of the connection (e.g., "ERP → DWH") + EntityType label |
| Filter bar | Horizontal chip bar at the top; one chip per existing n-connection type (e.g., `carries-data (2)`, `security-control (1)`); chip is a toggle (active/inactive); multiple selection possible |
| List | Below the filter: all n-connections of this type (filtered); per entry: ID, name, target entity (name + EntityType), properties (collapsed/expanded) |
| Empty state | "No connections of this type" when a filter is active and there are no hits |
| Edit | Button "Create new n-connection" (opens creation dialog; client app only); read-only in the web portal |

### Filter Behavior

- When opening the panel: all chips activated → all n-connection types visible
- Click on a single chip: only this type remains active (exclusive toggle); clicking again: back to "all active"
- Multiple chips can be active simultaneously (Shift-click or corresponding UX pattern TBD)

## Acceptance Criteria

**AC1** (Indicator appears):

- Given: DataFlow id=5 is the `sourceEntityId` of carries-data id=103
- When: Lukas opens a diagram that contains DataFlow id=5
- Then: The 3-dot circle indicator appears on the line of DataFlow id=5

**AC2** (No indicator without n-connection):

- Given: DataFlow id=7 is the sourceEntityId in no n-connection
- When: Diagram with DataFlow id=7 opened
- Then: No indicator on this line

**AC3** (Double click opens panel):

- When: Lukas double-clicks the 3-dot indicator on DataFlow id=5
- Then: Connection panel opens; header shows "ERP → DWH (data-flow)"; filter bar shows chip `carries-data (2)`

**AC4** (Filter chip switches view):

- Given: Panel with chips `carries-data (2)` and `security-control (1)` (both active)
- When: Lukas clicks `security-control`
- Then: Only `security-control` connections visible; `carries-data` entries hidden

**AC5** (Web portal read-only):

- When: CIO opens a diagram with an n-connection indicator in the web portal
- Then: Indicator visible; double click opens the panel read-only; "Create new n-connection" button is missing

**AC6** (Multiple indicators on one line):

- Given: DataFlow id=5 has 3 carries-data and 2 security-control connections
- When: Diagram loaded
- Then: A single indicator (not 5 separate ones); panel shows both types in the filter bar; total count visible (e.g., `•••  5`)

**AC7** (Add and remove):

- When: Lukas adds a connection of an allowed type to an allowed target
- Then: it exists with the drawn connection as its source, and the indicator shows one more; removing needs `entity:delete` and is restorable

**AC8** (Depth):

- Given: the drawn connection itself starts at a connection
- When: a further one is added to it
- Then: it is rejected with 422

**AC9** (Keyboard):

- Given: the indicator has the focus
- When: Enter or Space is pressed
- Then: the panel opens, and the line gets no bend point

## Verification Method

- [x] Method: manual (UI test in the client app)
- [x] Test setup: Diagram with DataFlow with and without n-connections; panel interaction
- [x] Pass criterion: AC1–AC6 green on manual verification; AC1/AC2 also via automated test (hasNConnections flag)
- [ ] Integrated in CI: AC1/AC2 automated; AC3–AC6 E2E test (Playwright)

## Dependencies

- **Prerequisites**: REQ-061 (carries-data connections must exist); ADR-007 (Vue Flow)
- **Downstream effects**: no direct ones

## Implementation Notes

- `hasNConnections` flag in the diagram load response (backend calculates on load)
- Vue Flow custom edge: when `hasNConnections=true`, a custom EdgeMarker (circle with `•••`) is rendered along with it
- Panel as Vue side panel / popover; loads n-connection data via `GET /api/v1/entities/{id}/n-connections`
- Filter state: local in the frontend (no server call when filtering)

## Implementation Notes (change `us-066-lineage-view`, 2026-11-28)

- The view carries `nConnectionCount` and `nConnections` (the count per connection type) on every edge, computed with one grouped query per view read; the earlier `hasNConnections` flag is replaced by the count.
- The indicator is a focusable circle with `•••` and the count, drawn at the same size at every zoom; a double click, Enter or Space opens the panel and adds no bend point. The panel lists the connections through `listEntityConnections` (`GET /entities/{id}/connections`), not through `GET /entities/{id}/n-connections`.
- Chips: while all are active a click keeps only that chip; otherwise a click toggles it, and turning off the last active chip makes all active again.
- "Create new n-connection" is "Add" in the panel: the connection types come from `getAllowedConnections` without a target, the targets from `searchDiagramReferenceTargets` with `part=n-connection`; the save creates the connection from `sourceEdgeConnectionId`, and "×" puts it into `removedConnections`.
- The properties of an entry are shown by "Show details" (the entity details modal, SCR-012) instead of expanded in the panel. The web portal follows with the change `us-187-portal-diagrams` (AC5): the panel reads `GET /portal/entities/{id}/connections` and has neither "Add" nor "×".

## Implementation

- ADR(s): [ADR-010](../../adrs/ADR-010-n-connection-data-lineage.md) (accepted), [ADR-007](../../adrs/ADR-007-canvas-library.md), [ADR-054](../../adrs/ADR-054-installable-web-app.md)
- Implemented by: changes `us-066-lineage-view` and `us-187-portal-diagrams` (AC5)
- Tests: AC5: `PortalDiagramPage.spec.ts`, story SCR-052
- Verification status: AC5 verified; the other criteria were not checked again with this change

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft; 3-dot indicator + panel with type filter; Obsidian as reference |
| 0.2.0 | 2026-11-28 | Change us-066-lineage-view | Implementation note: indicator, panel and n-connections in the save |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `diagram` added |
| 0.4.0 | 2027-01-01 | Lukas Mathis | ADR-054: no Electron client; texts name the client |
| 0.5.0 | 2027-01-02 | Change us-187-portal-diagrams | AC5: indicator and panel in the web portal (SCR-052) |
