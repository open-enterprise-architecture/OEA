---
id: REQ-231
title: Delete and restore entities
type: functional
priority: must
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-06
    - UC-15
  business_objects:
    - entity
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-019
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-231: Delete and restore entities

## Statement

Holders of `entity:delete` MUST be able to delete an element with its children and all their connections after a preview that names what is deleted. Holders of `entity:restore` MUST be able to find deleted entities and connections and to restore them with everything their deletion took along.

## Rationale

A deletion must not leave children or connections without an end, and a mistake must be reversible without help from the operator.

## Context

Recorded afterwards from the specifications `repository/entity-delete` and `repository/deleted-entities` (ADR-019 with its amendments, owner decisions of 2026-11-20). Deleting from a diagram is REQ-146; restoring an earlier version of an active entity is REQ-101; the retention of deleted data is REQ-190.

## Type-Specific Fields

### For type=functional

**Trigger**: "Delete from repository", or "Restore" on the page "Deleted entities" (SCR-068)

**Input**: the entity with its current version (`If-Match`)

**Output / Behavior**:

- The preview names the number of children on all levels and of connections, and the active solutions with changes to them
- The entity, its children and their connections are deleted together; a connection is deleted alone
- A restore brings back exactly what this deletion took along, with unchanged versions; what cannot come back is named with its reason

**Error cases**: missing permission 403; an old version 412, a missing one 428; an entity that is already deleted 404, one that is not deleted 409 on restore; a structuring aid or an automatic composition connection 422; an open issue of a solution on any of them 409 `entity-blocked`

## Acceptance Criteria

**AC1** (Delete with children):

- Given: "ERP" has 3 children on two levels and 4 connections
- When: Kurt confirms the preview, which names these numbers
- Then: all 8 are deleted, each is audited, and none appears in catalogs, trees or diagrams

**AC2** (Nothing on conflict):

- When: a child has an open issue of a solution, a connection of the set needs `visibility-scope:assign`, or the version is no longer current
- Then: the deletion is rejected, and nothing is deleted

**AC3** (Find deleted entities):

- Given: Petra holds `entity:restore`
- When: she opens the page "Deleted entities"
- Then: the entries are listed with the newest deletion first, with person, time and the entity they were deleted with, filtered by type and by a name part of at most 255 characters; without the permission the page is not offered

**AC4** (Restore with everything):

- When: "ERP" is restored
- Then: it is active again with its children and connections in their versions; other deletions, also of the same moment, stay

**AC5** (Other end deleted):

- When: the other end of a connection was deleted too
- Then: the connection stays deleted and is named with the reason

**AC6** (Child alone):

- When: a child is restored while its parent stays deleted
- Then: it is placed at the top level, and the answer says so

**AC7** (Earlier version):

- When: an earlier version of a deleted entity is to be restored
- Then: this is rejected with 409; the entity has to be restored first

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of the operations; component and story tests of the pages
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-157 (permissions), REQ-174 (audit)
- **Downstream effects**: REQ-146, REQ-190

## Risks of Non-Fulfillment

- Lost data after a mistaken deletion, or connections without an end (high)

## Trade-offs

- Deleted rows stay in the database until a retention rule exists (REQ-190)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specifications of deletion and restore |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
