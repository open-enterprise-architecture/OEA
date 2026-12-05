# US-129: Create a DocumentItem with Name, Alias, and WYSIWYG Content

**ID**: US-129
**Story Points**: 5
**Status**: in-progress
**Sprint**: S19

## Story

As Michael – Solution Architect, I want to create chapters as DocumentItems in a DocumentCollection, each carrying a name, an optional alias, and WYSIWYG content, so that I can capture architecture documentation in a structured way directly in the EA tool.

## Reference

**Use Case**: [UC-09](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: Michael – Solution Architect (SH-04)
**Requirements**: [REQ-132](../req/REQ-132-document-item-structure.md)

## Acceptance Criteria

Realigned on 2026-12-05 to change `us-071-entity-documentation`: the chapter (formerly DocumentItem) has a `title` and a `position`, and lives in the document of an entity.

**AC1** (Create):

- When: Michael clicks "New chapter" in a document
- Then: new chapter appears with focus on the `title` field (or with the title of the template he chose); `content` empty; `position` automatically set to the end

**AC2** (Set alias):

- When: Michael sets an alias value that already exists in this document
- Then: inline error (409 naming `alias`); saving prevented

**AC3** (Chapter navigation):

- When: a document with multiple chapters is opened
- Then: navigation shows all `title` values by `position`; active chapter highlighted

**AC4** (WYSIWYG content):

- When: Michael opens a chapter and inserts Markdown, Mermaid, or Draw.io
- Then: contents are rendered correctly (REQ-068); Markdown, Mermaid and embedded OEA diagrams with change `us-071-entity-documentation`, Draw.io and PlantUML with change `us-078-plantuml-drawio`

## Implementation Notes

AC1 to AC3 and the Markdown and Mermaid part of AC4 are realized by the change `us-071-entity-documentation` (S19; REQ-132, REQ-068); Draw.io (AC4) follows with change `us-078-plantuml-drawio`.

## Definition of Done

- [ ] AC1–AC4 fulfilled
- [ ] Tests present
- [ ] Code review; linter green; entered in trace matrix
