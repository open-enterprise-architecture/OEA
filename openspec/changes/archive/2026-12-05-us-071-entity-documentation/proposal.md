# Proposal

## Why

UC-09 documents entities in a structured way, for example a system according to Arc42. Change 1 (`us-070-document-collections`) brought the document collections with their chapter templates and the Arc42 template. Nobody can write documentation yet. This is S19 change 2 ([sprint plan](../../../../docs/sprint-plan.md)). It covers the documentation of an entity in the repository:

- a page per entity and collection;
- free chapters and subchapters;
- the WYSIWYG editor with Markdown, Mermaid and embedded OEA diagrams;
- the versions of a chapter;
- the tab "Documentation" in the entity details.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-071](../../../../requirements/user-stories/US-071-answer-arc42-question.md), [US-129](../../../../requirements/user-stories/US-129-create-document-item.md), [US-130](../../../../requirements/user-stories/US-130-document-item-nesting.md) |
| Requirements | [REQ-069](../../../../requirements/req/REQ-069-edit-arc42-documentation.md), [REQ-132](../../../../requirements/req/REQ-132-document-item-structure.md), [REQ-133](../../../../requirements/req/REQ-133-document-item-nesting.md), [REQ-068](../../../../requirements/req/REQ-068-arc42-wysiwyg-editor.md) (Markdown and Mermaid), [REQ-180](../../../../requirements/req/REQ-180-safe-rendering-user-content.md) |
| Use case | UC-09 |
| Business object | [document collection](../../../../business-objects/document-collection.md) |
| Screens | SCR-069 "Entity documentation" (new), SCR-012 "Entity details" (tab "Documentation") |
| Sprint / Milestone | S19 / Milestone 4 ([sprint plan](../../../../docs/sprint-plan.md)) |

## What Changes

**Owner decisions:**

- **2026-11-29:**
  - The documentation is stored in its own tables, apart from the entities.
  - A page per entity and collection edits it.
  - The entity details get a tab "Documentation" with the progress.
  - The documentation of an archived collection is read-only.
- **2026-12-05:**
  - **Cut:** S19 now has four changes:
    1. this change, the documentation in the repository with Markdown, Mermaid and OEA diagrams;
    2. change 3, `us-078-plantuml-drawio`, with PlantUML and Draw.io;
    3. change 4, `us-071-solution-documentation`, with the documentation in solutions.
  - **Free chapters:** the templates only seed the documentation. Every chapter can be renamed, moved and deleted, and further chapters and subchapters can be added, up to a depth of 5.
  - **A removed template** leaves its written chapter in place as an ordinary chapter with its last title.
  - **Permissions:** whoever may write the entity (`entity:write`) may write its documentation. `entity:read` reads it.
  - **Versions:** every save is audited, and the earlier versions of a chapter can be viewed and restored.

**The documentation of an entity:**

- **Starting a document.** An entity can be documented in every active collection assigned to its metatype or to one of its base types. Starting a document copies the templates as root chapters, with the title in the locale of the author.
- **Chapters.** A chapter has:
  - a title of 1–200 characters;
  - an optional alias, kebab-case of at most 60 characters, unique in the document ignoring case;
  - Markdown content of at most 100 000 characters;
  - a parent;
  - a position among its siblings.

  A document has at most 500 chapters and a depth of at most 5. Moves are checked for cycles. Deleting a chapter deletes its subchapters. The confirmation names how many subchapters are affected.
- **Guiding question.** A chapter seeded from a template shows the template's prompt in the reader's locale, as long as the template exists.
- **Progress.** The progress counts the chapters with content against all chapters, for example "3 / 12 written".
- **Versions.** Every save of a chapter writes a version holding the title, alias and content. The versions can be listed, viewed and restored. A restore writes a new version.
- **Read-only cases.** The documentation of an archived collection, or of a collection that is no longer offered for the metatype, stays readable and is read-only. It is marked with the reason.
- **Concurrency and audit.** Writes need `If-Match` and are audited. A deleted entity's documentation answers 404 and comes back with the entity.
- **Collection deletion.** The count of documented entities in change 1 now comes from the documents, so a collection with documentation can no longer be deleted.

**Editor and rendering:**

- **Editor.** The editor is TipTap (ADR-014) and stores Markdown. It has headings H1–H4, lists, tables, links, bold, italic, inline code and code blocks.
- **Mermaid.** A `mermaid` block renders as SVG in the client, with the security level `strict` and without init directives.
- **OEA diagrams.** An `oea-diagram` block holds the ID of a diagram. It renders that diagram read-only, with a link that opens it.
- **Other blocks.** A `plantuml` or `drawio` block stays a code block until change 3.
- **Sanitizing.** All output passes the allowlist sanitizer (REQ-180). On a rendering error the raw code is shown.

**Pages:**

- **SCR-069 "Entity documentation"** (`/entities/{id}/documentation/{collectionId}`). The left side holds the chapter tree. It reorders by drag and by Alt+Arrow keys and has "New chapter", "New subchapter", "Rename" and "Delete". The right side shows the chapter with its guiding question, the editor and "Versions".
- **The tab "Documentation"** in the entity details (SCR-012) lists the documents and the offered collections, each with its progress. "Open" leads to SCR-069, and "Start" is offered to holders of `entity:write`.

**Not in this change:**

- PlantUML and Draw.io (change 3);
- the documentation in solutions (change 4);
- the portal view (SCR-051);
- cross-references, entity mentions and spell checking (S20);
- export of the documentation.

## Capabilities

### New Capabilities

- `repository/entity-documentation`: documents and chapters of an entity, structure, versions, progress, read-only cases, permissions and audit, and the page SCR-069.
- `repository/documentation-rendering`: the editor and the rendering of Markdown, Mermaid and OEA diagram blocks, with the sanitizing.

### Modified Capabilities

- `metamodel/document-collections`: the deletion counts the documented entities from the documents.
- `repository/entity-details`: the modal gets the tab "Documentation".

## Impact

- **Contract:** the operations under `/entities/{id}/documentation` (design D2).
- **Database:** V56 adds `entity_documents`, `entity_document_chapters` and `entity_document_chapter_versions`.
- **Backend:**
  - the store, the endpoints and the audit;
  - the real `DocumentedEntityCounts`.
- **Frontend:**
  - SCR-069 with the chapter tree, the editor, the guiding question and the versions;
  - the tab "Documentation";
  - Mermaid rendering and the OEA diagram embedding;
  - the editor `UEditor` of Nuxt UI, which brings TipTap and `@tiptap/markdown`, and the new dependencies `mermaid` and `@tiptap/extension-table`.
- **Documentation:**
  - a manual page "Documenting entities" (en/de);
  - the business object document collection and `docs/data-model.puml`;
  - the audit catalog;
  - SCREENS.md;
  - REQ-068, REQ-069, REQ-132 and REQ-133, US-071, US-129 and US-130, and UC-09;
  - the sprint plan, with the cut into four changes.
