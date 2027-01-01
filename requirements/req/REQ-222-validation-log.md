---
id: REQ-222
title: Log of data problems in the main window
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
    - solution
    - diagram
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/40-extensibility/15-schema-evolution.md
  adrs:
    - ADR-020
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-222: Log of data problems in the main window

## Statement

The client SHOULD list the data problems of the repository and of solutions in a log at the bottom of the main window, with severity, entity, type, property and message.

## Rationale

Problems show only at the field, shape or solution concerned; nobody sees what is open altogether.

## Context

Contents are missing mandatory and recommended values (REQ-149) and the open issues of solutions. The log collapses and changes its height like the side panels (REQ-208).

## Type-Specific Fields

### For type=functional

**Trigger**: the log is opened, filtered, or a problem arises or is solved

**Input**: filters: severity, type, "Only this view"

**Output / Behavior**: the matching rows with their number, in pages; a solved problem disappears without a reload

**Error cases**: a problem of an entity or property the reader may not read is neither listed nor counted

## Acceptance Criteria

**AC1** (List):

- Given: "SAP ERP" has no value for the mandatory "Owner"
- When: Kurt opens the log
- Then: a row names severity, "SAP ERP", its type, "Owner" and the message

**AC2** (Solved):

- Given: the row is shown
- When: somebody enters "Owner"
- Then: the row disappears without a reload

**AC3** (Nothing hidden):

- Given: Franz may not read "Cost"
- When: "Cost" is missing at "SAP ERP" and he opens the log
- Then: no row and no count refers to it

**AC4** (What is a problem):

- Then: missing mandatory values and open issues of solutions are errors, missing recommended values are warnings; also for entities proposed in an open solution; errors stand first

**AC5** (Filters):

- Then: the log is filtered by severity, type and "Only this view" (the diagram, solution, catalog or entity of the active tab); the number counts the matching rows

**AC6** (Limits):

- Then: pages have 1 to 200 rows; the log shows at most 1,000 rows and then asks to filter; collapsed it reads nothing

**AC7** (Portal):

- Then: a reader with only `portal:read` has no log

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-149, REQ-160, REQ-198, REQ-207
- **Downstream effects**: US-172; REQ-223

## Risks of Non-Fulfillment

- Incomplete data is found by chance, reports are wrong (high)

## Trade-offs

- The log needs its own query over the repository (REQ-226)

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-25 | fullstack-engineer | Implemented by change us-172-message-log: conformance findings are not listed (owner decision 2026-12-25); the log reads a list shared by all open logs |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
