---
id: REQ-134
title: DocumentItem Cross-Reference via {{ in the WYSIWYG Editor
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

# REQ-134: DocumentItem Cross-Reference via {{ in the WYSIWYG Editor

## Statement

In the WYSIWYG editor of a chapter, the system MUST recognize typing `{{` as the trigger for a list of the chapters of the **same document**, searchable by `title` and `alias` (at most 20 entries, the first preselected). After selection, an ID-stable cross-reference is inserted.

**Storage format (free text):** `{{Chapter name#chapter:uuid}}`. The separator is `#`, not `|`, so that a reference works in a table cell. The name is the title at the time of the insertion (with `{`, `}`, `|` and line breaks replaced by a space), has 1 to 200 characters and is only a fallback for readers of the raw text. The `uuid` is the **reference ID** of the chapter: the ID of the repository chapter, kept by every copy of the chapter into a solution document (a chapter created in a solution gets its own ID, which the go-live keeps as repository ID where it is free).

**Rendering:** When rendering, the system resolves the current `title` of the referenced chapter via the reference ID and displays it as a link that selects the chapter. If the target chapter is renamed, the display updates automatically. If the target chapter is deleted, or belongs to another document, the reference shows `[deleted chapter]` in red text without a link.

**Scope:** Cross-references are limited to chapters of the same document (BR-15). Cross-document references are not supported.

**In code blocks** (Mermaid, PlantUML, Draw.io) and inline code: `{{` also opens the list; the plain `title` is stored without ID bracketing; no automatic resolution on renaming.

## Rationale

Without cross-references, authors have to type chapter names manually — renamings produce orphaned text references. The `{{` mechanism (analogous to `[[` for entities) ensures that chapter references remain consistent even when the documentation structure is reorganized.

## Acceptance Criteria

**AC1** (Autocomplete trigger):

- When: the user types `{{` in the free-text area
- Then: a list opens with up to 20 chapters of the current document; search via `alias` and `title`; first result preselected

**AC2** (Insert):

- When: the user selects a DocumentItem from the dropdown
- Then: `{{Chapter name#chapter:uuid}}` is inserted at the cursor position; the list closes

**AC3** (Rendering — existing name):

- When: a chapter with a cross-reference is rendered and the target exists
- Then: a link with the current `title` of the target chapter is displayed; clicking selects the target chapter (after asking when the open chapter has unsaved changes)

**AC4** (Rendering — renamed target):

- When: the target chapter is renamed
- Then: all cross-references to this chapter automatically show the new title (ID resolution); the text of the referencing chapter does not change

**AC5** (Rendering — deleted target):

- When: the target chapter is deleted, or the reference ID belongs to another document
- Then: the reference shows `[deleted chapter]` in red text; no navigation possible

**AC6** (Code block):

- When: the user types `{{` in a Mermaid or PlantUML block (or in inline code) and makes a selection
- Then: plain `title` text is stored (no `#chapter:uuid`); no link in the rendering

## Dependencies

- **Prerequisites**: REQ-132 (DocumentItem with `alias`), REQ-070 (entity mention mechanism as a template)
- **Consequences**: –

## Implementation Notes

- Implemented by change `us-131-chapter-cross-references` (S20): a TipTap node and the `{{` suggestion (`@tiptap/suggestion`) in the chapter editor, a markdown-it rule and a sanitizer rule in the read view
- No search operation: the editor lists the chapters of the open document, which the page has loaded
- The reference ID of a chapter of a solution document is `solution_document_chapters.reference_id` (contract `referenceId`)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-07 | change us-131-chapter-cross-references | Realigned to the implementation: format `{{name#chapter:uuid}}`, `[deleted chapter]` without ID, reference ID, inline code, no search operation |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
