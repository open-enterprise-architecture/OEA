---
id: REQ-040
title: Capture the EntityDeltas of a solution
type: functional
priority: must
status: realized
version: 0.7.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-05
  business_objects:
    - solution
  business_rules:
    - solution:BR-03
    - solution:BR-05
  stakeholders:
    - SH-04
  concept:
    - concept/20-entities/06-core-entity-types.md
    - concept/30-dynamics/11-temporal-model.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-040: Capture the EntityDeltas of a solution

## Statement

The system MUST allow anyone with `solution:write` to capture, edit, and remove EntityDeltas in any solution of the types `new`, `modified`, and `retiring` within a solution; solutions with status=`implemented` or `archived` MUST NOT be modifiable (BR-03; owner decision 2026-11-12). New entities (`deltaType=new`) MUST be creatable both via the **catalog** (form) and via the **diagram** (canvas); in the diagram, a suggestion list with existing components from the current IT landscape MUST be displayed when entering the name.

## Rationale

EntityDeltas are the core of the architecture vision: they describe precisely which entities arise, change, or go out of service through this initiative. Without this structured delta capture, the solution remains a free-text document without machine-readable scope delimitation – conflict detection, diff view, and later impact analyses would not be possible.

## Context

An `EntityDelta` is a value object (not a business object of its own) and part of the solution, stored in the tables `entity_deltas` and `entity_delta_property_values`. It references either an already existing entity from the IT landscape (`modified`, `retiring`) or describes a new entity that is created for the first time by this solution (`new`): a `new` delta carries the metatype, name, description and property values of the proposed entity itself, and its entity ID stays null until the go-live (S14) creates the entity (owner decision 2026-11-12). Exactly one delta is allowed per entity and solution (no simultaneous `new` + `retiring` for the same entity).

## Type-Specific Fields

### For type=functional

**Inputs**:

*deltaType=new – catalog path (form)*:

- EntityType (dropdown of available types per MetamodelConfiguration)
- Name (string, mandatory)
- Properties (per EntityType schema)

*deltaType=new – diagram path (canvas)*:

- Place the entity on the canvas (drag from palette or double-click)
- Name input directly on the canvas element; while typing: suggestion list with entities from the current IT landscape (REQ-039), filtered by the typed text (prefix and substring search); selecting from the list marks the entity as `deltaType=modified` or `retiring` instead of `new`
- EntityType selectable via context menu or palette

*deltaType=modified*:

- entityId (reference to an entity from the baseline, REQ-039)
- Changes of the name, the description and property values: the after value is entered; the before value is the catalog value the server records at capture (owner decision 2026-11-12)

*deltaType=retiring*:

- entityId (reference to an entity from the baseline, REQ-039)
- No further content required

**Processing**:

- BR-03: Solution.status in (`implemented`, `archived`) → reject all write access to deltas with 409 Conflict
- Uniqueness check: a solution may have at most one delta per entityId; on duplicate → validation error
- `modified`/`retiring` validate that the referenced entityId is present in the baseline (REQ-039)
- `new` needs no reference check against the baseline (entity does not exist yet)
- `new` is checked like the write of a new entity (metamodel, mandatory properties, property visibility); a second `new` delta with the same metatype and name (case-insensitive) is a duplicate
- Any number of deltas per solution; the delta list is paged (owner decision 2026-11-13)
- Persist the delta closely linked to the solution (`entity_deltas`, `entity_delta_property_values`)

**Outputs**:

- Updated delta list of the solution
- Trigger for updating the diff view (REQ-041) and checking for conflicts (REQ-042)

**Error Cases**:

- Solution status=`implemented` or `archived` → 409 Conflict: "This solution is completed and can no longer be changed"
- Duplicate delta for the same entityId → validation error: "A delta already exists for this entity in this solution"
- Unknown entityId for `modified`/`retiring` → validation error: "Entity not found in the current landscape"
- Missing permission → 403 Forbidden

## Acceptance Criteria

**AC1**:

- Given: Michael is working on a solution in status `draft`; entity `CRM-Legacy` (ApplicationComponent) is in the baseline
- When: he marks `CRM-Legacy` as `retiring`
- Then: `CRM-Legacy` appears in the solution's delta list as `deltaType=retiring`; the diff view (REQ-041) shows it as "out of service"

**AC2**:

- Given: same starting situation as AC1
- When: Michael creates a new entity `Salesforce` of type `ApplicationComponent` with `deltaType=new`
- Then: `Salesforce` appears in the delta list as `deltaType=new`; `Salesforce` is **not** yet in the baseline (it is newly added by this solution)

**AC3**:

- Given: entity `ERP-Core` (ApplicationComponent) is in the baseline
- When: Michael marks `ERP-Core` as `modified` and changes the property "Release" from `v4` to `v5`
- Then: the delta contains the change "Release" with before `v4` (recorded from the catalog) and after `v5`; the diff view shows the change

**AC4**:

- Given: the solution has status=`implemented` or `archived`
- When: Michael tries to add a new delta
- Then: 409 Conflict with message "This solution is completed and can no longer be changed"

**AC5**:

- Given: `CRM-Legacy` already has a `retiring` delta in this solution
- When: Michael tries to add `CRM-Legacy` again as `modified`
- Then: validation error "A delta already exists for CRM-Legacy in this solution"

**AC6**:

- Given: Michael enters, as a `modified` delta, an entityId that is not in the baseline
- When: he saves
- Then: validation error "Entity not found in the current landscape"

**AC7** (Checks as for a write):

- Given: a delta holds an invalid value or misses a mandatory value
- When: it is saved
- Then: it is rejected with 422 naming the fields, and nothing is stored; a delta without any change is rejected too

**AC8** (Restricted values):

- Given: the person may not write a property
- When: a delta changes it
- Then: the answer is 403; a value the reader may not read is redacted in list, difference and comparison

**AC9** (Blocked entity):

- Given: the entity has an open issue of a go-live
- When: a delta "modified" or "retiring" is captured
- Then: it is rejected with 409 naming the issues and their solution; deltas captured before stay editable

**AC10** (Edit and remove):

- When: a delta is edited
- Then: recorded before values stay, added fields take the current value; removing a delta changes no entity

**AC11** (Editors):

- Then: every delta names who captured it and who edited it last, and each changed field the person who set it

**AC12** (Audit):

- Then: capturing, editing and removing write `solution.delta-added`, `-updated` and `-removed` with old and new values of exactly the changed fields, restricted ones encrypted; a rejected request writes nothing

**AC13** (At the moment of the go-live):

- When: a delta is saved while the solution goes live
- Then: it either goes live with it or is rejected; it is never lost silently

**AC14** (Snapshots):

- When: a metamodel change was not applied to the solution (US-154)
- Then: the solution still accepts the removed property or value, other solutions do not

**AC15** (Without connection):

- Given: the server cannot be reached
- When: a person with `solution:write` saves, retires or removes
- Then: the change is kept encrypted on the device, at most 5,000 per person and solution, and transferred later (US-169)

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: create delta new/modified/retiring; BR-03 (implemented read-only); duplicate check; invalid entityId
- [x] Measurement tool: backend test suite
- [x] Pass criterion: AC1–AC6 green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-038 (the solution must exist, status=`draft`); REQ-039 (baseline as reference for `modified`/`retiring`); MetamodelConfiguration for the EntityType dropdown
- **Downstream effects**: REQ-041 (diff view) reads the deltas; REQ-042 (conflict warning) checks overlaps with other solutions

## Risks of Non-Fulfillment

- Risk 1: Without structured delta capture, the solution is only free text without machine-readable scope delimitation – automation (conflict detection, diff, later impact analyses) is not possible, severe

## Implementation Notes

- `POST`, `GET` and `DELETE /api/v1/solutions/{id}/deltas` (`createSolutionDelta`, `listSolutionDeltas`, `deleteSolutionDelta`); editing a delta is removal and capture again (realigned 2026-11-12); `listSolutionDeltas` is paged by cursor with the counts per type (realigned 2026-11-13)
- Stored as separate tables with FK (`entity_deltas`, `entity_delta_property_values`; design D1 of us-040-entity-deltas)
- `modified` (realigned 2026-11-12): the request carries the after values only (`name`, `description`, `properties`); the response carries `changes`, a list of changes with field, typed `before` and `after`; the before values are recorded by the server; `PUT /api/v1/solutions/{id}/deltas/{deltaId}` (`updateSolutionDelta`) edits a delta `modified`; `GET /api/v1/solutions/{id}/landscape/{entityId}` reads the current values for the form

## Implementation

- ADR(s): –
- Implemented by: OpenSpec change `us-040-entity-deltas`, commit 98664b3 (#244) (`new` through the catalog path, `retiring`, removal) and OpenSpec change `us-041-modified-delta`, commit da1420c (#247) (`modified` with recorded before values, editing) and OpenSpec change `us-043-diff-view`, commit 8aca0d0 (#250) (no limit of deltas, paged delta list); the diagram path follows with US-045
- Tests: –
- Verification status: not-verified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft from UC-05 |
| 0.2.0 | 2026-06-26 | requirements-engineer | Added two creation paths (catalog + diagram); specified diagram name completion with landscape suggestions |
| 0.3.0 | 2026-11-12 | Change us-040-entity-deltas | `new` and `retiring` implemented: any `solution:write` holder, `new` with property values, removal, `archived` locked as well, at most 1000 deltas (owner decisions 2026-11-12) |
| 0.4.0 | 2026-11-13 | Change us-041-modified-delta | `modified` implemented: before values recorded by the server, name, description and properties, editing in place; AC3 realigned to a property "Release" |
| 0.5.0 | 2026-11-13 | Change us-043-diff-view | No limit of deltas per solution; the delta list is paged by cursor with the counts per type (owner decision 2026-11-13) |
| 0.6.0 | 2026-12-25 | Change us-169-offline-solution-saving | Saving without a connection: a change of a solution is kept on the device when no answer arrives and merged on reconnect, per attribute (owner decisions 2026-12-23 and 2026-12-25, US-169) |
| 0.7.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `solution` added |
| 0.7.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
