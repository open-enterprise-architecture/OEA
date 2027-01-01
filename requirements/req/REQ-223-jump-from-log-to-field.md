---
id: REQ-223
title: Jump from the log to the entity and the field
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-26
  business_objects:
    - entity
    - diagram
    - solution
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/40-extensibility/15-schema-evolution.md
  adrs:
    - ADR-020
supersedes: []
superseded_by: []
---

# REQ-223: Jump from the log to the entity and the field

## Statement

A double click or Enter on a row of the log SHOULD lead to the entity concerned and set the cursor in the field concerned.

## Rationale

Finding the place of an error must not take longer than correcting it (owner request).

## Context

The work area opens the history of the entity as on every double click (REQ-210); the field is in the properties panel. In an open diagram that shows the entity, its shape is selected and moved into view instead.

## Type-Specific Fields

### For type=functional

**Trigger**: double click or Enter on a row

**Input**: the entity and property of the row

**Output / Behavior**: the entity is selected, the panel is expanded, and the cursor is in the field

**Error cases**: without write permission the field is shown and marked, not editable; an entity deleted meanwhile shows as not available

## Acceptance Criteria

**AC1** (Jump):

- Given: a row names the missing "Owner" of "SAP ERP"
- When: Kurt double-clicks it
- Then: the panel shows "SAP ERP" with the cursor in "Owner"

**AC2** (In a diagram):

- Given: the open diagram shows "SAP ERP"
- When: Kurt double-clicks the row
- Then: the diagram stays, the shape is selected and visible, and the cursor is in "Owner"

**AC3** (Keyboard):

- Given: a row has the focus
- When: Kurt presses Enter
- Then: the result is the same

**AC4** (Open issue of a solution):

- Given: the row names an open issue
- When: it is double-clicked
- Then: the solution opens with the dialog of its open issues and the cursor at this one; without permission it is shown in the list of the solution

**AC5** (Not in view):

- Given: no diagram in view shows the entity
- When: the row is double-clicked
- Then: the change history opens in a tab, and the properties panel expands

**AC6** (Unsaved inputs):

- When: the panel holds unsaved inputs
- Then: it asks first; with "Stay" nothing opens

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-210, REQ-215, REQ-222
- **Downstream effects**: US-172

## Risks of Non-Fulfillment

- The log is read but not worked off (medium)

## Trade-offs

- The jump expands a collapsed properties panel

## Notes

Owner decision of 2026-12-23. Exception (design D8 of us-172-message-log): an open issue of a solution has no field of the entity panel; its double click opens the solution with the dialog of its open issues and the cursor at this issue, or the solution page with the issue focused where the caller may not resolve it. A proposed entity (a delta `new`) opens its delta history.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-25 | fullstack-engineer | Exception for open issues recorded (D8 of us-172-message-log) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
