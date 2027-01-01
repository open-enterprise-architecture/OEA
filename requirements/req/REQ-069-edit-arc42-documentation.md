---
id: REQ-069
title: Edit and display the documentation of an entity
type: functional
priority: should
status: realized
version: 0.4.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-09
  business_objects:
    - document-collection
    - entity
  stakeholders:
    - SH-04
    - SH-03
    - SH-05
  concept: []
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-069: Edit and display the documentation of an entity

## Statement

For every entity whose metatype (or a base type) is assigned to at least one active document collection (REQ-067), the system MUST offer the documentation of the entity in the tab "Documentation" of the entity details. The documentation is stored in tables of its own, apart from the architecture entities (owner decisions 2026-11-29): a **document** per entity and collection holds free, nested **chapters** (REQ-132, REQ-133) that the templates of the collection only seed. Holders of `entity:write` MUST be able to start a document and to create, change, move, delete and restore the chapters (REQ-068 for the content); `entity:read` reads. The system MUST display a progress indicator (chapters with content against all chapters, for example "3 / 12 written").

## Rationale

Without the tab as an entry point, the solution architect lacks context: they would have to search for documentation as free-standing objects instead of seeing it in the context of the system. The tab makes the documentation a first-class feature in the entity details; a page of its own per entity and collection (SCR-069) edits it.

## Context

Realigned on 2026-12-05 to the contract of change `us-071-entity-documentation` (owner decisions 2026-11-29 and 2026-12-05): the earlier model of answer entities (`arc42-meta-object`) linked by an `arc42-describes` connection is replaced by the tables `entity_documents`, `entity_document_chapters` and `entity_document_chapter_versions`. The questions of the collections are the guiding questions of the chapters seeded from the templates.

## Type-Specific Fields

### Tab and Page

```text
[Overview] [Connections] [Diagrams] [Lineage] [Documentation] [History]
                                                ↑ only if a document exists or a collection is offered

Documentation
├── Arc42 Architecture   [3 / 12 written]  [Open]        ← the document, with its progress chip
└── Security Review      (8 chapters)      [Start]       ← offered; Start only with entity:write
```

"Open" leads to SCR-069 `/entities/{id}/documentation/{collectionId}`: the chapter tree on the left, the selected chapter with its guiding question, the editor, the state of saving and "Versions" on the right.

### API

All paths are under `/entities/{id}/documentation` (contract `api/openapi.yaml`, tag "Entity Documentation"):

- `listEntityDocuments` (`GET`): the documents with progress, `readOnly` and `readOnlyReason`, and the offered collections;
- `startEntityDocument` (`POST`): copies the templates as root chapters, titled in the locale of the author;
- `getEntityDocument` (`GET …/{collectionId}`): the document with its chapters as a flat list, the guiding questions and the templates still available;
- `createDocumentChapter`, `updateDocumentChapter`, `moveDocumentChapter`, `deleteDocumentChapter`, `getDocumentChapter` (`…/chapters`), `listDocumentChapterVersions`, `getDocumentChapterVersion` and `restoreDocumentChapter` (`…/chapters/{chapterId}/…`).

Writes need `If-Match` (the version of the chapter for a save and a restore, of the document for structure changes) and are audited (`documentation.*`, audit event catalog). The documentation of an archived collection, or of a collection that is no longer assigned to the type, stays readable and answers 409 to writes. A deleted entity's documentation answers 404 and comes back with the entity.

## Acceptance Criteria

**AC1** (Tab visible with collection assignment):

- Given: the metatype `application-component` has the collection "Arc42 Architecture" assigned
- When: Michael opens the CRM System entity
- Then: the tab "Documentation" lists "Arc42 Architecture" as offered; "Start" creates the document with the 12 templates as root chapters, all empty

**AC2** (Tab missing without a document or an offered collection):

- Given: the metatype `technology-component` has no collection and the entity no document
- When: a user opens a technology component entity
- Then: no tab "Documentation"; no error

**AC3** (Write a chapter):

- When: Michael opens a chapter, writes content
- Then: the text is saved continuously without a "Save" button (US-178; with the collaboration switched off by "Save"), the chapter counts as written, and the audit names person and chapter without the content

**AC4** (Edit a chapter):

- When: Michael opens a written chapter
- Then: the editor shows the current content; after saving, a version with the new content exists and the earlier one can be restored

**AC5** (Progress indicator):

- When: 3 of 12 chapters have content
- Then: the chip shows "3 / 12 written"; the open chapters are marked in the tree

**AC6** (Multiple collections):

- Given: the metatype has 2 collections
- When: the tab "Documentation" is opened
- Then: both are listed with their own progress, and each has a document of its own

**AC7** (Web portal read-only):

- *Realized by change `us-071-portal-entity-documentation`:* the tab "Documentation" of SCR-051 shows the documents and chapters to a reader with `portal:read` without any action. Without `entity:write`, SCR-069 renders the content without actions.

**AC8** (Delete a chapter):

- When: Michael deletes a chapter with 3 subchapters and confirms the warning naming 3
- Then: the chapter, its subchapters and their versions are deleted; a chapter seeded from a template is offered again in "New chapter"

**AC9** (One version per person):

- When: two persons write in a chapter for 5 minutes with pauses below 2 minutes
- Then: one version per person arises; it closes after the times of the system settings (2 and 15 minutes by default), when the person leaves, and before a restore or a go-live

**AC10** (Versions):

- When: the versions of a chapter are opened
- Then: they are listed newest first with person and time, a version of a go-live also with the solution; restoring one writes a new version with its text

**AC11** (Read-only collection):

- When: the collection is archived or no longer assigned to the type
- Then: the document stays readable and names the reason; every write is rejected

**AC12** (Removed template):

- When: a template is removed from the collection
- Then: chapters made from it keep title and text and lose only the guiding question

## Dependencies

- **Prerequisites**: REQ-067 (collections), REQ-068 (editor)
- **Downstream effects**: UC-06 catalog can list arc42-meta-object entities (documentation overview)

## Implementation Notes

- The tab appears once `listEntityDocuments` has answered with at least one document or offered collection; it is hidden for a connection and a deleted entity. In the state of a solution (change `us-071-solution-documentation`) it lists the documents in the state of the solution, also for a proposed entity, and "Open" opens SCR-069 marked "Solution: <name>" without "Start" (REQ-206).
- Read-only is computed on every read from the collection (`archived`, or `not-assigned`), never stored.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-05 | change us-071-entity-documentation | Realigned to documents, chapters and versions in tables of their own instead of answer entities and the `arc42-describes` connection; the paths of `/entities/{id}/documentation`; permissions `entity:read` and `entity:write` |
| 0.3.0 | 2026-12-05 | change us-071-solution-documentation | The tab "Documentation" in the state of a solution (REQ-206) |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `repository` added; continuous saving (US-178) taken over |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
