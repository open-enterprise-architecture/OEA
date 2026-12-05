---
id: document-collection
title: DocumentCollection – Structured Documentation
version: 0.5.0
status: draft
created: 2026-06-26
last_updated: 2026-12-05
author: business-engineer
references:
  concept:
    - concept/40-extensibility/14-extensibility.md
  stakeholders:
    - SH-03
    - SH-04
  use_cases:
    - UC-04
    - UC-09
---

# DocumentCollection – Structured Documentation

## Purpose

OEA makes it possible to maintain structured text documentation directly on entities — linked to the EA model, not in a separate tool. The concept is fully generic: operators define their own documentation types (e.g. Arc42 architecture, third-party management, license register) as a `DocumentCollectionDefinition` with arbitrary chapters.

An entity can be assigned to multiple documentation types (1 entity → n DocumentCollections). **Owner decisions of 2026-11-29 (change `us-070-document-collections`):** the documentation is stored in tables of its own, apart from the architecture entities. Collections and chapters are not entities: they have their own history and audit and do not appear in catalogs or the lineage. The `DocumentationEntry` entity type and the `documents` connection described below are therefore superseded; change `us-071-entity-documentation` models the documentation of an entity as the documents, chapters and chapter versions below (V56).

**Two-level model:**

1. **Definition level** (metamodel): Which documentation types exist? Which chapters do they have? (`DocumentCollectionDefinition` in MetamodelConfiguration)
2. **Instance level**: What was documented for this entity? (a document per entity and collection with its chapters in tables of their own, see "Entity document" below)

## Core Concepts

### Entity document, chapter and chapter version (instance level)

**Owner decisions of 2026-11-29 and 2026-12-05 (change `us-071-entity-documentation`):** the documentation of an entity is stored in the tables `entity_documents`, `entity_document_chapters` and `entity_document_chapter_versions` ([data model](../docs/data-model.puml), V56), apart from the architecture entities. The templates of a collection only seed the documentation: every chapter is free to be renamed, moved and deleted, and further chapters and subchapters can be added. Whoever may write the entity (`entity:write`) may write its documentation; `entity:read` reads it.

**Entity document** (`entity_documents`): the documentation of one entity in one collection; unique per entity and collection. An entity can be documented in every active collection assigned to its metatype or to one of its base types. Starting a document copies the templates as root chapters, titled in the locale of the author. The document has a `version` that grows with every change of its structure (create, move, delete of a chapter). **Read-only** is computed on every read, never stored: the documentation of an archived collection (`archived`), or of a collection that is no longer assigned to the entity's metatype or a base type (`not-assigned`), stays readable and rejects every write with 409; `archived` wins when both apply. A deleted entity keeps its documentation, which answers 404 until the entity is restored. There is no deletion of a whole document.

**Chapter** (`entity_document_chapters`, the former `DocumentItem`):

| Attribute | Type | Optional | Default | Description |
|---|---|---|---|---|
| id | UUID | required | | generated |
| documentId | UUID | required | | the document; the parent lies in the same document |
| parentId | UUID | optional | null | the parent chapter; `null` = root chapter |
| templateId | UUID | optional | null | the template the chapter was seeded from; becomes `null` when the template is removed, and the chapter stays as an ordinary one with its last title and content |
| title | string | required | | 1–200 characters; replaces `name` |
| alias | string | optional | null | kebab-case, 1–60 characters, unique in the document ignoring case; for cross-references (S20) |
| content | markdown | required | `""` | at most 100 000 characters; a chapter with a character that is not whitespace counts as written |
| position | integer | required | | 0–499, among the siblings (a parent and the root each number their children from 0); replaces `sortOrder` |
| version | integer | read-only | 1 | `ETag` and `If-Match` of a save and a restore |
| updatedAt / updatedBy | datetime / reference | required | | last write |

**Nesting:** the chapters form a tree within a document of at most **500 chapters**. The depth is limited to **5 levels**, the root counting as level 1 (the earlier "level 0 = root" is replaced). Moves are checked for cycles and for the depth of the deepest subchapter. Deleting a chapter deletes its subchapters and all their versions; the confirmation names the number of subchapters. **Guiding question:** a chapter seeded from a template shows the template's prompt in the reader's locale, resolved on every read, as long as the template exists.

**Chapter version** (`entity_document_chapter_versions`): every state of a chapter's title, alias and content with the time and the author, written at creation (version 1), on every save that changes one of them and on every restore; a save that changes nothing writes none. A move writes none, because a version holds the text and not the position. Versions are immutable (`PUT` and `DELETE` on a version answer 405), keep their author even when the account is deactivated and have no retention limit. A restore writes a new version with the old title, alias and content and gives 409 when the alias is now taken.

**Progress:** the chapters with content against all chapters of a document, for example "3 / 12 written".

**Subtypes and the connection `documents`:** the earlier model of documentation entries (`DocumentationEntry`, the connection type `documents`, subtypes with `extends: documentation-entry`) is superseded and not implemented.

### DocumentCollectionDefinition (metamodel object)

A `DocumentCollectionDefinition` is an operator-defined documentation type with an ordered list of chapter templates. It is stored in the tables `document_collections`, `document_collection_metatypes` and `document_chapter_templates` ([data model](../docs/data-model.puml), V55) and assigned to element metatypes (entity types). Implemented by change `us-070-document-collections` (REQ-067, US-070).

| Attribute | Type | Optional | Default | Description |
|---|---|---|---|---|
| id | UUID | required | | generated; replaces the kebab-case ID |
| name | string | required | | 1–200 characters, unique ignoring case (of the base texts); e.g. "Arc42 Architecture" |
| description | string | optional | `""` | up to 2000 characters |
| baseLocale | enum | required | | `de`, `en`, `fr` or `it`: the locale of the stored texts; a write in another locale stores labels in `i18n_entries` and leaves the base texts |
| metatypeIds | UUID[] | required | [] | the element metatypes of the instance the collection is offered for (up to 200, subtypes included); **empty = offered for no type** (the earlier "all types" is replaced, so that an imported template does not appear on every entity at once) |
| chapters | DocumentChapterDefinition[] | required | [] | ordered, up to 100 |
| archived / archivedAt | boolean / datetime | required | false | an archived collection is read-only, not offered for a type and listed on request; existing documentation stays readable |
| documentedEntityCount | integer | read-only | 0 | the number of entities with documentation of the collection; a collection with documentation cannot be deleted, only archived |
| version | integer | read-only | 1 | `ETag` and `If-Match` of the writes |

At most 50 collections exist per instance, archived ones included.

### DocumentChapterDefinition (sub-object of DocumentCollectionDefinition)

| Attribute | Type | Optional | Default | Description |
|---|---|---|---|---|
| id | UUID | required | | generated; stays while the `chapterId` stays, so that written chapters and labels can name the template |
| chapterId | string | required | | kebab-case (`^[a-z0-9]+(-[a-z0-9]+)*$`), 1–60 characters, unique in the collection |
| title | string | required | | 1–200 characters |
| prompt | string | optional | `""` | the guiding question shown as a hint, up to 2000 characters |
| position | integer | required | | the index in the ordered list (replaces `sortOrder`) |

Chapter templates are flat; chapters nest only in the documentation of an entity (change `us-071-entity-documentation`, V56). The collection delete counts the documented entities from the documents (deleted entities included), so a collection with documentation can no longer be deleted. The attribute `entryEntityTypeId` (subtypes of the documentation entry with their own properties) is not part of change `us-070-document-collections`.

## Predefined Documentation Types (Templates)

OEA ships predefined `DocumentCollectionDefinitions` as an optional template set. Operators can adopt, adapt, or ignore them:

### Template: Arc42 Architecture Documentation (`arc42`)

Shipped as the resource `document-templates/arc42.json`; "Import standard Arc42" creates an editable copy named "Arc42 Architecture" (then "(2)", "(3)"), assigned to no type, with titles and prompts in English and German. **Owner decision 2026-11-29:** the chapter titles are the 12 arc42 chapter names, the prompts are OEA's own text and not the help texts of arc42 (CC BY-SA 4.0), and arc42 (arc42.org) is named as the source of the structure, so that ADR-043 stays unchanged.

| # | chapterId | title | Arc42 Reference |
|---|---|---|---|
| 1 | context-goals | Introduction and Goals | §1 |
| 2 | constraints | Constraints | §2 |
| 3 | system-context | Context and Scope | §3 |
| 4 | solution-strategy | Solution Strategy | §4 |
| 5 | building-blocks | Building Block View | §5 |
| 6 | runtime-view | Runtime View | §6 |
| 7 | deployment-view | Deployment View | §7 |
| 8 | crosscutting-concepts | Cross-cutting Concepts | §8 |
| 9 | architecture-decisions | Architecture Decisions | §9 (refers to ADRs) |
| 10 | quality-requirements | Quality Requirements | §10 (refers to NFRs/REQs) |
| 11 | risks | Risks and Technical Debt | §11 |
| 12 | glossary | Glossary | §12 |

### Template: Third-Party Management (`third-party-management`)

Not shipped by change `us-070-document-collections`.

| # | chapterId | title |
|---|---|---|
| 1 | vendor-profile | Vendor Profile and Assessment |
| 2 | sla-conditions | SLA Conditions |
| 3 | exit-strategy | Exit Strategy |
| 4 | contact-persons | Contact Persons |

### Template: License Register (`license-register`)

Not shipped by change `us-070-document-collections`.

| # | chapterId | title |
|---|---|---|
| 1 | license-type | License Type and Model |
| 2 | license-scope | Scope of Use and Restrictions |
| 3 | costs-renewal | Costs and Renewal Deadlines |
| 4 | compliance-notes | Compliance Notes |

**Note on Arc42 §9 and §10**: In OEA, these chapters can refer to existing artifacts — ADRs and REQs are already in the tool; the WYSIWYG content can set links to these artifacts instead of rewriting everything.

## WYSIWYG Editor: Supported Formats

The `content` of a chapter is Markdown (CommonMark and GFM), edited as rich text by the editor of the client (TipTap, ADR-014) with headings H1–H4, bullet and ordered lists, tables, links (only `https`, `http` and `mailto` are active), bold, italic, inline code and code blocks with a language; raw HTML stays text. Everything rendered passes an allowlist sanitizer (REQ-180). Change `us-071-entity-documentation` renders **Markdown, Mermaid** (client side, security level `strict`, no init directives) and **embedded OEA diagrams** (a code block `oea-diagram` with the ID of a diagram, read-only with a link that opens it, "Diagram not available" for a deleted one); the other formats follow: PlantUML and Draw.io with change `us-078-plantuml-drawio` (until then such a block is shown as code), entity mentions and cross-references with S20. The content supports:

| Format | Syntax | Rendering |
|---|---|---|
| Markdown | Standard CommonMark | Inline rendering |
| Mermaid | ` ```mermaid ` … ` ``` ` | Client-side rendering via mermaid.js |
| PlantUML | ` ```plantuml ` … ` ``` ` | Server-side rendering via PlantUML server or WASM |
| Draw.io | ` ```drawio ` … ` ``` ` | SVG rendering via draw.io viewer library; editing in the draw.io editor popup |
| OEA diagram | ` ```oea-diagram ` ID ` ``` ` | Read-only canvas in a frame 400 px high with the diagram name and the link "Open diagram" |
| Entity mention | `[[` → autocomplete → `[[Name\|entity:ID]]` | Inline badge with link to the entity (in code blocks: plain text name; S20) |
| DocumentItem cross-reference | `{{` → autocomplete → `{{Name\|item:ID}}` | Inline link to the referenced chapter; shows the `name` of the target item (in code blocks: plain text name) |

### Entity Mention via `[[`

Anywhere in the editor — in free text, within Mermaid, PlantUML, and Draw.io code blocks — typing `[[` triggers an autocomplete dropdown that searches live against the entity repository.

**Storage format by context:**

| Context | Input | Stored Value |
|---|---|---|
| Markdown free text | `[[CRM` → selection | `[[CRM-System\|entity:1]]` |
| Mermaid code block | `[[CRM` → selection | `CRM-System` (plain text) |
| PlantUML code block | `[[CRM` → selection | `CRM-System` (plain text) |
| Draw.io shape label | `[[CRM` → selection | `CRM-System` (plain text) |

In **Markdown free text**, `[[Name|entity:ID]]` is stored. On rendering, the system resolves the current name via ID — if the entity is renamed, the badge automatically shows the new name. In **code blocks**, the name is inserted as plain text; renaming in the repo is not automatically propagated.

### DocumentItem Cross-Reference via `{{`

Typing `{{` in the free-text area of the WYSIWYG editor opens an autocomplete dropdown for DocumentItems within the same `DocumentCollection`. Search is done via both `alias` and `name`.

**Storage format:**

| Context | Input | Stored Value | Rendering |
|---|---|---|---|
| Markdown free text | `{{conte` → select "Context and Scope" | `{{Context and Scope\|item:uuid}}` | Inline link; shows the current `name` of the target item |
| Code blocks | `{{conte` → selection | `Context and Scope` (plain text) | No link; plain text name |

**Resolution:** On rendering, the system resolves the current `name` of the referenced DocumentItem via ID. If the chapter is renamed, the reference automatically shows the new name. If the chapter is deleted, the reference shows `[deleted chapter|item:uuid]` in red text (analogous to entity mention).

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| documentedBy | EntityDocument | 1:n | yes | an entity has a document per active collection assigned to its metatype or a base type (`entity_documents.entity_id`) |
| documentsIn | DocumentCollectionDefinition | n:1 | no | a document belongs to one collection (`entity_documents.collection_id`, `ON DELETE RESTRICT`) |
| hasChapter | Chapter | 1:n | yes | a document has up to 500 chapters, nested up to 5 levels (`parent_id`) |
| seededFrom | DocumentChapterDefinition | n:1 | yes | via `templateId`; `null` for a free chapter or after the template was removed |
| hasVersion | Chapter version | 1:n | no | every chapter has at least version 1 |

## Business Rules

| Rule ID | Statement | Trigger | Compliance Reference |
|---|---|---|---|
| BR-01 | *(superseded by the owner decisions of 2026-11-29)* the documentation is no entity and has no connection `documents`; an entity has at most one document per collection (unique `entity_id` + `collection_id`) | onCreate | – |
| BR-02 | *(superseded)* a document can be started only for an active collection assigned to the entity's metatype or a base type (422 naming `collectionId`); an existing document gives 409 | onCreate | – |
| BR-03 | The chapter positions of a `DocumentCollectionDefinition` are the order of the list; the `chapterId` must be unique within the collection (422 naming `chapters/{index}/chapterId`) | onCreate, onUpdate | – |
| BR-04 | If a `DocumentCollectionDefinition` is assigned to an EntityType that already carries another collection, both are valid (additive assignment); an EntityType can carry n collections; an empty assignment means no type | onCreate | – |
| BR-05 | A template is linked to at most one chapter per document; "New chapter" offers the templates without a chapter, and a removed template leaves its chapter as an ordinary one | onCreate, onUpdate | – |
| BR-06 | *(not implemented)* `entryEntityTypeId` and subtypes of the documentation entry | – | – |
| BR-07 | The `content` may be at most 100 000 characters; blocks are rendered in the client and never before saving | onRead | – |
| BR-08 | *(S20)* Entity mentions in Markdown free text are stored in the format `[[Name\|entity:ID]]`; on rendering, the system MUST resolve the current `name` value via ID — for a deleted entity: `[deleted\|entity:ID]` in red text | onRead | – |
| BR-09 | *(S20)* Entity mentions within code blocks (Mermaid, PlantUML, Draw.io) are stored as plain text names; no ID resolution on rendering | onCreate, onUpdate | – |
| BR-10 | Draw.io code blocks (` ```drawio `) contain valid `<mxGraphModel>` XML; an invalid XML structure is flagged as an error before saving; the XML MUST be sanitized server-side or via DOMParser (no `<script>` tags, no `javascript:` URIs in `href` attributes); *change `us-078-plantuml-drawio`, until then such a block is shown as code* | onSave, onRead | – |
| BR-11 | A chapter's `parentId` MUST NOT lead to a cycle (the chapter itself or a descendant as the new parent gives 422 naming `parentId`); the check runs on every move under the lock of the document | onCreate, onUpdate | – |
| BR-12 | The depth of a chapter MUST NOT exceed 5, the root counting as level 1; a move takes the deepest subchapter into account; a document has at most 500 chapters (422 naming `parentId` or `chapters`) | onCreate, onUpdate | – |
| BR-13 | A chapter's `alias` must be unique within the same document (case-insensitive, 409 naming `alias`); it is null or kebab-case of at most 60 characters | onCreate, onUpdate | – |
| BR-16 | A write to a document of an archived collection, or of a collection no longer assigned to the entity's metatype or a base type, is rejected with 409 naming `readOnlyReason`; the document stays readable | onCreate, onUpdate | – |
| BR-17 | Every save that changes a chapter's title, alias or content, and every restore, writes a chapter version; versions are immutable and kept | onUpdate | – |
| BR-14 | *(S20)* DocumentItem cross-references (`{{Name\|item:uuid}}`) MUST be resolved via ID on rendering; for a deleted target, shows `[deleted chapter\|item:uuid]` in red text | onRead | – |
| BR-15 | *(S20)* A DocumentItem cross-reference MUST NOT point to a DocumentItem of a different `DocumentCollection`; collection boundaries are scope boundaries for `{{` | onCreate, onUpdate | – |

## Usage

- **Metamodel admin (UC-04)**: creates `DocumentCollectionDefinitions` (e.g. Arc42, third-party, license register), configures chapters, assigns EntityTypes
- **Solution architect / Lead EA (UC-09)**: opens an entity (e.g. CRM-System), navigates to the documentation tab, fills in chapters via the WYSIWYG editor
- **Read-only user (Web Portal)**: reads content, sees rendered Mermaid/PlantUML diagrams

## Delimitation

- **NOT** the concept paper (`concept/`): the concept paper is project-internal documentation; `DocumentCollections` are system-specific content in the EA repository
- **NOT** a diagram (`diagram.md`): diagrams are canvas-based visual models; chapters are textual content with optional inline diagrams
- **NOT** a use case or REQ: chapter contents are architecture descriptions or management information, not requirements

## Notes

- **2026-11-29 (change `us-070-document-collections`):** the definition level is implemented as tables (V55) and the section "Document collections" on SCR-030. The instance level follows with change `us-071-entity-documentation` (see below). The decisions: UUID IDs instead of kebab-case IDs, `baseLocale` with labels per locale, the template UUID, an empty assignment meaning no type, archiving instead of deleting a collection with documentation, the position instead of `sortOrder`, and the storage apart from entities.

- **2026-12-05 (change `us-071-entity-documentation`):** the instance level is implemented as the tables `entity_documents`, `entity_document_chapters` and `entity_document_chapter_versions` (V56), the page SCR-069 and the tab "Documentation" of SCR-012. The decisions: free chapters seeded from the templates (every chapter can be renamed, moved and deleted, further chapters and subchapters up to depth 5), a removed template leaves an ordinary chapter, `entity:write` writes and `entity:read` reads, the versions of a chapter (every save audited, versions viewed and restored), read-only documents computed from the collection, a title instead of a name and a position instead of `sortOrder`, at most 500 chapters, the depth counted from 1, and the documented entities counted from the documents. PlantUML and Draw.io follow with change `us-078-plantuml-drawio`, the documentation in solutions with `us-071-solution-documentation`, entity mentions, cross-references and spell checking with S20.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | Business Engineer | Initial draft as arc42.md (Arc42-specific) |
| 0.2.0 | 2026-06-27 | Business Engineer | Generalization: Arc42MetaObject → DocumentationEntry; Arc42Describes → Documents; Arc42ChapterCollection → DocumentCollectionDefinition; Arc42QuestionTemplate → DocumentChapterDefinition; three predefined templates (Arc42, third-party, license register); 1-entity-to-n-collections relationship explicitly modeled (BR-04/BR-05) |
| 0.3.0 | 2026-06-28 | Business Engineer | `DocumentItem` introduced as new atomic instance unit (replaces `DocumentationEntry`); attributes: `name`, `alias`, `content`, `parentId` (nesting up to 5 levels), `sortOrder`; `{{` cross-reference syntax in the WYSIWYG editor for cross-chapter references; BR-11–15 added; `DocumentationEntry` marked as deprecated |
| 0.4.0 | 2026-11-29 | change us-070-document-collections | Definition level realigned to the implementation (owner decisions 2026-11-29): tables of their own instead of entities and the `documents` connection, UUID IDs, `baseLocale`, an empty assignment meaning no type, archiving, `position`, the Arc42 template with own prompts; `entryEntityTypeId` and the two other templates not implemented |
| 0.5.0 | 2026-12-05 | change us-071-entity-documentation | Instance level realigned to the implementation (owner decisions 2026-11-29 and 2026-12-05): documents, chapters and chapter versions in tables of their own instead of `DocumentationEntry` and `DocumentItem` entities, free chapters seeded from the templates, versions, read-only documents, a title and a position, the depth counted from 1; BR-01, BR-02, BR-05 to BR-07 realigned, BR-16 and BR-17 added |
