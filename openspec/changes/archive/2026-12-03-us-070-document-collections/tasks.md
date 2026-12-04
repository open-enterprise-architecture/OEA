# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: the nine operations of D2 with `x-oea-authorization`, `IfMatchRequiredHeader` on PUT and DELETE, the problem types of D2 and the schemas with their limits (`name` 1–200, `description` ≤ 2000, `metatypeIds` ≤ 200, `chapters` ≤ 100, `chapterId` 1–60 with its pattern, `title` 1–200, `prompt` ≤ 2000, `locale` enum); `documentedEntityCount`, `archived`, `archivedAt` and `baseLocale` in the read model; `includeArchived` on the list; the kind `document-collection` in the metamodel changes.

  Verification: Redocly, `check_openapi_authorization.py` and `test_check_openapi_authorization.py`.

## 2. Database and backend

- [x] 2.1 V55 (D1, D3: the three tables with `archived_at` and `archived_by`, and the widened `i18n_entries` checks).

  Verification: the migration test, including a label value of 200 characters accepted and 201 rejected for `title`, 2000 accepted and 2001 rejected for `prompt`.
- [x] 2.2 The store and the endpoints of D2, with the audit of D5.

  Verification, parameterized where possible:
  - create, read, update and delete; a write that changes nothing keeps the version;
  - the filter `metatypeId` with a subtype;
  - the limits on both sides:
    - name 1 and 200 accepted, 0 and 201 rejected (400); a blank name rejected (422);
    - description 2000 accepted, 2001 rejected;
    - `chapterId` "a" and 60 characters accepted; 61, "Glossary" and "a_b" rejected;
    - title 1 and 200 accepted, 0 and 201 rejected;
    - prompt 2000 accepted, 2001 rejected;
    - 100 templates accepted, 101 rejected;
    - 200 metatypes accepted, 201 rejected;
    - the 50th collection accepted, the 51st rejected (422), with archived collections counted;
    - deleting with 0 documented entities accepted, with 1 rejected (422 naming `documentedEntityCount`, nothing deleted); the count port is stubbed with 1 in a unit test until change 2;
  - the error codes:
    - 409 `name-taken` for a name taken ignoring case;
    - 422 naming `metatypeIds` for a connection metatype, an unknown ID and a metatype of a solution extension;
    - 422 naming `chapters/{index}/chapterId` for a duplicate;
    - 400 for an unsupported `locale`;
  - permissions and versions:
    - 403 for every write without `metamodel:write`; reading with `entity:read`; 401 without a session;
    - 412, 428 and 403 `metamodel-locked` for PUT, DELETE, archive and unarchive, and `metamodel-locked` for POST and the import;
  - the order is kept as sent, and a template with a kept `chapterId` keeps its UUID and its labels across a reorder;
  - deleting a metatype removes its assignment;
  - deleting a collection or a template removes its labels, and the orphan sweep keeps the labels of existing collections;
  - the audit with the changed fields, and no audit for a rejected write.
- [x] 2.3 Archiving (D2, D7).

  Verification:
  - archive and unarchive raise the version and audit `-archived` and `-unarchived`;
  - an archived collection is left out of the list without `includeArchived=true`, and of the `metatypeId` filter even with it;
  - 409 for a PUT on an archived collection, for archiving an archived and for unarchiving an active one;
  - an archived collection without documentation can be deleted;
  - a name taken by an archived collection gives 409 `name-taken`.
- [x] 2.4 Texts per locale (D3).

  Verification:
  - a write in the base locale changes the columns, a write in another locale only labels;
  - a text equal to the base text removes the label;
  - a read without `locale` returns the base texts.
- [x] 2.5 The Arc42 template (D4).

  Verification:
  - an import in en and in de, read back in both locales;
  - a second and a third import give "(2)" and "(3)";
  - an import as the 51st collection gives 422;
  - an unknown template gives 404;
  - the import gives 403 without `metamodel:write`;
  - the audit `cause: template-import`;
  - every chapter has an OEA prompt of 1–2000 characters in en and de, and the description names arc42 as the source.
- [x] 2.6 Cucumber `document-collections.feature`, on an instance of its own: US-070 AC1 to AC3 (AC1 up to the stored assignment; the tab follows in change 2).

## 3. Frontend

- [x] 3.1 The section "Document collections" on SCR-030 (D6), in en and de.

  Verification:
  - unit specs for reordering by drag and by keyboard, the payload with `locale`, the 412 dialog and the read-only state;
  - unit specs for "Show archived", "Archive" and "Unarchive", and "Delete" enabled with 0 and disabled with 1 documented entity;
  - stories `DocumentCollections` (editor) and `DocumentCollectionsReader` in `SCR-030-metamodel-configuration.stories.ts`.

## 4. Documentation

- [x] 4.1 The manual page "Editing the metamodel" (en/de), section "Document collections", with the arc42 source note of D4.
- [x] 4.2 The documents to update:
  - the business object document collection (the tables, an empty assignment meaning no type, the decisions of 2026-11-29) and `docs/data-model.puml`;
  - the audit catalog (`created`, `updated`, `deleted`, `archived`, `unarchived`);
  - SCREENS.md (SCR-030);
  - REQ-067 (AC1 to AC4 realigned to the contract; AC5 realigned to the owner decision: a collection with documentation is rejected with 422 naming the number and can be archived, its documentation staying readable), US-070 and UC-09;
  - the sprint plan, with the S19 cut into `us-070-document-collections` and `us-071-entity-documentation`.

  Then run `generate_traceability.py`.

## 5. Checks

- [x] 5.1 All local checks:
  - the full backend verify;
  - in the frontend: unit tests, `vue-tsc --build` and story tests;
  - `openspec validate us-070-document-collections --strict` and `openspec validate --specs --strict`;
  - the links, screens, manual and traceability scripts;
  - the licence check (`generate_third_party_licenses.py --check`, unchanged by this change);
  - markdownlint on every changed Markdown file;
  - Redocly.
