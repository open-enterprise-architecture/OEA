# Proposal: US-079 Export and import of a single viewpoint

## Why

A viewpoint holds how an organization draws a kind of diagram: the allowed types, their notation elements and sizes, the course of the connections. Today it leaves an instance only within an export of the whole metamodel (US-078, US-033). US-079 lets an architect hand over exactly one viewpoint. It is the last story of sprint S26.

## Business context

- Use case: UC-12 A3 (export), A4 (import), E2 (missing types), E5
- User story: US-079
- Requirements: REQ-059, REQ-184
- Business objects: Viewpoint (BR-01, BR-02, BR-08, BR-10, BR-12)
- ADRs: ADR-002, ADR-013, ADR-032, ADR-033

Owner decisions:

- 2026-12-30: a viewpoint of a package can be imported from a file; it becomes an own, editable viewpoint of the organization. If its name is taken, another name is needed. This replaces AC5 of US-079 ("read-only on import").
- 2026-12-30: only single viewpoints are exported. The ZIP of all own viewpoints (REQ-059 AC6) is dropped; the metamodel export with "own content" carries all of them with the types they need.
- 2026-12-29 (US-033), valid here as well: overwriting takes the fields of the file and keeps what only the instance has.

## What Changes

- Export of one viewpoint, own or of a package, as YAML or JSON in the own format `oea-viewpoint-export`, with the names and packages of the types it uses
- Import of such a file with a preview: the types found in the instance, the missing ones, and a viewpoint of the same ID or name
- On a conflict the person overwrites the own viewpoint, imports under another name or cancels; a viewpoint of a package is never overwritten
- If a type is missing, nothing is imported and all missing types are named
- SCR-031: an export menu at each viewpoint and the button "Import viewpoint" for holders of `viewpoint:manage`

## Capabilities

### New Capabilities

- `metamodel/viewpoint-exchange`: export and import of a single viewpoint as a file

### Modified Capabilities

- `metamodel/viewpoints`: "Audit of viewpoints" leaves the import to the events of the new capability. The import creates only own viewpoints ("Origin of a viewpoint set only by the import" holds), and the other rules of `metamodel/viewpoints` apply to its result. The metamodel file import keeps its rules; only the message of its rejection of a viewpoint file changes.

## Out of scope

- Bulk export (owner decision above) and several viewpoints in one file
- Creating missing types from the file: the metamodel import (US-033) does this
- Diagrams of the viewpoint
- Reading a viewpoint file in the metamodel import and the reverse; each answers with a hint to the other

## Impact

- Contract: three operations and their schemas under `/admin/viewpoints`
- Backend: `app/metamodel`, `api/metamodel`, size limit of the two upload paths; no schema change
- Frontend: SCR-031
- Documentation: REQ-059, US-079, UC-12, viewpoint BO, audit event catalog, manual en/de
