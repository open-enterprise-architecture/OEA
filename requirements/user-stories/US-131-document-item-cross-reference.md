# US-131: Reference Chapters via {{ in the WYSIWYG Editor

**ID**: US-131
**Story Points**: 5
**Status**: done
**Sprint**: S20

## Story

As Michael – Solution Architect, I want to reference another chapter of the same DocumentCollection via `{{` in chapter content, so that readers can navigate directly to the referenced section and the reference stays correct automatically when I rename the target chapter.

## Reference

**Use Case**: [UC-09](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: Michael – Solution Architect (SH-04)
**Requirements**: [REQ-134](../req/REQ-134-document-item-cross-reference.md)
**Implementation**: OpenSpec change `us-131-chapter-cross-references` (S20); AC1 to AC4 verified by the integration tests `ChapterReferenceTests`, the specs of the editor, the read view and the page, and the stories of SCR-069

## Acceptance Criteria

**AC1** (Autocomplete trigger):

- When: Michael types `{{` in the free-text area
- Then: a list with up to 20 chapters of the current document opens; search by alias and title possible

**AC2** (Insertion and rendering):

- When: Michael selects an item from the dropdown
- Then: a link with the title of the target chapter appears in the text; the text stores `{{title#chapter:id}}`

**AC3** (Automatic update on rename):

- When: Michael renames the target chapter
- Then: all cross-references to this chapter automatically show the new name

**AC4** (Deleted target):

- When: the referenced chapter is deleted
- Then: reference shows `[deleted chapter]` in red font; no broken link

## Definition of Done

- [x] AC1–AC4 fulfilled
- [x] Tests present (incl. rename and deletion of the target)
- [ ] Code review; linter green; entered in trace matrix
