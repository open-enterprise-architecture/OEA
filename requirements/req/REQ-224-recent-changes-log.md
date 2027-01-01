---
id: REQ-224
title: Recent changes in the log
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-14
    - UC-26
  business_objects:
    - entity
    - entity-version
    - person
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-022
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-224: Recent changes in the log

## Statement

The log SHOULD list the latest changes of the entities a reader may read, with time, entity, change and person. A deletion and the restore of a deleted entity SHOULD be listed as rows of their own, with the number of dependent objects they took along.

## Rationale

Whoever corrects data wants to see what was changed last and by whom, without opening each history.

## Context

Uses the entity versions and, for deletions and restores, which write no version, the table `entity_lifecycle_events`; not the audit log, which only auditors read. Only the entity deleted or restored on its own has a row; what a cascade took along is counted. Deletions from before the table are listed, their restores are not.

## Type-Specific Fields

### For type=functional

**Trigger**: the tab "Recent changes" is opened, or an entity is changed

**Input**: the reader

**Output / Behavior**: the latest changes first, in pages; new ones appear without a reload

**Error cases**: a restricted field is named "Restricted", without values

## Acceptance Criteria

**AC1** (List):

- Given: Michael changed "SAP ERP"
- When: Kurt opens the tab
- Then: the first row shows time, "SAP ERP", the changed fields and Michael

**AC2** (Open):

- Given: a row is shown
- When: Kurt double-clicks it
- Then: the history of the entity opens

**AC3** (Deletion):

- Given: Michael deletes "ERP", which has 3 children and 4 connections
- When: Kurt opens the tab
- Then: one row says that Michael deleted "ERP", with 7 dependent objects, and the children and connections have no row of their own

**AC4** (Restore):

- Given: "ERP" is deleted
- When: Kurt restores it and opens the tab
- Then: a row says that Kurt restored "ERP", the row of the deletion stays, and a deletion that was rejected or rolled back has no row

**AC5** (Pages):

- Then: pages have 1 to 100 rows and continue after the last row shown, also when changes are made meanwhile

**AC6** (Deleted entity):

- When: an entity is deleted, restored and deleted again
- Then: three rows name this with their persons, and earlier rows of the entity stay

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-098 (history and its visibility), REQ-222
- **Downstream effects**: US-172

## Risks of Non-Fulfillment

- Changes of others are noticed late (low)

## Trade-offs

- Names of persons are visible to every reader of the history, as on the history page today

## Notes

Owner decision of 2026-12-23. Owner decision of 2026-12-25: deletions and restores of deleted entities are rows of their own.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-25 | fullstack-engineer | Deletions and restores of deleted entities as rows of their own (owner decision of 2026-12-25; AC3, AC4) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
