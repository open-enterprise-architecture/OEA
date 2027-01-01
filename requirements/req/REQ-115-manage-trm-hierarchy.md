---
id: REQ-115
title: Manage TRM Category Hierarchy
type: functional
priority: must
status: realized
version: 0.3.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-19
  business_objects:
    - trm-category
    - solution-building-block
    - entity
  stakeholders:
    - SH-03
supersedes: []
superseded_by: []
---

# REQ-115: Manage TRM Category Hierarchy

## Statement

The system MUST allow creating, renaming, and deleting TRM categories with `scope=organization`. On creation, the `level` field MUST be set automatically as `parent.level + 1`. Deleting a category MUST delete its subcategories and all their connections after a preview that names their numbers; a restore MUST bring them back (owner decision 2026-12-14). Deleting a category with assigned entities (`classifiedEntities` not empty) MUST produce a warning but not block. TRM categories with `scope=organization` MUST be reorganizable within the hierarchy via drag & drop (cycle protection: BR-01 from trm-category.md).

## Rationale

The TRM is a living taxonomy. Without CRUD and reorganization, an organization cannot adapt its TRM to its own structures, which endangers acceptance of the tool.

## Acceptance Criteria

**AC1** (Automatic level):

- When: a subcategory is created under "Security Services"
- Then: the `level` field is automatically set to `parent.level + 1`

**AC2** (Delete with subcategories):

- When: a category with 3 subcategories and 2 classified entities is deleted
- Then: the preview names the subcategories, the connections and the 2 entities; the 4 categories and their connections are deleted, the entities stay

**AC3** (Drag & drop cycle protection):

- When: a category is dragged via drag & drop under one of its own descendants
- Then: the drop is visually blocked; an API attempt responds with HTTP 422

**AC4** (Depth):

- When: a category is created or moved so that it or a descendant would be on level 5, and then on level 6
- Then: level 5 is accepted, level 6 is rejected with 422 `TRM_DEPTH_EXCEEDED`

**AC5** (Parent of another type):

- When: a category gets another element as parent, or another element a category, also by nesting in a diagram
- Then: the write is rejected with 422 `TRM_PARENT_INVALID`

**AC6** (Restore below level 5):

- When: a deleted category is restored whose former parent is now too deep
- Then: it is restored on the top level, and the restore says so

**AC7** (Permission):

- When: a person without `entity:write` opens the TRM
- Then: the tree is shown without add, edit, move and delete

**AC8** (Size of the tree):

- When: the TRM has 5000, and then 5001 categories
- Then: all are shown, and then 5000 with a note

## Dependencies

- **Prerequisites**: REQ-112 (import produces scope=imported categories as a basis)
- **Consequences**: REQ-116 (SBB governance assignment per category), REQ-117 (review date)

## Implementation Notes

- Hierarchy: adjacency list model with `parentId`; `level` as a computed field or denormalized
- Drag & drop: cycle check in the frontend (before drop) and backend (HTTP 422)
- Implemented by change `us-115-trm-categories`. A category is an entity; the hierarchy is the parent of the entity (at most 5 levels, `TRM_DEPTH_EXCEEDED`; the level is computed, not stored); a parent must be a category (`TRM_PARENT_INVALID`).
- Delete: deleting a category deletes its subcategories and their connections after the deletion preview names their number (owner decision 2026-12-14); a restore brings them back.
- Drag and drop: the frontend blocks a drop on itself, below a descendant, beyond level 5 and of an imported category before sending; the backend decides again (422).

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-14 | fullstack-engineer | Implementation notes of change us-115-trm-categories |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added; deletion with subcategories (AC2) realigned with the owner decision of 2026-12-14 |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
