---
id: REQ-067
title: Configure Arc42ChapterCollection in the metamodel
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-04
    - UC-09
  business_objects:
    - arc42
    - metamodel-configuration
  stakeholders:
    - SH-07
    - SH-03
  concept:
    - concept/40-extensibility/14-extensibility.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-067: Configure Arc42ChapterCollection in the metamodel

## Statement

The system MUST enable the metamodel administrator to create, edit, archive and delete document collections (documentation types) in the metamodel. A collection consists of a `name`, a description, an ordered list of chapter templates (`chapterId`, title, guiding question) and the element metatypes it is offered for. The system MUST also ship an Arc42 template with the 12 classic Arc42 chapters, which can be imported as an editable copy.

## Rationale

Without configurable collections, Arc42 would be a rigid format that does not fit the respective context. An SME needs 5 questions, a corporate group 15. The collection level allows arbitrary configuration per instance — maximum degree of freedom in line with the OEA core principle.

## Acceptance Criteria

Realigned on 2026-11-29 to the contract of change `us-070-document-collections` (owner decisions 2026-11-29).

**AC1** (Create collection):

- When: Admin posts `{ name: "Arc42 SME", description: "", metatypeIds: [<application-component>], chapters: [...] }` (`createDocumentCollection`)
- Then: HTTP 201 with version 1; the collection is stored; it is offered for the entity type `application-component` and its subtypes (`listDocumentCollections?metatypeId=…`); the entity details show it in the tab "Documentation" with change `us-071-entity-documentation`

**AC2** (Add chapter template):

- When: Admin adds `{ chapterId: "context", title: "Context", prompt: "…" }` to a collection (`updateDocumentCollection`)
- Then: The chapter appears at its position (its index in `chapters`); a `chapterId` is kebab-case, 1–60 characters and unique in the collection (422 naming `chapters/{index}/chapterId` for a duplicate)

**AC3** (Import built-in Arc42 template):

- When: Admin clicks "Import standard Arc42" (`importDocumentCollectionTemplate`)
- Then: A collection "Arc42 Architecture" with the 12 chapters (titles and OEA's own guiding questions in English and German) is created as an editable copy, assigned to no entity type; a second import is named "Arc42 Architecture (2)"; the shipped template stays unchanged

**AC4** (Multiple assigned entity types):

- When: `metatypeIds: [<application-component>, <technology-component>]`
- Then: Both entity types, and their subtypes, are offered the collection; an empty assignment means the collection is offered for no entity type; a connection metatype is rejected with 422 naming `metatypeIds`

**AC5** (Delete or archive a collection):

- When: Admin deletes a collection that already has documentation
- Then: HTTP 422 naming `documentedEntityCount` with the number of documented entities; nothing changes; the collection can be archived instead (`archiveDocumentCollection`): it is then read-only, not offered for new documentation and listed only on request, and its existing documentation stays readable. A collection without documentation, active or archived, is deleted with its chapters, assignment and translations

**AC6** (Limits):

- Then: names of 1 to 200 characters, unique regardless of case; descriptions and guiding questions up to 2,000; chapter titles 1 to 200; at most 100 chapters per collection, 200 assigned types and 50 collections; anything beyond is rejected and stores nothing

**AC7** (Languages):

- Given: a collection was created in English
- When: its texts are saved in German
- Then: German readers see them, all others the English ones

**AC8** (Deleted entities count):

- Given: the only documented entity of a collection was deleted
- When: the collection is to be deleted
- Then: this is rejected, since the entity can be restored with its documentation

**AC9** (Permissions):

- Then: a holder of `entity:read` reads the collections; changing them needs `metamodel:write` and an unlocked metamodel

## Dependencies

- **Prerequisites**: REQ-036 (EntityTypeDefinition), REQ-033 (import — collections must come along with the MetamodelConfiguration import)
- **Downstream effects**: REQ-068 (WYSIWYG editor), REQ-069 (display and editing)

## Implementation Notes

- Realized by change `us-070-document-collections` (S19, 1/2): the tables `document_collections`, `document_collection_metatypes` and `document_chapter_templates` ([data model](../../docs/data-model.puml)), the nine operations `listDocumentCollections` to `importDocumentCollectionTemplate` and the section "Document collections" on SCR-030. The documentation of an entity follows with change `us-071-entity-documentation`.
- Collections are not part of the MetamodelConfiguration JSON and not of the package import and the metamodel export in this change (REQ-033, REQ-058 do not carry them yet).
- The built-in template is a resource of the backend (`document-templates/arc42.json`), not a record in the database; an import copies it. The guiding questions are OEA's own text; the chapter titles are the arc42 chapter names and arc42 (arc42.org) is named as the source, so ADR-043 stays unchanged.
- Texts per locale: a collection keeps its texts in the locale it was created in; a write in another locale stores labels (`i18n_entries`), a read with `locale` resolves them.
- The audit events are `metamodel.document-collection-created`, `-updated`, `-deleted`, `-archived` and `-unarchived`.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-11-29 | change us-070-document-collections | Statement and AC1 to AC5 realigned to the contract and the owner decisions of 2026-11-29 (own tables, UUID chapters, no type for an empty assignment, archive instead of delete); implementation notes |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `metamodel` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
