---
id: REQ-214
title: Tabs side by side in the work area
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
    - diagram
    - catalog
    - dashboard
    - solution
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-020
    - ADR-053
supersedes: []
superseded_by: []
---

# REQ-214: Tabs side by side in the work area

## Statement

The client SHOULD let a person place tabs next to each other in the work area by hand and change the width of the areas.

## Rationale

Comparing two objects needs both in view, e.g. the diagram and the catalog it is checked against.

## Context

There are at most two areas (ADR-053). One of the areas is the active one; menus and the explorer open into it. The properties panel follows the last click in any area.

## Type-Specific Fields

### For type=functional

**Trigger**: a tab is dragged to the side, or "Move to the side" is chosen in its menu

**Input**: the tab

**Output / Behavior**: a second area with its own tabs; the border between the areas can be moved

**Error cases**: if the work area is too narrow for two areas, their tabs show in one area and nothing is lost

## Acceptance Criteria

**AC1** (Place):

- Given: two tabs are open
- When: Kurt drags one to the side
- Then: both are visible next to each other

**AC2** (Keyboard):

- Given: two tabs are open
- When: Kurt chooses "Move to the side" with the keyboard
- Then: the result is the same

**AC3** (Panel):

- Given: two areas are open
- When: Kurt clicks an entity in the one that is not active
- Then: the panel shows it, and this area becomes the active one

**AC4** (Width):

- Then: each side is at least 360 px wide; the border moves by mouse and keyboard; a side without tabs disappears

**AC5** (Not loaded again):

- When: a tab is moved to the other side
- Then: it keeps its state, inputs and visible part

**AC6** (Too narrow):

- When: the window becomes too narrow and then wide again
- Then: the tabs show in one area meanwhile and return to their sides

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-213
- **Downstream effects**: US-173

## Risks of Non-Fulfillment

- Comparisons are made by switching back and forth (medium)

## Trade-offs

- Two areas and two panels need a wide window

## Notes

Owner decision of 2026-12-23: tabs are placed side by side by hand, not automatically.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-24 | requirements-engineer | ADR-053: two areas at most |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
