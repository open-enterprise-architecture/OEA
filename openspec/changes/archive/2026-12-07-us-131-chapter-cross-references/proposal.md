# Proposal

## Why

S20 change 1 ([sprint plan](../../../../docs/sprint-plan.md), owner decisions 2026-12-07). Authors of entity documentation refer to other chapters of the same document by typing their names. A renamed chapter leaves such a reference wrong, and a reader cannot jump to it. US-131 and REQ-134 ask for an ID-stable reference that is inserted with `{{`, always shows the current chapter name and navigates to the chapter.

## Traceability

| Artifact | Reference |
|---|---|
| User story | [US-131](../../../../requirements/user-stories/US-131-document-item-cross-reference.md) AC1 to AC4 |
| Requirement | [REQ-134](../../../../requirements/req/REQ-134-document-item-cross-reference.md) (realigned by this change) |
| Use case | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| Sprint | S20, change 1 of 7 |
| Screens | SCR-069 (entity documentation), SCR-070 (documentation conflicts) |

## What Changes

- **Reference syntax (D1):** a chapter reference is stored in the Markdown of a chapter as `{{Chapter name#chapter:<referenceId>}}` (`#`, not `|`, so that references work in table cells); the name in the source is only a fallback for readers of the raw text.
- **Editor (D2):** typing `{{` in a chapter opens a list of the chapters of the same document, searchable by name and alias, first entry preselected, at most 20; the selection inserts the reference. Inside a code block (Mermaid, PlantUML, plain) or inline code it inserts the plain chapter name.
- **Rendering (D3):** a reference shows the current name of the target chapter as a link that selects it on SCR-069 (`?chapter=<id>`); a reference to a deleted chapter, or to a chapter of another document, shows "[deleted chapter]" in red without a link. Rendering resolves names from the chapters already loaded with the document, in the read view, the editor, the preview and the versions panel.
- **Copies of a document (D4):** chapter IDs change on every copy into a solution, so a reference points to a **reference ID** that each copy keeps (the repository chapter's ID, or the ID of the chapter first created in a solution); the go-live gives a created chapter its reference ID as repository ID. No text is rewritten on copy, so conflict detection and the three-way merge (SCR-070) are unaffected.
- **REQ-134 realigned:** the storage format `#chapter:<id>` (the REQ named `|item:uuid`), "[deleted chapter]" without the ID, the code-block behavior, and no new search operation (the editor has the chapter list already).

## Capabilities

### New Capabilities

none

### Modified Capabilities

- `repository/documentation-rendering`: new requirement "Chapter cross-references".
- `solution/solution-documentation`: new requirement "Chapter references in solution copies".

## Impact

- Contract: the read-only `referenceId` on `SolutionDocumentChapterNode` and `SolutionDocumentChapter`; no new operation.
- Backend: migration V62 (`solution_document_chapters.reference_id`), the copies in `SolutionDocumentation`, the go-live in `SolutionDocumentMerge` (project and plateau mode).
- Frontend: the chapter editor (TipTap node and `{{` suggestion, direct dependency `@tiptap/suggestion` 3.35.0), the markdown-it rule and sanitizer in `shared/state/markdown.ts`, `MarkdownView`, `VersionsPanel`, `EntityDocumentationPage`; i18n texts (en, de); the SCR-069 story.
- Docs: manual *Documenting entities* (`manual/usage/entity-documentation.md`, `manual/de/usage/entity-documentation.md`); SCREENS.md (SCR-069); data model; REQ-134, US-131, US-070 and US-129 (status sync, D5).
