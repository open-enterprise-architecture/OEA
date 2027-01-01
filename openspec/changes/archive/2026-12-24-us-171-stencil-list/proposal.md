# Proposal

## Why

Change 4 of S24, owner request of 2026-12-23. Today the element types are a row of buttons above the canvas, a drop creates a new entity at once and its name is typed in the shape. Nobody learns that the repository already holds "SAP ERP", so duplicates arise. The types move into a stencil list beside the canvas, and a pop-up asks for the name, offers existing entities and creates a new one only when none is chosen.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-10: Model business processes](../../../../requirements/use-cases/UC-10-model-business-processes.md) |
| User Story | [US-171: Drag Objects from a Stencil List onto the Diagram](../../../../requirements/user-stories/US-171-stencil-list.md) |
| Requirements | [REQ-144: Shape palette panel](../../../../requirements/req/REQ-144-shape-palette-panel.md), [REQ-145: Entity lookup after the drop](../../../../requirements/req/REQ-145-shape-drag-entity-lookup.md), [REQ-208: Side panels](../../../../requirements/req/REQ-208-side-panels-collapse-resize.md), [REQ-130: Accessibility](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Contract and backend (D1):** the entity search of a diagram can look for an exact name (`match=exact`); its latency of 300 ms with 10,000 entities (REQ-145 AC3) is measured.
- **Stencil list (D2, D3):** beside the canvas, with symbol and name per allowed type, search, collapse, width by mouse and keyboard, kept on the device. It replaces the row of buttons.
- **Pop-up (D4, D5):** a drop, a click or Enter on a stencil opens it; it offers up to 8 existing entities of the type and points out an entity of the same name before a new one is created.
- **Placing (D6, D7):** an existing entity lands at the place of the drop, also in a container; an entity already on the diagram can be shown or placed a second time.
- **Offline (D8):** new entities can be created; the pop-up says that the repository cannot be searched.
- **Documentation:** SCR-021, manual in English and German.
- **Other main specs (D9):** their "palette" is the stencil list; their behavior stays, none is modified.

## Capabilities

### New Capabilities

- `diagram/stencil-list`

### Modified Capabilities

- `diagram/diagram-canvas`

## Out of Scope

- "Add existing" (search across all allowed types), "Add connected" and "Insert lane" stay as they are.
- A unique name per type: two entities may share a name, as today.
- The log entry of an inserted shape (REQ-145): the message log is US-172.
- Database changes: none.
