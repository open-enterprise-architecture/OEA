# Design

## Context

The metamodel has metatypes, viewpoints, layers, the organization model and the lineage model, each with `metamodel:write`, `If-Match`, the lock mode `import-only` and, for metatypes, categories, property definitions, enum values and layers, labels per locale (`metamodel/labels`). The business object document collection describes definitions with chapter templates and Arc42 as a template. No documentation exists yet.

Affected ADRs: ADR-013 (spec-first contract), ADR-015 (Flyway), ADR-024 (audit), ADR-025 (i18n), ADR-043 (third-party licenses).

## Goals / Non-Goals

**Goals:**

- document collection definitions with chapter templates and their assignment;
- the Arc42 template;
- the section on SCR-030.

**Non-Goals:**

- the documentation of an entity (change 2), including how it treats an archived collection (D7) and a removed template;
- collections in packages and in the metamodel export/import (REQ-033 implementation note);
- `entryEntityTypeId`;
- the other templates.

## Decisions

### D1 – Tables (V55)

| Table | Columns |
|---|---|
| `document_collections` | `id UUID`, `name TEXT` (unique on `lower(name)`), `description TEXT`, `base_locale TEXT` (`de`, `en`, `fr`, `it`), `archived_at TIMESTAMPTZ` (null while active), `archived_by`, `version BIGINT`, `created_at`, `created_by`, `updated_at`, `updated_by` |
| `document_collection_metatypes` | `collection_id`, `metatype_id`; the PK is the pair, and both FKs have `ON DELETE CASCADE` |
| `document_chapter_templates` | `id UUID` PK, `collection_id` (FK `ON DELETE CASCADE`), `chapter_id TEXT`, `title TEXT`, `prompt TEXT`, `position INT`; unique (`collection_id`, `chapter_id`) and unique (`collection_id`, `position`) `DEFERRABLE INITIALLY DEFERRED`, so a reorder can be written in one transaction |

The checks in the database repeat the limits of D2. The grants follow the other metamodel tables (`oea_app`: SELECT, INSERT, UPDATE, DELETE).

A template has a UUID of its own, so change 2 can link written chapters to it and labels can name it. Saving a collection matches the sent templates to the stored ones by `chapterId`: a kept `chapterId` keeps its UUID and labels and gets the new title, prompt and position; a missing one is deleted with its labels; a new one is inserted. Changing a `chapterId` therefore removes the template and adds a new one.

### D2 – API

The paths follow the other metamodel resources; the errors follow the layers and the lineage model (`urn:oea:problem:*`).

**Read operations** need `entity:read` or `metamodel:write`, are not audited and take an optional `locale` (`de`, `en`, `fr`, `it`; 400 otherwise) that resolves the texts (D3):

- `GET /metamodel/document-collections` (`listDocumentCollections`) returns every collection ordered by name ignoring case, with its templates in order, its assignment (ID and name per metatype), `documentedEntityCount`, `archived`, `archivedAt` and `version`. There are at most 50, so there is no paging. Archived collections are left out unless `?includeArchived=true`. The filter `?metatypeId=` keeps the collections offered for that metatype: assigned to it or to one of its base types; with it, archived collections are never returned, since they are not offered for new documentation (D7).
- `GET /metamodel/document-collections/{id}` (`getDocumentCollection`), 404 when unknown, with the version as `ETag`.

**Write operations** need `metamodel:write` (403 otherwise) and answer 403 `metamodel-locked` in `import-only`:

- `POST /metamodel/document-collections` (`createDocumentCollection`) creates a collection, 201 with version 1.
- `PUT /metamodel/document-collections/{id}` (`updateDocumentCollection`) writes the whole collection, including the templates and the assignment, with `IfMatchRequiredHeader` (428 without, 412 `stale-version` when stale). A write that changes nothing keeps the version and audits nothing. An archived collection gives 409 `urn:oea:problem:conflict`; it is unarchived first.
- `DELETE /metamodel/document-collections/{id}` (`deleteDocumentCollection`) with `IfMatchRequiredHeader`, 204. Only a collection without documentation is deleted, active or archived, with its templates, assignment and labels in the same transaction. A collection with documentation gives 422 `validation-failed` naming `documentedEntityCount` with the number, and nothing changes; it can only be archived (owner decision 2026-11-29, REQ-067 AC5). The number comes from a count port that returns 0 until change 2 provides the documentation tables.
- `POST /metamodel/document-collections/{id}/archive` (`archiveDocumentCollection`) and `POST …/{id}/unarchive` (`unarchiveDocumentCollection`) with `IfMatchRequiredHeader`, 200 with the collection and the version raised by one. Archiving an archived collection, or unarchiving an active one, gives 409 `urn:oea:problem:conflict`.
- `GET /metamodel/document-collection-templates` (`listDocumentCollectionTemplates`) lists the shipped templates with ID, name and number of chapters in the requested locale; only `arc42` is shipped. It needs `metamodel:write`.
- `POST /metamodel/document-collection-templates/{templateId}/import` (`importDocumentCollectionTemplate`) with the body `{ "locale": "en" }` imports a template, 201 with the new collection; an unknown template gives 404. The path follows `/metamodel/starter-packages/{packageId}/import`.

The write body carries `name`, `description`, `metatypeIds` and `chapters` (`chapterId`, `title`, `prompt`), and the `locale` of the texts (D3); the position is the index in `chapters`.

**Limits and errors:**

| Rule | Answer |
|---|---|
| `name` 1–200, `description` ≤ 2000, `metatypeIds` ≤ 200, `chapters` ≤ 100, `chapterId` 1–60 matching `^[a-z0-9]+(-[a-z0-9]+)*$`, `title` 1–200, `prompt` ≤ 2000 | 400 by the contract |
| a blank `name` or `title` | 422 `validation-failed` naming the field |
| a name taken ignoring case | 409 `urn:oea:problem:name-taken` |
| a metatype that is unknown, a connection metatype or not of the instance configuration | 422 `validation-failed` naming `metatypeIds` |
| a duplicate `chapterId` | 422 `validation-failed` naming `chapters/{index}/chapterId` of the second |
| the 51st collection, archived ones included | 422 `validation-failed` with the limit of 50 |
| deleting a collection with documentation | 422 `validation-failed` naming `documentedEntityCount` |
| changing, archiving an archived or unarchiving an active collection | 409 `urn:oea:problem:conflict` |

The request body limit of the platform (413) applies; the largest valid body is about 235 000 characters.

### D3 – Texts, locales and labels

The existing label mechanism does not carry the collections as it stands:

- its texts have at most 200 characters (`i18n_entries.value`), a prompt up to 2000;
- every key is part of the label bundle that each client loads, so up to 5000 prompts would enter every bundle;
- the label key needs a UUID per element, and the orphan sweep (`MetamodelLabelStore.deleteOrphans`) would delete rows of unknown element types.

So the texts of collections and templates use `i18n_entries` as storage, but not the bundle or `/metamodel/labels/{locale}`:

1. V55 extends the checks of `i18n_entries`: the entity types `document_collection` and `document_chapter`, the fields `description`, `title` and `prompt`. It also changes the length check to 1–2000 for `description` and `prompt` and 1–200 otherwise. The rows have the scope `organization`.
2. A collection has a `base_locale`: the locale it was created or imported in. Its columns hold the texts of that locale.
3. A write carries `locale`. In the base locale it writes the columns. In another locale it writes organization labels of that locale for `name`, `description`, `title` and `prompt`; a text equal to the base text, or empty for `description` and `prompt`, removes the label. Name uniqueness and the 409 apply to the base names only.
4. A read with `locale` returns each text from the label of that locale, else the base text, and names `baseLocale`. Without `locale` it returns the base texts.
5. The orphan sweep and every delete path (collection, template) remove the rows of these entity types in the same transaction.

In `import-only`, a write in another locale is rejected like every other collection write.

### D4 – Arc42 template and licence

The resource `document-templates/arc42.json` holds the 12 chapters with the `chapterId` of the business object (`context-goals` … `glossary`) and with en and de titles and prompts.

**Licence (ADR-043).** The arc42 template is published under CC BY-SA 4.0, a ShareAlike licence. ADR-043 allows only permissive and weak-copyleft licences for distributed components and has no rule for third-party content; `generate_third_party_licenses.py` has no section for it. To stay inside ADR-043:

- the titles are the 12 chapter names of arc42 – short names that the licence does not cover;
- the prompts are written for OEA from the purpose of each chapter. They do not copy, translate or paraphrase the arc42 help texts, so the resource is OEA's own work under the licence of OEA;
- the resource, the description of an imported collection ("Chapter structure following the arc42 template, arc42.org") and the manual name arc42 as the source of the structure;
- `THIRD-PARTY-LICENSES.md` stays unchanged.

The owner decided on 2026-11-29 not to ship arc42's own help texts.

**Import:**

1. The import writes the collection with `base_locale` = `de` for the locale `de` and `en` otherwise, using the texts of that language.
2. It stores the other of en and de as labels (D3).
3. It resolves a name conflict with " (2)", " (3)" and so on, the first free one. The 51st collection gives 422.
4. The collection is assigned to no type.

### D5 – Audit

The events are:

- `metamodel.document-collection-created` with name, number of chapters and the metatype IDs;
- `-updated` with `locale` and the changed fields (`name`, `description`, `metatypeIds`, `chapters`);
- `-deleted` with the name;
- `-archived` and `-unarchived` with the name and `documentedEntityCount`.

The import audits `created` with `cause: template-import` and `templateId`. The target is `document-collection` with the collection ID. The metamodel changes list them under the kind `document-collection` (enum of `kind` extended). Rejected writes are not audited, and a change and its event are written together (`metamodel/change-history`).

### D6 – SCR-030

The new section "Document collections" follows the pattern of the section "Layers":

- a table with name, number of chapters and assigned types;
- a dialog with name, description, the multi-select of the element types and the chapter list;
- in the chapter list, a drag handle plus Alt+ArrowUp and Alt+ArrowDown, and fields for the ID, title and prompt, with the limits of D2 shown as counters;
- "Import standard Arc42";
- "Archive" and "Unarchive", and the filter "Show archived" (off by default), archived rows marked;
- "Delete" only for a collection without documentation; otherwise it is disabled with the hint "N entities have documentation – archive the collection instead".

The client reads and writes in its UI locale (`locale`). Without `metamodel:write`, or in `import-only`, the section is read-only.

### D7 – Archived collections

Owner decision 2026-11-29: an archived collection is not offered for new documentation and not shown for creating in the documentation tab of an entity; existing documentation stays readable and is read-only while the collection is archived. The definition is read-only too (409 on PUT) and counts towards the limit and the unique name. This change stores and returns the state; change 2 applies it to the documentation.

## Data Model

`docs/data-model.puml` and `business-objects/document-collection.md` get the three tables and the decisions: UUID IDs instead of kebab-case IDs, `baseLocale`, the template UUID, an empty assignment meaning no type, archiving, the position instead of `sortOrder`, and the storage apart from entities (owner decisions 2026-11-29). The `documents` connection and `documentation-entry` of the business object are superseded by those decisions; change 2 models the documentation itself.

## Owner Decisions Folded In (2026-11-29)

- **An empty assignment means no type.** The business object said "all types"; it is realigned.
- **Archive instead of delete** for a collection with documentation (D2, D7).
- **Configurable guiding questions** with OEA's own Arc42 prompts and the 12 arc42 chapter names, the source named; no original arc42 help texts and no change of ADR-043 (D4).

## Risks / Trade-offs

- **Licence of the Arc42 text.** OEA uses its own prompts and names the source (D4); a reviewer must check that no prompt follows the arc42 help text.
- **Texts in two places.** Base texts in the collection and labels in `i18n_entries`; the orphan sweep has to know the new entity types (D3).

## Migration Plan

V55 is additive; the change of the `i18n_entries` checks widens them only.

## Open Questions

- none
