---
id: REQ-133
title: Nesting of Chapters (Hierarchical Chapter Structure)
type: functional
priority: must
status: realized
version: 0.2.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-09
  business_objects:
    - document-collection
  stakeholders:
    - SH-03
    - SH-04
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-133: Nesting of Chapters (Hierarchical Chapter Structure)

## Statement

The system MUST allow hierarchical nesting of chapters within a document (REQ-132). A chapter MAY reference a parent chapter of the same document via `parentId` (`parentId=null` = root chapter). Realigned on 2026-12-05 to change `us-071-entity-documentation`.

**Rules:**

- Maximum depth: **5 levels**, the root chapters being level 1 (the earlier "level 0 = root" is replaced); a move takes the deepest subchapter into account
- Cycles are forbidden (BR-11); the system MUST perform a cycle check on every move; the chapter itself or a descendant as the new parent, and a parent from another document, are rejected with 422 naming `parentId`
- `position` applies relative to sibling chapters with the same `parentId` (from 0); a position after the last sibling + 1 is rejected with 422 naming `position`
- Deleting a parent chapter: subchapters and their versions are **deleted along with it** (cascade delete) — with a warning naming their number before execution
- Moving: `parentId` and `position` of a chapter can be changed via drag & drop and via Alt+Arrow keys in the chapter navigation (`moveDocumentChapter`); concurrent structure changes are caught with `If-Match` of the document version

## Rationale

Without nesting, complex documentation (e.g. Arc42 §5 building block view with sub-views) can hardly be structured as a flat list. Hierarchical chapters enable a natural outline analogous to book chapters (§1 → §1.1 → §1.1.1).

## Acceptance Criteria

**AC1** (Create sub-item):

- When: the user selects "New subchapter" in the chapter navigation
- Then: a new chapter with the `parentId` of the selected chapter is created; it appears indented in the navigation

**AC2** (Depth limit):

- When: the user tries to create a sub-chapter at level 6
- Then: the action is refused with the note "Maximum depth (5) reached" (the button is disabled; the API answers 422 naming `parentId`)

**AC3** (Cycle protection):

- When: a chapter would be moved under itself or one of its subchapters
- Then: the move is refused with 422 naming `parentId`; the tree is unchanged

**AC4** (Cascade delete warning):

- When: the user deletes a chapter with subchapters
- Then: warning "This chapter has N sub-chapters that will also be deleted"; confirmation required

**AC5** (Drag & drop):

- When: the user moves a chapter in the chapter navigation via drag & drop
- Then: `parentId` and `position` are updated; the navigation shows the new structure immediately

## Dependencies

- **Prerequisites**: REQ-132 (chapter base structure)
- **Consequences**: –

## Implementation Notes

- Cycle check: iterative ancestor walk from the new parent to the root under the lock of the document row; if the own ID is found → cycle; O(depth) ≤ O(5) — not a graph problem; a composite foreign key keeps the parent in the same document
- Chapter navigation: tree component with drag & drop and Alt+Arrow keys; levels visually distinguishable by indentation

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-05 | change us-071-entity-documentation | Realigned: the depth counted from level 1, 409 and 422 as answers, the move through `moveDocumentChapter` with `If-Match`, Alt+Arrow keys |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
