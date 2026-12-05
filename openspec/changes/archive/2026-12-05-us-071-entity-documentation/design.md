# Design

## Context

Change 1 (`us-070-document-collections`, V55) brought `document_collections`, `document_collection_metatypes` and `document_chapter_templates`. The texts of a collection are in its base locale, with labels for the other locales in `i18n_entries`. Change 1 also brought a count port `DocumentedEntityCounts` that returns 0 for now. The entity details modal (SCR-012) has the tabs "Overview", "Connections", "Diagrams", "Lineage" and "History". The dashboard text widget renders Markdown with markdown-it and DOMPurify (`frontend/src/dashboard/markdown.ts`). Nuxt UI 4.13 ships the editor component `UEditor` built on TipTap 3, with `content-type="markdown"`; `@tiptap/markdown` (MIT, parsing with `marked`) and the starter kit come with `@nuxt/ui`, while a table extension does not. The diagram canvas renders read-only with `editable: false` from the `DiagramView` of `getDiagramView`. PostgreSQL 15 is the minimum version (ADR-016, `DatabaseStartupChecks`); development and the tests run PostgreSQL 19.

Affected ADRs:

- ADR-013 (spec-first);
- ADR-014 (Nuxt UI with TipTap);
- ADR-015 (Flyway);
- ADR-019 (soft delete);
- ADR-024 (audit);
- ADR-025 (i18n);
- ADR-043 (third-party licences: Mermaid is MIT).

## Goals / Non-Goals

**Goals:**

- documents and chapters of an entity in the repository, with nesting, versions, progress and the read-only cases;
- the editor with Markdown, Mermaid and OEA diagram blocks;
- SCR-069 and the tab "Documentation" in SCR-012;
- the real count of documented entities.

**Non-Goals:**

- PlantUML and Draw.io (change 3, `us-078-plantuml-drawio`);
- the documentation in solutions (change 4, `us-071-solution-documentation`). In the state of a solution, the modal hides the tab until then;
- the portal view (SCR-051), cross-references, entity mentions and spell checking (S20), and export;
- deleting a whole document;
- a retention limit for versions.

## Decisions

### D1 – Tables (V56)

| Table | Columns |
|---|---|
| `entity_documents` | `id UUID` PK; `entity_id INTEGER` (FK `entities`, whose ID is a `SERIAL`, `ON DELETE CASCADE`); `collection_id UUID` (FK `document_collections`, `ON DELETE RESTRICT`); `version BIGINT` ≥ 1; `created_at`, `created_by` (FK `persons`); unique (`entity_id`, `collection_id`); an index on `collection_id` for the count of D9 and the FK check |
| `entity_document_chapters` | `id UUID` PK; `document_id` (FK `ON DELETE CASCADE`); `parent_id UUID` (null at the root); `template_id UUID` (FK `document_chapter_templates`, `ON DELETE SET NULL`); `title TEXT` 1–200; `alias TEXT` (null or 1–60, kebab-case); `content TEXT` ≤ 100 000; `position INT` 0–499; `version BIGINT` ≥ 1; `updated_at`, `updated_by` (FK `persons`) |
| `entity_document_chapter_versions` | `chapter_id` (FK `ON DELETE CASCADE`); `version BIGINT`; `title`; `alias`; `content`; `saved_at`; `saved_by` (FK `persons`); PK (`chapter_id`, `version`), which also serves the paging newest first |

Constraints of `entity_document_chapters`:

- The parent lies in the same document: a unique constraint on (`document_id`, `id`) and the composite FK (`document_id`, `parent_id`) to it with `ON DELETE CASCADE`. A null `parent_id` skips the FK (`MATCH SIMPLE`).
- The alias is unique on (`document_id`, `lower(alias)`) where `alias` is not null (a partial expression index, not deferrable; an alias changes in one row at a time).
- A template is linked at most once per document: a unique index on (`document_id`, `template_id`) where `template_id` is not null. That the template belongs to the document's collection is checked by the service.
- The position is a constraint `UNIQUE NULLS NOT DISTINCT (document_id, parent_id, position) DEFERRABLE INITIALLY DEFERRED`, so the root siblings are unique too and a move or delete renumbers the siblings in one transaction. PostgreSQL 15 accepts this; it was tried on 15.20. As in V55, it has to be a table constraint, since a unique index cannot be deferred.
- The checks in the database repeat the limits of D2.

`oea_app` gets SELECT, INSERT, UPDATE and DELETE.

A deleted entity keeps its rows, since soft delete leaves the entity row in place (ADR-019). The cascade on `entity_id` covers only a physical purge.

### D2 – API

All paths are under `/entities/{id}/documentation`.

**Permissions:**

- reading needs `entity:read`;
- writing needs `entity:write`;
- reads are not audited.

**Common errors:**

- an unknown or deleted entity gives 404;
- an ID below 1 gives 400 (`EntityDetailsIdParam`); a `collectionId` or `chapterId` that is no UUID gives 400;
- `locale` is the shared `DocumentLocaleQuery`: optional, one of `de`, `en`, `fr` and `it`, without it the base texts; any other value gives 400.

**Operations:**

| Operation | Method and path | Behaviour |
|---|---|---|
| `listEntityDocuments` | `GET /entities/{id}/documentation?locale=` | The entity's documents and the offered collections. Each document has the collection ID and name, the progress (`written`, `total`), `readOnly` and `readOnlyReason` (`archived` or `not-assigned`). Each offered collection is active, assigned to the metatype or a base type, has no document yet, and has its name and number of templates. Both lists are ordered by name, ignoring case. |
| `startEntityDocument` | `POST /entities/{id}/documentation` with `{ collectionId, locale? }` | 201 with the document (D3). An existing document gives 409 `conflict`. A collection that is unknown, archived or not offered gives 422 naming `collectionId`. |
| `getEntityDocument` | `GET …/{collectionId}?locale=` | The document with its version as `ETag`, the collection name, `readOnly`, `readOnlyReason`, the progress and the chapters as a flat list. Each chapter has its ID, `parentId`, position, title, alias, `written`, version, `templateId` and the template's `prompt` resolved in the locale. The response also has `availableTemplates`: the templates without a chapter in the document, with their ID, title and prompt in the locale. No document gives 404. |
| `getDocumentChapter` | `GET …/{collectionId}/chapters/{chapterId}` | The chapter with `content`, and its version as `ETag`. |
| `createDocumentChapter` | `POST …/{collectionId}/chapters?locale=` with `{ parentId?, position?, title?, alias?, templateId? }`, If-Match: document version | 201 with the document. A missing position means the end. A `templateId` must be in `availableTemplates`, otherwise 422 naming `templateId`; without a title, the template's title in the locale is used, and without both the answer is 422 naming `title`. |
| `updateDocumentChapter` | `PUT …/chapters/{chapterId}` with `{ title, alias, content }`, If-Match: chapter version | 200. A save that changes nothing keeps the version, writes no version row and audits nothing. |
| `moveDocumentChapter` | `POST …/chapters/{chapterId}/move` with `{ parentId, position }`, If-Match: document version | 200 with the document. |
| `deleteDocumentChapter` | `DELETE …/chapters/{chapterId}`, If-Match: document version | 200 with the document. The subchapters are deleted with the chapter. |
| `listDocumentChapterVersions` | `GET …/chapters/{chapterId}/versions` | Newest first, with version, time, author, title and `written`, without the content. Paging follows `getEntityHistory` and `listDiagrams`: the shared `PageParam`, `PageSizeParam` (1–200, default 50) and `CursorParam`, and an envelope with `items`, `page` (`PageMeta`) and `nextCursor`. |
| `getDocumentChapterVersion` | `GET …/chapters/{chapterId}/versions/{version}` | The title, alias and content of that version. An unknown version gives 404. As for `getEntityVersion`, `PUT` and `DELETE` on this path answer 405 with `Allow: GET`; the description says so, and they are not declared as operations. |
| `restoreDocumentChapter` | `POST …/chapters/{chapterId}/restore` with `{ version }`, If-Match: chapter version | 200. A restore writes a new version with the old title, alias and content, and gives 409 naming `alias` when the alias is now taken. |

Create, move and delete raise the document version by one, so concurrent structure changes are caught with 412. They answer with the document and its new version as `ETag`, so the tree and the next `If-Match` come from one answer; the delete therefore answers 200 instead of 204. A chapter save and a restore answer with the chapter and raise only the chapter version. Every write follows the platform's `IfMatchRequiredHeader`: 428 without the header and 412 `stale-version` when stale.

**Contract conventions:**

- every operation declares 401, 403 and 429, and the writes 412, 428 and 413 (`PayloadTooLarge`; 100 000 characters stay below the default limit of 1 MB even as escaped JSON);
- every string of a request body carries its `maxLength` (`scripts/check_openapi_conventions.py`);
- the tag "Entity Documentation" is added to the top-level `tags`;
- the eleven operation IDs are new in the contract.

**Limits and errors:**

| Rule | Answer |
|---|---|
| `title` 1–200, `alias` 1–60 matching `^[a-z0-9]+(-[a-z0-9]+)*$` (null or absent for none), `content` ≤ 100 000, `position` ≥ 0 | 400 by the contract |
| a blank title | 422 `validation-failed` naming `title` |
| an alias taken in the document, ignoring case | 409 `urn:oea:problem:conflict` naming `alias` |
| the 501st chapter of a document | 422 naming `chapters` with the limit of 500 |
| a chapter that would lie deeper than 5 levels (the root is level 1), the chapter itself or a descendant as the new parent, a parent from another document, or a position after the last sibling + 1 | 422 naming `parentId` or `position` |
| a write to a read-only document | 409 `urn:oea:problem:conflict` naming `readOnlyReason` |
| an unknown chapter | 404 |

A move takes the depth of the deepest subchapter into account. Structure writes lock the row of the document (`SELECT … FOR UPDATE`), so the checks for depth, count and cycles run without a race.

### D3 – Starting a document and locales

Starting a document creates one root chapter per template in template order. Each chapter gets:

- the template's title in the `locale` of the request, which is the label of that locale or else the base title;
- empty content;
- version 1;
- a version row.

The content has no locale: it is written in whatever language its author uses. The guiding question is the template's prompt, resolved on every read in the reader's locale through the text mechanism of change 1 (design D3). A chapter whose `template_id` became null shows no guiding question.

### D4 – Versions

Version rows are written:

- for every chapter at version 1, at creation;
- on every save that changes the title, alias or content;
- on every restore.

Moves do not write a version, because a version holds the text and not the position. Versions are immutable, and `PUT` and `DELETE` on a version path give 405. Deleting a chapter deletes its versions; the confirmation says so. A version keeps its author even when the author's account is deactivated, as the entity history does.

### D5 – Read-only documents

A document is read-only when its collection is archived (`archived`), or when the collection is no longer assigned to the entity's metatype or one of its base types (`not-assigned`). `archived` wins when both apply. A read-only document is computed on every read and write; nothing is stored. An unarchived or reassigned collection makes the document writable again.

### D6 – Audit

The events follow the naming of the catalog (`docs/audit-event-catalog.md`, `<area>.<object>-<verb>`), with category `change`, severity `info` and outcome `success`. They have the target type `entity-document`, the document ID as target, and `entityId` and `collectionId` in the details; the common fields `entity_id` and `entity_name` stay reserved for `entity.*` events. The details are camelCase (`chapterId`, `parentId`, `templateId`, `changedFields`, `version`) and never carry content.

| Event | Details |
|---|---|
| `documentation.document-started` | the number of chapters and the `locale` |
| `documentation.chapter-created` | chapter ID, title, `parentId`, `templateId` |
| `documentation.chapter-updated` | chapter ID and the changed fields among `title`, `alias` and `content`, with the new version |
| `documentation.chapter-moved` | chapter ID, old and new parent and position |
| `documentation.chapter-deleted` | chapter ID, title and the number of deleted subchapters |
| `documentation.chapter-restored` | chapter ID, the restored version and the new version |

A change and its event are written in one transaction, and rejected writes are not audited.

### D7 – Editor and rendering

- **Editor.** The editor is Nuxt UI's `UEditor` with `content-type="markdown"` (`@tiptap/markdown`, MIT, brought by `@nuxt/ui`). Tables need `@tiptap/extension-table` (MIT) as a new direct dependency, in the TipTap version of `@nuxt/ui`. It has headings H1–H4, bullet and ordered lists, tables, links, bold, italic, inline code and code blocks with a language field. Raw HTML in pasted content stays text, and links accept only `http`, `https` and `mailto`. A block switches between code and preview with a toggle.
- **Read view.** The read view and the preview share one renderer:
  - `markdown.ts` of the dashboard moves to a shared module, with tables and fences;
  - the fence renderer replaces `mermaid` and `oea-diagram` blocks by placeholders, and Vue components are mounted into them;
  - every other fence stays a `<pre><code>` block;
  - the allowlist of DOMPurify gains only `class` on `code`, kept when it matches `language-[a-z0-9-]+`, and the placeholder `div` with the attribute `data-oea-block` holding the block's index; the block's source stays in the renderer and never passes through the DOM;
  - the dashboard text widget keeps its output: it uses the shared module without the diagram blocks, so its fences stay code and `markdown.spec.ts` stays green.
- **Mermaid.** `mermaid` (MIT) is a new dependency, loaded lazily as its own chunk. Its transitive licences (ISC for d3, BSD-3-Clause, Apache-2.0, Unlicense, and DOMPurify under MPL-2.0 OR Apache-2.0) are on the list of ADR-043; the licence check confirms it. It runs with `securityLevel: 'strict'`, `startOnLoad: false` and `htmlLabels: false`, so no `foreignObject` is produced. Before rendering, the renderer removes `%%{…}%%` directives. The SVG passes DOMPurify with the SVG profile and without `foreignObject`, `script` and event attributes. A rendering error shows the code with an error mark and the message of the parser. Mermaid's `maxTextSize` stays at its default of 50 000 characters; a longer block shows the error mark. Rendering happens in the client only.
- **CSP.** The backend serves the client with the policy of `portal/content-security-policy.txt`: `script-src 'self'` and `style-src 'self' 'unsafe-inline'`. The lazy chunk comes from `'self'`, Mermaid needs no `eval`, and the inline `<style>` of its SVG is covered by `style-src`. No change of the policy is planned; the CSP smoke test (`frontend/scripts/csp-smoke.mjs`), which reads the backend's policy, confirms it for SCR-069.
- **OEA diagrams.** An `oea-diagram` block holds one diagram UUID.
  - It reads the diagram with `getDiagram` and `getDiagramView` (both `entity:read`) and renders the diagram canvas with `editable: false`, in a frame 400 px high fitted to the view, with the diagram name and the link "Open diagram".
  - Embedded diagrams are mounted when they scroll into view.
  - A failed read (404 or deleted) shows "Diagram not available".
  - The editor inserts a block through "Insert diagram", a search with `listDiagrams` and `q`.
- **Other blocks.** `plantuml` and `drawio` stay code until change 3.

The sanitizer tests use the XSS corpus of REQ-180 AC1 and AC2, the latter for SVG.

### D8 – Pages

- **SCR-069 "Entity documentation"**, route `/entities/:id/documentation/:collectionId`.
  - The header has the entity name ("Show details") and the collection name; a read-only document has a badge with its reason; the header also shows the progress.
  - The left side holds the chapter tree, indented by level and with the open chapters marked. It reorders by drag and by Alt+ArrowUp, Alt+ArrowDown, Alt+ArrowLeft (one level up) and Alt+ArrowRight (into the previous sibling). Its actions are "New chapter" (with the available templates), "New subchapter", "Rename" and "Delete" with a confirmation naming the number of subchapters, and their versions.
  - The right side shows the title, the alias, the guiding question as a hint above the editor, the editor, "Save", the mark "Unsaved changes", the dialog for leaving with unsaved changes and the 412 dialog with "Reload".
  - "Versions" opens a side panel. It lists the versions, shows one rendered, and offers "Restore this version".
  - Without `entity:write`, or for a read-only document, the page renders the content without actions.
  - Without a document, the page offers "Start" to holders of `entity:write`; a reader sees "Not documented yet".
- **The tab "Documentation" in SCR-012.** It lists the documents (progress chip, read-only badge, "Open") and the offered collections ("Start" for `entity:write`). It is hidden for connections, for proposed and deleted entities and in the state of a solution, and when neither a document nor an offered collection exists; it appears once `listEntityDocuments` has answered. "Start" starts the document, closes the modal and opens SCR-069. It is the only write the modal offers; the requirement "Documentation tab" of `repository/entity-details` names this exception.

The client reads with its UI locale. Both screens are in en and de.

### D9 – Count of documented entities

The implementation of `DocumentedEntityCounts` counts the distinct `entity_id` in `entity_documents` per collection, including deleted entities, using the index on `collection_id`. `NoDocumentedEntities` is removed. The delete of a collection keeps its 422 from change 1, and the FK `ON DELETE RESTRICT` backs it up.

## Data Model

`docs/data-model.puml` and `business-objects/document-collection.md` get the three tables and the decisions of 2026-12-05:

- free chapters seeded from templates;
- the template link that becomes null;
- the versions;
- the read-only cases.

## Owner Decisions Folded In

- 2026-11-29: tables of their own, a page per entity and collection, the tab with the progress, read-only documentation of archived collections, and the four diagram kinds (two of them in change 3).
- 2026-12-05:
  - the cut into four changes;
  - PlantUML only when the operator configures it, and Draw.io shipped locally (both in change 3);
  - every chapter free;
  - a removed template leaves an ordinary chapter;
  - `entity:write`;
  - the versions;
  - the documentation in solutions (change 4).

## Risks / Trade-offs

- **Bundle size of Mermaid.** It is several MB unpacked. It is loaded lazily, only when a chapter holds a `mermaid` block.
- **CSP.** Mermaid must run under the CSP of REQ-180 AC4. The CSP smoke test under `portal/content-security-policy.txt` confirms that it needs neither `unsafe-eval` nor inline scripts. The Electron client is not built yet; the baseline of ADR-035 has `style-src 'self'` and allows `'unsafe-inline'` for styles as its one documented relaxation, which Mermaid's SVG then needs.
- **Storage.** The versions have no retention. 500 chapters of 100 000 characters each are possible, and every save adds a version. A retention policy can follow when needed.
- **No document deletion.** A document started by mistake stays, and its collection can then only be archived.
- **Raw HTML in the editor.** `@tiptap/markdown` tokenizes with `marked`, which recognizes HTML. The editor configures it so that HTML stays text, and the unit specs of task 3.2 check it; the read view keeps markdown-it with `html: false`.
- **Markdown round trip.** TipTap's Markdown serializer may normalize the formatting, for example list markers. The tests check that content survives a round trip.

## Migration Plan

V56 is additive.

## Open Questions

- none
