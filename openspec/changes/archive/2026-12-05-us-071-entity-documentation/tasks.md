# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: the eleven operations of D2. Each has `x-oea-authorization` (`entity:read` for reads, `entity:write` for writes). Every write has `IfMatchRequiredHeader`, and the reads return an `ETag`. The schemas carry their limits:
  - `title` 1–200;
  - `alias` 1–60 with its pattern, nullable;
  - `content` ≤ 100 000;
  - `position` ≥ 0;
  - `locale` as the shared `DocumentLocaleQuery`, the entity ID as `EntityDetailsIdParam`;
  - the version paging with the shared `PageParam`, `PageSizeParam` (1–200) and `CursorParam`, and an envelope with `items`, `page` and `nextCursor`;
  - a `maxLength` on every request string.

  The enum `readOnlyReason` is `archived` or `not-assigned`. The new tag "Entity Documentation" is added to the top-level `tags`. Create, move and delete answer with the document and its `ETag` (delete with 200). The description of `getDocumentChapterVersion` says that `PUT` and `DELETE` answer 405 with `Allow: GET`; they are not declared as operations.

  Verification: Redocly, `check_openapi_authorization.py` and `test_check_openapi_authorization.py`, and `check_openapi_conventions.py` on the Redocly bundle.

## 2. Database and backend

- [x] 2.1 V56 (D1).

  Verification is the migration test:
  - the title: 1 and 200 characters accepted, 0 and 201 rejected;
  - the alias: null, 1 and 60 characters accepted, 0 and 61 characters and `A` rejected;
  - the content: 0 and 100 000 characters accepted, 100 001 rejected;
  - the position: 0 and 499 accepted, -1 and 500 rejected;
  - the unique alias ignoring case;
  - the unique position under one parent and at the root, and two siblings swapping their positions in one transaction accepted (deferred);
  - a parent from another document rejected by the composite FK;
  - a template linked twice in one document rejected;
  - deleting a template sets `template_id` to null and keeps the chapter;
  - deleting a collection with a document is refused by the FK.
- [x] 2.2 The store and the endpoints of D2 and D3, with the read-only cases of D5 and the audit of D6.

  Verification uses parameterized tests where possible.

  **Start and lists:**
  - a start seeds the 12 Arc42 templates in order, with German titles for `de`, English titles for `en`, and a label-less locale falling back to the base title;
  - a second start gives 409;
  - an archived collection gives 422, and so do one assigned to another metatype and an unknown one;
  - a collection assigned to a base type is offered for a subtype.

  **Limits on both sides:**
  - title 1 and 200 accepted, 0 and 201 rejected (400); a blank title rejected (422);
  - alias null, "a" and 60 characters accepted; "", 61 characters, "Context" and "a_b" rejected (400); an alias taken ignoring case gives 409;
  - content 100 000 accepted, 100 001 rejected;
  - the 500th chapter accepted, the 501st rejected (422);
  - a chapter at depth 5 accepted, at depth 6 rejected (422);
  - a move of a chapter with a subchapter to depth 4 accepted, so that the subchapter lies at depth 5, while a move to depth 5 is rejected;
  - a position of 0 and one equal to the number of siblings accepted, -1 rejected (400) and that number + 1 rejected (422).

  **Structure:**
  - a move under itself or under a descendant gives 422, and so does a parent from another document;
  - a delete removes the subchapters and their versions, audited with their number;
  - a template from `availableTemplates` can be added again, while one already linked gives 422 naming `templateId`;
  - a creation without a title and without a template gives 422 naming `title`;
  - create, move and delete answer with the document and its new `ETag`.

  **Versions:**
  - creation writes version 1;
  - two saves give versions 1 to 3, newest first;
  - paging with page size 1 and 200 accepted, 0 and 201 rejected, and a cursor of another chapter rejected with 400;
  - an unchanged save writes no version and audits nothing;
  - a restore writes a new version with the old text and the restored version in its audit;
  - a restore with an alias now taken gives 409;
  - `PUT` on a version gives 405.

  **Read-only:**
  - every write gives 409 naming `readOnlyReason` for an archived collection and for an unassigned one;
  - `archived` wins when both apply;
  - after an unarchive the document is writable again.

  **Guiding questions:**
  - the prompt is resolved in the requested locale;
  - after a template is removed, the chapter keeps its title and content and has no prompt.

  **Permissions and versions:**
  - every write gives 403 without `entity:write`;
  - reads work with `entity:read`, and give 401 without a session;
  - every write gives 428 without `If-Match` and 412 when stale;
  - create, move and delete raise the document version, and a save raises only the chapter version;
  - a deleted entity gives 404 and its documentation returns on restore;
  - an unsupported `locale` gives 400.

  **Audit:** the six events with their details and without content, and no audit for a rejected write.
- [x] 2.3 The real `DocumentedEntityCounts` (D9), with `NoDocumentedEntities` removed.

  Verification:
  - deleting a collection with 0 documented entities is accepted;
  - with 1 documented entity it is rejected with 422 naming 1;
  - with the only documented entity deleted it is rejected with 422 naming 1;
  - the list names the count.
- [x] 2.4 Cucumber `entity-documentation.feature`, on an instance of its own, covering:
  - US-071 AC1 to AC4 (AC5, the portal, is not part of this change);
  - US-129 AC1 to AC3;
  - US-130 AC1 to AC4, on the API level.

## 3. Frontend

- [x] 3.1 The shared Markdown renderer and the rendering of D7, with the `mermaid` dependency loaded lazily and the OEA diagram block. The dashboard text widget uses it without the diagram blocks. Then run `npm run build` and `generate_third_party_licenses.py`.

  Verification:
  - unit specs for the XSS corpus of REQ-180 AC1, in Markdown and in a `mermaid` block (no script, inert links, no `foreignObject`);
  - an init directive is ignored;
  - invalid Mermaid shows its code with an error mark;
  - `plantuml` and `drawio` blocks render as code;
  - an `oea-diagram` block with an unknown or deleted diagram shows "Diagram not available";
  - a `class` on `code` is kept for `language-mermaid` and dropped for `x onclick`, and a `data-oea-block` written in the Markdown source does not become a placeholder;
  - the existing `markdown.spec.ts` of the text widget passes unchanged;
  - `scripts/csp-smoke.mjs` (`npm run test:csp`) also opens SCR-069 with a `mermaid` block and an OEA diagram and reports no policy violation.
- [x] 3.2 The editor (D7): Nuxt UI's `UEditor` with `content-type="markdown"`, the new direct dependency `@tiptap/extension-table`, the code and preview toggle, and "Insert diagram".

  Verification:
  - unit specs for the Markdown round trip of headings, lists, a table, a link and code blocks with a language;
  - raw HTML stays text;
  - a `javascript:` link is not active.
- [x] 3.3 SCR-069 (D8) with its route, in en and de.

  Verification:
  - unit specs for the tree:
    - the order, indentation and open chapters;
    - reordering by drag and by Alt+Arrow keys, with the move payload;
    - "New subchapter" disabled at depth 5;
    - the delete confirmation naming the number of subchapters;
    - "New chapter" with the available templates;
  - unit specs for the guiding question, save, "Unsaved changes", the leave dialog, the 412 dialog with "Reload", the versions panel with "Restore this version", and the read-only state (reader, archived, not assigned);
  - stories `SCR-069-entity-documentation.stories.ts` with "Editor", "Reader", "ReadOnlyArchived" and "WithDiagrams" (Mermaid and an OEA diagram).
- [x] 3.4 The tab "Documentation" in the entity details modal (D8).

  Verification:
  - unit specs for the progress chip "3 / 12 written", "Open" closing the modal and opening SCR-069, and "Start" only with `entity:write`;
  - the tab is hidden for a connection, a proposed or deleted entity, in the state of a solution, and without a document or an offered collection;
  - the story of SCR-012 gets the tab.

## 4. Documentation

- [x] 4.1 The manual page `manual/usage/entity-documentation.md` (en) and its German counterpart, with the sidebar entries of both locales and a link from "Entity details". It covers:
  - starting a document;
  - chapters, nesting and the guiding questions;
  - the editor with Mermaid and OEA diagrams;
  - versions;
  - the read-only cases.
- [x] 4.2 The documents to update:
  - the business object document collection (documents, chapters, versions, the decisions of 2026-12-05) and `docs/data-model.puml`;
  - the audit catalog (the six events of D6);
  - SCREENS.md (SCR-069 new, SCR-012 with the tab);
  - REQ-069, realigned: documentation in tables of its own instead of answer entities, and the paths of D2;
  - REQ-132 and REQ-133, realigned: a title instead of a name, at most 500 chapters, the depth counted from 1, conflicts as 409;
  - REQ-068, noting that PlantUML follows in change 3;
  - US-071, US-129, US-130 and UC-09;
  - the sprint plan, with the S19 cut into four changes: `us-078-plantuml-drawio` and `us-071-solution-documentation` added, together with the owner decisions of 2026-12-05.

  Then run `generate_traceability.py`.

## 5. Checks

- [x] 5.1 All local checks:
  - the full backend verify;
  - in the frontend: unit tests, `vue-tsc --build`, the story tests, `npm run build` and `npm run test:csp`;
  - `openspec validate us-071-entity-documentation --strict` and `openspec validate --specs --strict`;
  - the links, screens, manual and traceability scripts;
  - the licence check (`generate_third_party_licenses.py --check`, with Mermaid and its dependencies added);
  - markdownlint on every changed Markdown file;
  - Redocly, `check_openapi_authorization.py` with its test, and `check_openapi_conventions.py`.
