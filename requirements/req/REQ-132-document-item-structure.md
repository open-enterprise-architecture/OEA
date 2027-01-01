---
id: REQ-132
title: Chapter as the Atomic Unit of the Documentation of an Entity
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

# REQ-132: Chapter as the Atomic Unit of the Documentation of an Entity

## Statement

The system MUST provide the **chapter** (formerly `DocumentItem`) as the atomic unit of the documentation of an entity: a document per entity and collection (REQ-069) holds chapters. Realigned on 2026-12-05 to change `us-071-entity-documentation`. Every chapter MUST carry the following fields:

| Field | Mandatory | Description |
|---|---|---|
| `title` | required | Chapter title (replaces `name`); displayed in the chapter navigation; 1 to 200 characters |
| `alias` | optional | Short name for cross-references; unique within the document (case-insensitive, kebab-case); at most 60 characters |
| `content` | required | WYSIWYG content stored as Markdown (REQ-068); at most 100 000 characters (BR-07) |
| `position` | required | Order among sibling chapters (replaces `sortOrder`); from 0, ascending |

A document consists of an ordered tree of chapters, seeded from the templates of the collection and free afterwards: every chapter can be renamed, moved and deleted, and further chapters can be added. A document has at most **500 chapters**. A taken alias, an existing document and a read-only document are conflicts (409); a blank title, a limit or an invalid parent are 422.

## Rationale

The previous separation of `DocumentChapterDefinition` (template) and `DocumentationEntry` (instance) is hard for users to understand. The chapter combines structure and content in one unit and allows free creation and editing of chapters; the template only seeds the chapter and its guiding question.

## Acceptance Criteria

**AC1** (Create):

- When: a user creates a new chapter in a document ("New chapter")
- Then: the system creates a chapter with a `title` (mandatory; from the template when the chapter is created from one), an optional `alias`, empty `content` and the position at the end of its siblings (`createDocumentChapter`)

**AC2** (Title in navigation):

- When: a document is opened
- Then: the chapter tree shows the `title` of each chapter, ordered by `position`

**AC3** (Alias unique):

- When: a user sets an `alias` that is already assigned within the document
- Then: 409 naming `alias`; inline error; the chapter keeps its alias

**AC4** (Content WYSIWYG):

- When: a user opens a chapter
- Then: the WYSIWYG editor is available; Markdown and Mermaid blocks and embedded OEA diagrams are usable (REQ-068); PlantUML and Draw.io follow with change `us-078-plantuml-drawio`; entity mentions and cross-references with S20

**AC5** (Limits):

- When: a title of 200 characters, an alias of 60 characters, content of 100 000 characters or the 500th chapter is saved
- Then: it is saved, while 201 characters, 61 characters, 100 001 characters and a 501st chapter are rejected

## Dependencies

- **Prerequisites**: REQ-068 (WYSIWYG editor available), REQ-069 (documentation of an entity)
- **Consequences**: REQ-133 (nesting), REQ-134 (cross-references)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-05 | change us-071-entity-documentation | Realigned: a title instead of a name, at most 500 chapters, a position instead of `sortOrder`, conflicts as 409, the chapter in tables of its own seeded from the templates |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
