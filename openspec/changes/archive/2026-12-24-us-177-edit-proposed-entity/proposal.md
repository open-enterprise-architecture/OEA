# Proposal

## Why

Change 3 of S24: an entity that a solution only proposes cannot be changed after it was captured (`updateSolutionDelta` answers 422 for a delta `new`), so a typing error means removing and capturing it again, which also loses its documents. US-174 (editing in the properties panel) needs this first.

## Traceability

| Artifact | Reference |
|---|---|
| Use Cases | [UC-25: Inspect, compare and correct the architecture in one main window](../../../../requirements/use-cases/UC-25-work-in-main-window.md), [UC-11: Define Architecture Plateau and Put It into Production](../../../../requirements/use-cases/UC-11-define-plateau-and-go-live.md) |
| User Story | [US-177: Change a Proposed Entity of a Solution](../../../../requirements/user-stories/US-177-change-proposed-entity.md) |
| Requirements | [REQ-217: Change a proposed entity](../../../../requirements/req/REQ-217-edit-proposed-entity.md), [REQ-212: History shows versions and the state](../../../../requirements/req/REQ-212-history-versions-and-state.md), [REQ-040: Capture the EntityDeltas](../../../../requirements/req/REQ-040-capture-entity-deltas.md), [REQ-162: Property write protection](../../../../requirements/req/REQ-162-property-write-protection-all-paths.md) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Contract (D1, D2):** `updateSolutionDelta` accepts a delta `new`; a delta names the person who captured it (`createdBy`), and a delta `new` names the last editor per field (`fieldEditors`).
- **Backend (D1 to D5):** the edit with the checks of a capture, the person per attribute, the audit with old and new values, and a lock of the solution for every capture, edit and removal of a delta against a go-live at the same moment.
- **Dialog (D6):** "Edit" for a proposed entity in the list "Changes" of a solution, with the merge of US-168 when two persons edit it.
- **History (D7):** the one entry names the proposer and the last editor.
- **Live views (D8):** properties panel, details modal and history of a proposed entity follow its changes.
- **Version 1 (D9):** an entity that was never changed shows its creation as an entry of the history, in the client and in the portal.

## Realigned Requirement Parts

REQ-098 AC3, US-098 AC3 and UC-14 (scenario of the entity never edited, precondition) describe the text "No changes since creation"; they are realigned to the entry (owner decision 2026-12-24).

The technical note "Database changes: none expected" of US-177 is wrong and is corrected: the application may not update name and description of a delta, and the person per attribute has no column (D3).

## Out of Scope

- Editing in the properties panel (US-174); this change only provides the parts for it
- The metatype of a proposed entity: another type is another entity, removed and captured again
- Presence and field markers for a proposed entity: a delta `new` joins no room (US-168, design D1); the merge and the notice do not need it

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `solution/solution-deltas`: edit of a delta `new`, its audit, its editors, the dialog and concurrent editing; delta writes and the go-live at the same moment; error index of the edit of `modified`
- `repository/entity-history`: the entry of a proposed entity names proposer and last editor; version 1 of an entity is an entry

## Impact

`api/openapi.yaml`, migration V77, `core/solution`, `app/solution`, `api/solution`; `features/solution` and `features/entity` of the client; manual (en, de), `docs/data-model.puml`, `business-objects/solution.md`, `docs/audit-event-catalog.md`. ADR-053 is set to `accepted` (owner decision 2026-12-24).
