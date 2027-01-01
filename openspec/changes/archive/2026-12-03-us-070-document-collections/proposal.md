# Proposal

## Why

UC-09 documents entities in a structured way, for example a system according to Arc42. Operators define documentation types (document collections) with chapter templates and assign them to entity types; the content is written per entity. Nothing of this exists yet. This is S19 change 1 of 2 ([sprint plan](../../../../docs/sprint-plan.md)): the definitions in the metamodel and the Arc42 template. Change 2, `us-071-entity-documentation`, brings the documentation of an entity with the editor and the diagrams.

## Traceability

| Artifact | Reference |
|---|---|
| User story | [US-070](../../../../requirements/user-stories/US-070-configure-arc42-chapter-collection.md) |
| Requirement | [REQ-067](../../../../requirements/req/REQ-067-arc42-chapter-collection.md) |
| Use case | UC-09, UC-04 |
| Business object | [document collection](../../../../business-objects/document-collection.md) |
| Screen | SCR-030 "Metamodel" (section "Document collections") |
| Sprint / Milestone | S19 / Milestone 4 ([sprint plan](../../../../docs/sprint-plan.md)) |

## What Changes

**Owner decisions (2026-11-29):**

- **Documentation lives in tables of its own.** It is stored apart from architecture entities: collections and chapters are not entities, have their own history and audit, and do not appear in catalogs or the lineage.
- **A page of its own per entity and collection** edits the documentation (change 2). The entity details get a tab "Documentation".
- **Chapters can embed diagrams** of four kinds: OEA diagrams, Mermaid, PlantUML and Draw.io (change 2).
- **S19 has two changes:**
  1. the definitions and the Arc42 template (this change);
  2. the documentation of an entity.

  S20 brings cross-references, entity mentions and spell checking.

**Decisions and assumptions of this change (open for review):**

- **A document collection definition** has:
  - a name of 1–200 characters, unique ignoring case;
  - a description of at most 2000 characters;
  - the assigned element metatypes, which also cover their subtypes;
  - an ordered list of chapter templates.

  An empty assignment means the collection is offered for no type, so an imported template does not appear on every entity at once; the business object said "all types" and is realigned (owner decision 2026-11-29).
- **A chapter template** has:
  - a `chapterId`, kebab-case, 1–60 characters, unique in the collection;
  - a title of 1–200 characters;
  - a prompt of at most 2000 characters, shown as the guiding question;
  - its position.

  A template keeps its identity while its `chapterId` stays, so change 2 can link written chapters to it. Templates are flat; chapters nest only in the documentation of an entity (change 2).
- **Limits:**
  - at most 50 collections per instance;
  - at most 100 chapter templates per collection;
  - at most 200 assigned metatypes.
- **The Arc42 template** is shipped as a resource with the 12 chapters of Arc42, with titles and prompts in en and de. "Import standard Arc42" on SCR-030 creates an editable copy named "Arc42 Architecture" (US-070 AC2); a second import gives the name "Arc42 Architecture (2)". The templates "Third-party management" and "License register" of the business object are not shipped.
- **Licence (owner decision 2026-11-29):** the prompts are OEA's own text, not the arc42 help texts (CC BY-SA 4.0), and the titles are the 12 arc42 chapter names, so the resource stays within ADR-043 without a change; arc42 is named as the source of the structure. `THIRD-PARTY-LICENSES.md` does not change. The prompts stay configurable per template, with labels per locale.
- **Texts per locale:** a collection keeps its texts in the locale it was created or imported in. A write in another locale stores labels of that locale in `i18n_entries`, outside the label bundle (prompts are too long for it). An imported template gets labels for the other of en and de, so each reader sees their locale.
- **Permissions:**
  - `metamodel:write` creates, changes and deletes, changes and deletes with `If-Match`, and not in `import-only`;
  - `entity:read` or `metamodel:write` reads the collections and their assignment, which change 2 needs.

  Changes are audited as `metamodel.document-collection-created`, `-updated`, `-deleted`, `-archived` and `-unarchived`.
- **Archive instead of delete (owner decision 2026-11-29):** a collection without documentation is deleted with its templates, assignment and labels. One with documentation is rejected with 422 naming the number and can only be archived. An archived collection is not offered for new documentation and is read-only, its existing documentation stays readable (change 2). Archive and unarchive need `metamodel:write` and `If-Match` and are audited as `metamodel.document-collection-archived` and `-unarchived`; SCR-030 has the filter "Show archived".
- **Packages** and the metamodel export do not carry collections in this change.

**Not in this change:**

- the documentation of an entity, the editor and the diagrams (change 2);
- collections in packages and in the metamodel export;
- how the documentation tab treats an archived collection and a removed template (change 2);
- subtypes with properties (`entryEntityTypeId`);
- the other two templates.

## Capabilities

### New Capabilities

- `metamodel/document-collections`: document collection definitions, chapter templates, assignment and the Arc42 template.

### Modified Capabilities

- none

## Impact

- **Contract:**
  - `listDocumentCollections`, `createDocumentCollection`, `getDocumentCollection`, `updateDocumentCollection`, `deleteDocumentCollection`, `archiveDocumentCollection` and `unarchiveDocumentCollection` under `/metamodel/document-collections`;
  - `listDocumentCollectionTemplates` and `importDocumentCollectionTemplate` under `/metamodel/document-collection-templates`;
  - the kind `document-collection` in the metamodel changes.
- **Database:** V55 – `document_collections`, `document_collection_metatypes` and `document_chapter_templates`, and wider checks of `i18n_entries`.
- **Backend:** the store, the endpoints, the template resource and the texts per locale.
- **Frontend:** the section "Document collections" on SCR-030, with the dialog, the chapter list with reordering, the assignment and "Import standard Arc42".
- **Documentation:**
  - the manual page "Editing the metamodel" (en/de);
  - the business object document collection and `docs/data-model.puml`;
  - the audit catalog;
  - SCREENS.md;
  - REQ-067, US-070 and UC-09;
  - the sprint plan (the cut of S19).
