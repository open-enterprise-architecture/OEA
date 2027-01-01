---
id: REQ-218
title: Dashboards in the explorer
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-07
    - UC-13
    - UC-25
  business_objects:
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
supersedes: []
superseded_by: []
---

# REQ-218: Dashboards in the explorer

## Statement

The explorer SHOULD list the dashboards a person may see as a category of "Current state", with their number.

## Rationale

Dashboards are the only view that cannot be found in the explorer.

## Context

As for catalogs, the category contains shared dashboards and the personal ones of the reader.

## Type-Specific Fields

### For type=functional

**Trigger**: "Current state" is opened

**Input**: the reader

**Output / Behavior**: the category "Dashboards" with count and list by name, in pages; an empty category is greyed out

**Error cases**: without `entity:read` the explorer is not shown

## Acceptance Criteria

**AC1** (List):

- Given: Kurt sees 3 dashboards
- When: he opens the category
- Then: it shows the count 3 and lists them by name

**AC2** (Personal dashboards of others):

- Given: Michael has a personal dashboard
- When: Kurt opens the category
- Then: neither the count nor the list reveals it

**AC3** (Open):

- Given: a dashboard is listed
- When: Kurt clicks it
- Then: it opens in the work area, and the properties panel shows it

**AC4** (Changes of others):

- When: a dashboard the reader may see is created, renamed, shared or deleted by someone
- Then: the explorer shows it without a reload within 2 seconds (p95), keeps what is expanded, and waits while a dialog is open or an entry is dragged; a collapsed explorer reads once when it is shown

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-056 (dashboard visibility), REQ-139 (categories)
- **Downstream effects**: US-176; REQ-221

## Risks of Non-Fulfillment

- Dashboards are overlooked (low)

## Trade-offs

- One more category for every reader

## Notes

Owner decision of 2026-12-23.

## Implementation Notes

- Implemented by the OpenSpec change `us-176-dashboards-in-explorer`: the category "Dashboards" of "Current state" in the browser, with the count of the dashboards the caller sees

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-25 | Fullstack Engineer | Implementation note (us-176-dashboards-in-explorer) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | AC4 from the specification `navigation/solution-browser` (US-176 AC5) |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
