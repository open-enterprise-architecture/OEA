---
id: REQ-142
title: Implicit Composition Connection When Nesting Instantiated Components
type: functional
priority: should
status: realized
version: 0.4.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-13
  business_objects:
    - entity
  stakeholders:
    - SH-03
    - SH-04
  adrs:
    - ADR-021
supersedes: []
superseded_by: []
---

# REQ-142: Implicit Composition Connection When Nesting Instantiated Components

## Statement

When an instantiated ArchitectureEntity (`isStructuralGrouper=false`) is arranged as a child of another instantiated entity, the system MUST automatically create an ArchiMate composition connection (`autoCreated=true`, `source=parentEntityId`, `target=childEntityId`). This connection MUST be visible in the "Connections" category of the solution. On detaching, the `autoCreated=true` connection MUST be deleted automatically. Structuring aids (`isStructuralGrouper=true`) MUST NOT create an implicit connection.

## Rationale

The hierarchy of components has semantic meaning in ArchiMate: a parent-child relationship is a composition relationship. This information should not be lost when users arrange components in the explorer. The distinction between structuring aids (folders) and instances (real EA elements) prevents unwanted connections arising from pure navigation decisions.

## Type-Specific Fields

**Inputs**:

- Parent entity A: `isStructuralGrouper=false`, `isConnection=false`
- Child entity B: `isStructuralGrouper=false`, `isConnection=false`
- B.`parentEntityId` is set to A

**Processing**:

1. Check: both entities `isStructuralGrouper=false`? → create implicit connection
2. Check: at least one entity `isStructuralGrouper=true`? → no connection
3. Creation: new ArchitectureEntity of type `composition` with `autoCreated=true`, `source=A.id`, `target=B.id`
4. On detaching (setting B.`parentEntityId=null`): delete the autoCreated connection
5. A connection that a person created is never removed by detaching; the type of an existing connection cannot be changed
6. The connection type is the one marked as composition in the metamodel (ADR-021). Without one, or when it does not allow the two types, only the parent is stored, and the answer names the reason

**Output**:

- New connection visible under "Connections" and marked as `autoCreated` in the contract

## Acceptance Criteria

**AC1** — Implicit connection created:

- Given: entities A and B (`isStructuralGrouper=false`); B.parentEntityId is set to A
- When: the change is saved
- Then: a composition connection (autoCreated=true) between A and B exists in "Connections"

**AC2** — No connection for structuring aid:

- Given: structuring aid C (`isStructuralGrouper=true`) and entity D
- When: D.parentEntityId = C is set
- Then: no connection is created

**AC3** — Connection deleted on detaching:

- Given: AC1 state (autoCreated connection exists)
- When: B.parentEntityId is set to null
- Then: the autoCreated connection is removed automatically

**AC4** — Manually created connection survives:

- Given: a person created a composition connection from A to B, and B is a child of A
- When: B.parentEntityId is set to null
- Then: this connection is retained

**AC5** — Move to another parent:

- Given: the automatic connection from A to B
- When: B is placed under C
- Then: the connection from A is deleted and one from C to B is created

**AC6** — Not deletable alone:

- When: the automatic connection is to be deleted by itself
- Then: this is rejected with 422; detaching the child removes it

**AC7** (Composition type):

- When: an administrator marks a connection type as composition
- Then: at most one type of the instance can be marked, never an element type or a type of a solution extension (422); the TOGAF starter package brings "Composition"

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: unit tests for connection logic; Playwright for UI visibility
- [ ] Pass criterion: AC1–AC4 all green

## Dependencies

- **Prerequisites**: ADR-021; REQ-141; `entity` BO with `parentEntityId`, `isStructuralGrouper`, `autoCreated`

## Implementation

- Realized by OpenSpec change `us-135-component-hierarchy` (owner decision 2026-11-18): the connection is a connection entity of the connection metatype marked as composition (`isComposition`, at most one per instance; the starter package 1.3.0 brings "Composition"), not an entity of a type `composition`. Without a marked metatype, or for a pair it does not allow, only the hierarchy is stored and the response names the reason. Changing the connection by hand (step 5) waits for connection editing.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft; derived from ADR-021 |
| 0.2.0 | 2026-11-18 | fullstack-engineer | Implementation note and realignment (change `us-135-component-hierarchy`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added; a connection type cannot be changed (AC4) |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `metamodel` added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
