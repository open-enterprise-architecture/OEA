# Tasks

## 1. Rule and contract

- [x] 1.1 ADR-052 "Optimistic locking on shared mutable resources" (D1), written by the solution architect; ADR-013 and ADR-016 reference it, and the ADR index lists it.
- [x] 1.2 `api/openapi.yaml` (D1 to D5):
  - `IfMatchRequiredHeader`, 412 and 428 on the 30 `PUT`, `PATCH` and `DELETE` and the 6 `POST` operations of D2 and on the 14 metamodel operations of D4;
  - `version` (integer, minimum 1, `readOnly` in schemas that are also request bodies) in the schemas named in D2, and the `ETag` header on every response that represents exactly one versioned resource, the two array resources included;
  - `IfMatchHeader` removed; the description of `IfMatchRequiredHeader`, `PreconditionFailed` and `PreconditionRequired` states the accepted form and the order of D3.
- [x] 1.3 `check_openapi_conventions.py` enforces D1 and skips `/me/` and planned operations; its test covers a passing and a failing `PUT`, `PATCH` and `DELETE`, an operation with `IfMatchRequiredHeader` but without 428, an operation with an optional `If-Match`, a `/me/` path and a planned operation.

  Verification: Redocly, `check_openapi_authorization.py` with its test, `check_openapi_conventions.py` with its test.

## 2. Database and backend

- [x] 2.1 V60 (D2): the version columns, default 1, `check (version >= 1)`, and `metamodel_label_versions` with the four locales.

  Verification is a migration test: existing rows have version 1; version 0 is rejected and version 1 accepted; the label table has exactly the rows `de`, `en`, `fr`, `it`.
- [x] 2.2 One `If-Match` parser and one problem mapping in the API layer (D3), replacing the copies in `DashboardController`, `DiagramController`, `EntityHistoryController` and `MetamodelController`.

  Verification is a parameterized unit test of the parser: `"1"` and `"2147483647"` are accepted; `"0"`, `"2147483648"`, `"03"`, `*`, `W/"3"`, `"3", "4"`, `3` and an empty value are rejected (412, the empty value 428).
- [x] 2.3 The version checks, increments and responses (D2, D3) for every operation of D2 and D4, including the side effects that raise a version (the plateaus that follow a go-live, delta values changed by a metamodel decision, label versions raised by a package import).

  Verification is parameterized integration tests over the operations:
  - a matching `If-Match` changes the resource, and the response carries the version plus one in the body (or, for the two array resources, only) as `ETag`;
  - a stale version gives 412 `stale-version` with `currentVersion`, a missing header 428, `*` 412; each changes nothing and is not audited;
  - `If-Match: "1"` on a new resource is accepted and `"0"` gives 412;
  - without the conditional permission (a shared catalog without `catalog:manage`) the answer is 403 even with a stale version; a missing resource with a present header is 404;
  - two writes with the same version in parallel: exactly one succeeds;
  - the renumbering of siblings by a tree move does not raise their versions; adding a tree entry does not raise the folder's version;
  - `/me/preferences` and `/me/second-factors/{credentialId}` still work without `If-Match`;
  - the metamodel operations without `If-Match` give 428 (the existing tests of "Write without If-Match" are changed).
- [x] 2.4 Cucumber (`backend/src/test/resources/features/platform/optimistic-locking.feature`): two architects editing the same delta, the plateau go-live with a stale version, and a script without `If-Match`; the existing `features/metamodel/optimistic-locking.feature` changes "Write without If-Match" to 428.

## 3. Frontend

- [x] 3.1 The API modules of D6 send `If-Match` on every operation of D2 and D4 and return the new version; the version parameter is required.

  Verification is unit specs per module: the header carries the version read, the new version is taken from the body, or from the `ETag` for property visibility and labels.
- [x] 3.2 `StaleVersionNotice` and the screens of D6: on 412 they show "Changed by someone else meanwhile" with "Reload" and keep the input; the texts in `en.json` and `de.json`; the stories of the affected screens get a stale-version state.

  Verification is unit specs: a 412 shows the notice and keeps the input, "Reload" loads the current version and the next save sends it; a 428 shows the generic error; a tree move rejected with 412 reloads the tree.

## 4. Documentation

- [x] 4.1 The manual (en/de): the API examples that write these resources send `If-Match`, the page "Using the API" explains the version round trip, 412 and 428, and the screens name the conflict notice. Run the VitePress build. Never write a bare `<placeholder>` in prose.
- [x] 4.2 `docs/data-model.puml` and the business objects of the versioned resources (`plateau.md`, `catalog.md`, `tree-node.md`, `person.md`, `idp-group-mapping.md`, `auth-provider.md`, `system-settings.md`; the solution delta and the visibility settings where they are described); the review finding API-2 marked as resolved; SCREENS.md for the screens of D6 that gain the conflict notice.

## 5. Checks

- [x] 5.1 All local checks:
  - the full backend verify;
  - in the frontend: unit tests, `vue-tsc --build` as in CI without `components.d.ts` and `auto-imports.d.ts`, the story tests and `npm run build`;
  - the manual: the VitePress build and `check_manual.py`;
  - `openspec validate api-2-if-match-shared-resources --strict` and `openspec validate --specs --strict`;
  - the links, screens and traceability scripts;
  - markdownlint on every changed Markdown file;
  - Redocly and the contract checks;
  - `python3 scripts/sync_agent_config.py --check`.
