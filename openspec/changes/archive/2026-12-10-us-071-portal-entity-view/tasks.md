# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (D1): `getPortalEntityDetail` loses `x-oea-status: planned` and `501`, answers `EntityDetails` with `EntityDetailsIdParam`, 400, 404 and 429; `EntityDetails` gains the required `changedAt`; the new `listPortalEntityConnections` with `portal:read` and the parameters, limits and answers of `listEntityConnections` without `solutionId`; `EntityDetail` stays (planned create and replace operations); the tag `Portal` names SCR-051 as implemented. Redocly lint, `check_openapi_conventions.py`, `check_openapi_authorization.py` and its test; regenerate the frontend types.

  Verification: lint and the scripts pass; both operations have `portal:read`; no other work-area operation changed.

## 2. Backend

- [x] 2.1 `EntityViews` reach parameter for `details` and `connections`, `changedAt` in the details, `PortalEntities`, the mapping shared with `EntityDetailsController`, and the controller methods (D1, D2).

  Verification: integration tests for both operations: 200 for `portal-reader`, 403 without `portal:read`; 404 for an unknown and a deleted entity, also for a holder of `entity:restore`; entity ID 0 → 400 and 1 → answered (parameterized over both operations); a `role-restricted` value is redacted for `portal-reader` and present for its read role; a connection-scoped value only in the reader's scope; an override role read writes one `property-override-access` with channel `portal-entity-details`, no other read is audited and a 404 writes nothing; `changedAt` is the time of the current version (also in `getEntityDetails`); connections: page size 1 and 200 accepted, 0 and 201 → 400, page 0 accepted and -1 → 400, missing `metatypeId` or `direction` → 400, an element metatype → 422, a foreign cursor → 400.
- [x] 2.2 Cucumber feature `portal-entity-view.feature` with the backend scenarios of the delta specs.

  Verification: the feature passes in `mvn verify`.

## 3. Frontend

- [x] 3.1 The injection key `PORTAL_ENTITY_LINK` in `EntityName` (D3).

  Verification: the existing `EntityName` tests pass unchanged; with the key a name links to `/portal/entities/{id}` and has no "Show details", without it it behaves as before.
- [x] 3.2 `PortalEntityPage.vue` with the tabs as an extendable list, the route (D3, D5); i18n en/de; `test:csp` opens the page (canned answers).

  Verification: component tests: header with name, metatype, version and last change; the overview without redacted values and without "Incomplete"; no edit action anywhere; "Open in App" only with `entity:read`; a connection entity shows source and target as links; connections grouped from `connectionCounts`, the first page of 50, "Load more" and the link to the other end; the tab kept in the URL and restored from it; 404 shows the notice with the link to the portal; a reader without `entity:read` stays in the portal; `test:csp` passes.
- [x] 3.3 Links from `PortalCatalogPage.vue` and `PortalDashboardPage.vue` (D4).

  Verification: component tests: an entity name in a catalog row and a joined entity name link to the portal view; "Back" restores page and sort; the name in a table widget links to the portal view; in the work area the same names still open SCR-012.
- [x] 3.4 Story SCR-051 (Overview, Connections, Connection entity, NotFound); SCREENS.md entry SCR-051 (`implemented`, a description of the view, the legacy SVGs `entity-detail-light.svg` and `entity-detail-dark.svg` deleted and replaced by the generated images as AGENTS.md "On Screen Changes" says); SCR-050 and SCR-053 name the links.

  Verification: `test:stories` passes including a11y; `check_screens.py` passes.

## 4. Documentation

- [x] 4.1 Manual en and de `usage/portal.md` (the entity view, its tabs, how to reach it; `covers` SCR-051); the sprint plan status of change 4; `requirements/traceability.md` if a requirement artifact changed.

  Verification: `check_manual.py`, `validate_links.py`, `generate_traceability.py --check`, markdownlint pass; the VitePress build passes.

## 5. Checks

- [x] 5.1 All local checks of AGENTS.md "Before Pushing" and of the CI job "Requirements completeness"; `openspec validate us-071-portal-entity-view --strict`; backend `mvn verify`; frontend unit tests, type check, build, `test:stories`, `test:csp`.

  Verification: all pass.
