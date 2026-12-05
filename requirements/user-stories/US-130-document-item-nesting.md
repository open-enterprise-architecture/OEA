# US-130: Nest DocumentItems Hierarchically

**ID**: US-130
**Story Points**: 5
**Status**: done
**Sprint**: S19

## Story

As Michael – Solution Architect, I want to nest chapters within a DocumentCollection (e.g. "§5 Building Block View" → "§5.1 Whitebox Overall System"), so that I can structure complex documentation naturally without forcing everything into a flat list.

## Reference

**Use Case**: [UC-09](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: Michael – Solution Architect (SH-04)
**Requirements**: [REQ-133](../req/REQ-133-document-item-nesting.md)
**Implementation**: OpenSpec change `us-071-entity-documentation` (S19), API level and page SCR-069; AC1 to AC4 verified by the Cucumber feature `entity-documentation.feature`, the integration tests `EntityDocumentationTests` and the specs of the chapter tree

## Acceptance Criteria

**AC1** (Create subchapter):

- When: Michael selects "New subchapter" on a chapter
- Then: new chapter appears indented below it in the navigation

**AC2** (Drag & drop):

- When: Michael drags a chapter under another via drag & drop (or moves it with Alt+Arrow keys)
- Then: `parentId` and `position` are updated; structure immediately visible in navigation

**AC3** (Depth limit):

- When: Michael tries to create a subchapter at level 6
- Then: note "Maximum depth (5) reached"; action not possible (the root chapters are level 1)

**AC4** (Cascade delete warning):

- When: Michael deletes a chapter with subchapters
- Then: warning with the number of affected subchapters; confirmation required

## Definition of Done

- [x] AC1–AC4 fulfilled
- [x] Tests present (incl. cycle protection test)
- [ ] Code review; linter green; entered in trace matrix
