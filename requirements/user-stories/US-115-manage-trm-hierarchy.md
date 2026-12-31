# US-115: Create and Reorganize the TRM Category Hierarchy

**ID**: US-115
**Story Points**: 5
**Status**: done
**Sprint**: S21

## Story

As Kurt – Lead Enterprise Architect, I want to create, rename, delete, and reorganize TRM categories via drag & drop, so that I can adapt the TRM to my own organizational structure.

## Reference

**Use Case**: [UC-19](../use-cases/UC-19-configure-trm.md)
**Persona**: Kurt – Lead Enterprise Architect (SH-03)
**Requirements**: [REQ-115](../req/REQ-115-manage-trm-hierarchy.md)

## Acceptance Criteria

**AC1** (Automatic level):

- When: I create a subcategory under "Security Services"
- Then: the `level` field is automatically set to `parent.level + 1`

**AC2** (Delete with subcategories):

- When: I delete a category with 3 subcategories
- Then: a preview names the subcategories, connections and classified entities; the subcategories and connections are deleted with it and restored with it, the entities stay (owner decision 2026-12-14)

**AC3** (Drag & drop cycle protection):

- When: I drag a category via drag & drop under one of its own descendants
- Then: the drop is visually blocked; an API attempt responds with HTTP 422

**AC4** (At most five levels):

- When: I create or move a category below level 5
- Then: it is rejected with HTTP 422

## Definition of Done

- [x] AC1–AC4 fulfilled
- [x] Tests present
- [ ] Code review; linter green; entered in trace matrix
