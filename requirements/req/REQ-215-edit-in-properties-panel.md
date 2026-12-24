---
id: REQ-215
title: Edit the selected entity in the properties panel
type: functional
priority: should
status: proposed
version: 0.2.0
created: 2026-12-23
last_updated: 2026-12-24
author: requirements-engineer
references:
  use_cases:
    - UC-25
  business_objects:
    - entity
    - solution
    - diagram
    - catalog
    - dashboard
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-020
    - ADR-032
    - ADR-052
supersedes: []
superseded_by: []
---

# REQ-215: Edit the selected entity in the properties panel

## Statement

The properties panel SHOULD let persons with the permission change the selected object in every view, also next to its open change history. The checks of every other write path MUST apply.

## Rationale

An error is corrected where it is noticed; today a value outside a diagram is changed only through a solution or an import.

## Context

The panel sends only the changed fields with the version it read (`patchEntity`); the fields the caller may write follow from the role (`fields` of the details), so that no input is offered for a value that would be refused. In a solution the same form captures or edits the delta (US-177). For an entity of the repository the change is a new version, for an entity of a solution it is captured in the solution. An earlier version in the work area is never changed.

## Type-Specific Fields

### For type=functional

**Trigger**: a value is changed and saved in the panel

**Input**: the changed fields and the version read

**Output / Behavior**: the object is saved, and every open view shows the new state

**Error cases**: a rule violated: nothing is stored, and the message stands at the field; no permission: values are read-only; a concurrent change: other fields are merged, for the same field the last save wins with a notice

## Acceptance Criteria

**AC1** (Repository):

- Given: Kurt holds `entity:write`
- When: he changes "Owner" of "SAP ERP" in the panel and saves
- Then: "SAP ERP" has a new version, and an open history lists it

**AC2** (Solution):

- Given: "SAP ERP" is selected in the solution "CRM Migration"
- When: Michael changes "Status" and saves
- Then: the solution holds the change, and the repository entity is unchanged

**AC3** (No permission):

- Given: Franz holds only `entity:read`
- When: he selects "SAP ERP"
- Then: the panel has no input fields

**AC4** (Invalid):

- Given: "Owner" is mandatory
- When: Kurt clears it and saves
- Then: nothing is stored, and the message stands at "Owner"

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [ ] Integrated in CI: planned with the implementing change

## Dependencies

- **Prerequisites**: REQ-211, REQ-149 (mandatory values), REQ-162 (write protection), REQ-198 (concurrent edits)
- **Downstream effects**: US-174; REQ-217, REQ-223

## Risks of Non-Fulfillment

- Data errors stay because correcting them takes too long (high)

## Trade-offs

- A fast way to change the repository directly needs clear permissions and an audited version per save

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
