---
id: REQ-235
title: Create, list, change, delete and restore diagrams
type: functional
priority: must
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-10
  business_objects:
    - diagram
  business_rules:
    - BR-DG-07
  stakeholders:
    - SH-08
    - SH-04
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-032
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-235: Create, list, change, delete and restore diagrams

## Statement

The system MUST let holders of `entity:write` create, rename, describe and delete diagrams, each with one viewpoint, holders of `entity:read` list and read them, and holders of `entity:restore` restore deleted ones. Deleting a diagram MUST NOT change an entity.

## Rationale

A diagram is a view of the repository that several persons find and maintain, not a file.

## Context

Recorded afterwards from the specification `diagram/diagrams` (owner decisions of 2026-11-19), which referred to US-074 and UC-10 only.

## Type-Specific Fields

### For type=functional

**Trigger**: the page "Diagrams" (SCR-067), the explorer or the API

**Input**: name of 1 to 200 characters, description of at most 2,000, viewpoint

**Output / Behavior**: the diagrams by name with viewpoint, notation, version, creator and last change; an empty diagram on its page after the creation

**Error cases**: missing permission 403; unknown diagram 404; missing or stale version 428 or 412; taken name, unknown viewpoint or exceeded length 422 naming the field

## Acceptance Criteria

**AC1** (Create):

- When: Anna creates "Order to Cash" with a viewpoint
- Then: the empty diagram exists with version 1 and Anna as creator; service accounts with `entity:write` may create too, an account without a person may not

**AC2** (Unique name):

- Given: the diagram "Order to Cash" exists
- When: " order to cash " is created, or another one is renamed or restored to it
- Then: it is rejected as taken, and nothing changes

**AC3** (Limits):

- When: names of 1, 200 and 201 characters and descriptions of 2,000 and 2,001 are saved
- Then: 201 and 2,001 are rejected, the others accepted

**AC4** (List):

- When: diagrams are listed with page sizes of 1, 200, 0 and 201, or a part of the name
- Then: 1 and 200 are accepted, 0 and 201 rejected; the part is matched literally, regardless of case

**AC5** (Delete and restore):

- When: Anna deletes the diagram, and Kurt with `entity:restore` restores it
- Then: it is not listed and its name is free meanwhile; afterwards it is back with its place in the navigation tree, and no entity changed

**AC6** (Viewpoint deleted):

- When: the viewpoint of a diagram is deleted
- Then: the diagram is removed with it for good (owner decision 2026-11-19), audited with this cause

**AC7** (Audit):

- Then: creating, changing, deleting and restoring are audited with actor, name and viewpoint; a rejected write is not

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of the diagram operations; component tests of SCR-067
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-090 (viewpoints)
- **Downstream effects**: REQ-236 (canvas), REQ-204 (states)

## Risks of Non-Fulfillment

- Views are drawn outside the tool and go stale (high)

## Trade-offs

- A diagram has no permission of its own: who may read entities may read all diagrams

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specification `diagram/diagrams` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
