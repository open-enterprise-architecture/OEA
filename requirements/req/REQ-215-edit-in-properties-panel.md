---
id: REQ-215
title: Edit the selected entity in the properties panel
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-23
last_updated: 2027-01-01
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

**AC5** (One version per save):

- Given: several fields are changed
- When: "Save" is chosen
- Then: they are stored as one new version

**AC6** (Changed by others):

- Given: another person saved the same field
- When: Kurt saves
- Then: his value is kept, a notice shows the other one with "Take over" and "Keep mine", and a conflict not shown yet stops the save once

**AC7** (Never writable):

- Then: deleted entities, retiring entities, connections and proposals of another solution are read-only; imported ones except for the properties of the organization; in a completed solution everything

**AC8** (Diagram, catalog, dashboard):

- Given: a person who may change it
- When: name or description are changed in the panel
- Then: tab, page and explorer show the new name; a name that is taken is rejected at the field

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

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
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
