---
id: REQ-141
title: Components Can Be Nested Hierarchically in the Browser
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
    - ADR-020
    - ADR-021
supersedes: []
superseded_by: []
---

# REQ-141: Components Can Be Nested Hierarchically in the Browser

## Statement

The system MUST make it possible to arrange ArchitectureEntity elements (`isConnection=false`) hierarchically beneath each other in the browser by assigning one element to another as the parent element (`parentEntityId`). The hierarchy MUST be displayed in the browser panel as a nested tree. Structuring aids (`isStructuralGrouper=true`) MAY also act as parent nodes, but do not create an implicit connection (→ REQ-142).

## Rationale

Real enterprise architectures are hierarchical: an "ERP system" contains modules such as "Finance module" and "Logistics module". Mapping this hierarchy in the model and making it directly visible in the navigator is a central added value compared to flat lists.

## Type-Specific Fields

**Inputs**:

- ArchitectureEntity with `parentEntityId` set or null
- `isStructuralGrouper: boolean`

**Processing**:

1. Under "Components" of a solution, the system shows all elements with `parentEntityId=null` as the first level
2. Elements with `parentEntityId` are indented as children of their parent element
3. Structuring aids (`isStructuralGrouper=true`) appear as nodes without an ArchiMate icon (folder icon instead)
4. Instantiated elements (`isStructuralGrouper=false`) appear with the ArchiMate type icon (small)
5. Maximum nesting depth: 10 levels
6. Cyclic parent-child references are forbidden (BR validation)

**Output**:

```text
▼ Components (6)
  ▼ [AC] SAP S/4HANA            ← instantiated
      [AC] Finance module        ← child, implicit composition (REQ-142)
      [AC] Logistics module      ← child, implicit composition
  ▼ [Folder] Backend systems     ← structuring aid, no icon, no connection
      [AC] Auth service
  [AC] Portal frontend
```

## Acceptance Criteria

**AC1** — Nesting displayed:

- Given: entity A has `parentEntityId = Entity B`
- When: the "Components" node is expanded
- Then: entity A appears indented under entity B

**AC2** — Structuring aids without ArchiMate icon:

- Given: entity C with `isStructuralGrouper=true`
- When: the browser is displayed
- Then: entity C appears with a folder icon, no ArchiMate icon

**AC3** — Flat elements at the top level:

- Given: entity D with `parentEntityId=null`
- When: "Components" is expanded
- Then: entity D appears at the first indentation level

**AC4** (Arrange):

- When: a holder of `entity:write` drags a component onto another one or onto "Components", or chooses "Move to…"
- Then: it gets this parent or none; a component cannot be placed under itself or a descendant, and readers without the permission are not offered the action

**AC5** (Parent deleted):

- When: a parent is deleted
- Then: the children of an element are deleted with it (REQ-231); the children of a structuring aid move to the root level

**AC6** (Limits of the hierarchy):

- When: a component is placed 10, and then 11 levels below the root, under itself, a descendant, a connection or a deleted element
- Then: the first is accepted, the others are rejected with 422, and nothing changes

**AC7** (Version and history):

- When: the parent of a component is changed
- Then: the component has a new version whose history names the field "Parent"; the parent has none, and a restore of a version does not change the parent

**AC8** (Structuring aid):

- When: a structuring aid is created with 255, with 256 characters or only blanks as name
- Then: the first is created, the others are rejected; it has no properties and no connections, and only `entity:write` with `entity:delete` deletes it

## Verification Method

- [ ] Method: test (automated) + demonstration
- [ ] Test setup: entities with and without parentEntityId; nested structuring aids
- [ ] Pass criterion: AC1–AC3 all green

## Dependencies

- **Prerequisites**: ADR-021 (implicit connection); `entity.md` attributes `parentEntityId` and `isStructuralGrouper`
- **Consequences**: REQ-142 (connection logic for instances)

## Implementation

- Realized by OpenSpec change `us-135-component-hierarchy`: the hierarchy is shown in "Components" of "Current state" in the browser (root level, children on expansion, structuring aids with a folder); the parent is a versioned system field of the child ("Parent"), changed by `setEntityParent`; at most 10 levels, no cycles (422 naming `parentEntityId`).

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-11-18 | fullstack-engineer | Implementation note and realignment (change `us-135-component-hierarchy`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | AC4 and AC5 from the specification `navigation/solution-browser` |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added; deletion of a parent corrected (ADR-019) |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
