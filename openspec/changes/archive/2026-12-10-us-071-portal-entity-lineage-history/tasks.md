# Tasks

Depends on `us-071-portal-entity-view` and `us-071-portal-entity-documentation` (page SCR-051, `PortalEntities`, `PORTAL_ENTITY_LINK`, `portalTarget`).

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (D1):
  - add `getPortalEntityHistory`, `getPortalEntityVersion`, `comparePortalEntityVersions` and `queryPortalLineage` with `portal:read`, the path parameter `EntityDetailsIdParam`, the parameters and limits of their work-area counterparts and their answers;
  - `queryPortalLineage` is a `GET` with the query parameters `direction` (`LineageDirection`, default `both`) and `maxDepth` (1–100, default 50), and its 422 names `id` for a connection;
  - describe `openIssues` as always empty in the portal, and the override-read channels `portal-history` and `portal-lineage`;
  - update the tag `Portal`;
  - run the Redocly lint, `check_openapi_conventions.py`, `check_openapi_authorization.py` and its test, and regenerate the frontend types.

  Verification: the lint and the scripts pass; every new operation has `portal:read` and the tag `Portal`; no work-area operation changed.

## 2. Backend

- [x] 2.1 The history, version and lineage reads in `PortalEntities` and `PortalLineage`, the channel parameter of `EntityVersions` and `Lineages`, the shared mappings and the controller methods (D1, D2).

  Verification: integration tests per operation, each with 200 for `portal-reader`, 403 without `portal:read`, and 403 for a person with `entity:read` but without `portal:read`; entity ID 1 accepted, 0 → 400:
  - **history:**
    - 404 for an unknown and a deleted entity, also for a holder of `entity:restore`;
    - `openIssues` empty while a solution has an open issue on the entity;
    - page size 1 and 200 accepted, 0 and 201 → 400;
    - `from` equal to `to` accepted, `from` after `to` → 400 naming `from`;
    - `actorId` 1 accepted, 0 → 400; an `actorId` without versions gives an empty list;
    - a cursor of another query → 400 naming `cursor`;
    - a restricted field restricted, and left out with `hide`;
  - **version:** versions 1 and the last answered; last + 1 → 404; 0 → 400; a restricted value not returned; a deleted entity → 404 and no audit event, also with an override role;
  - **compare:** from 1 to last and from last − 1 to last answered; from last to last and from 0 → 400 naming `from`; to last + 1 → 404;
  - **override audit:** an override read through the portal (version and diff) writes one `property-override-access` event with `portal-history`; the work-area read still writes `history`; the history timeline writes none;
  - **lineage:**
    - `maxDepth` 1 and 100 accepted, 0 and 101 → 400, no `maxDepth` → 50;
    - each of the four directions accepted, no `direction` → `both`, an unknown `direction` → 400;
    - a connection → 422 naming `id`, an unknown and a deleted entity → 404, the incomplete lineage model → 422 naming `lineageModel`;
    - the transformation type restricted without the read role;
    - an override read writes the channel `portal-lineage`, while `queryLineage` still writes `lineage`.
- [x] 2.2 Cucumber feature `portal-entity-lineage-history.feature` with the backend scenarios of the delta spec.

  Verification: the feature passes in `mvn verify`.

## 3. Frontend

- [x] 3.1 Extract `EntityHistoryView.vue` from `EntityHistoryPage.vue` with an injectable `HistoryReader` and the `actions` flag (D3).

  Verification:
  - the existing SCR-026 tests and story pass unchanged;
  - with `actions` false there is no "Restore this version", no "Partially restore" and no open issues notice, and restore markers are shown.
- [x] 3.2 The injectable loader and the `portal` flag of `LineageView.vue` (D4).

  Verification:
  - the existing SCR-023 tests pass unchanged;
  - with the flag and `PORTAL_ENTITY_LINK` there is no "Show details", no "Show lineage from here" and no "Configure" link, and the injected loader is called instead of `queryLineage`;
  - with the flag a node is no button; a click on the name and Enter on the focused name open `/portal/entities/{id}`; an edge label opens the portal view of the connection.
- [x] 3.3 The tabs "History" and "Lineage" on `PortalEntityPage.vue`, the portal readers and loaders in `features/portal/api/portal.ts`, the `portalTarget` additions (D3, D4, D5), i18n en and de, and `test:csp` opening both tabs (canned answers).

  Verification: component tests:
  - "History" present for an element and a connection, "Lineage" for an element only;
  - the tab, filters, expanded version, direction and depth kept in the URL and restored from it; invalid values in the URL ignored; switching tabs removes the parameters of the other tab;
  - depth 1 and 100 accepted in the field, 0 and 101 not sent;
  - "No lineage for this entity" for an empty result, and "The data lineage is not configured" for 422 `LINEAGE_MODEL_INCOMPLETE`;
  - no request outside `/portal`, `/me` and `/i18n` on both tabs;
  - `portalTarget`:
    - sends a reader without `entity:read` from `/entities/7/history?from=%2Fcatalogs` to `/portal/entities/7?tab=history` without `from`, and from `/lineage?start=7&direction=upstream&depth=3&metatypes=x` to `/portal/entities/7?tab=lineage&direction=upstream&depth=3`;
    - sends from `/lineage?start=1` and leaves `/lineage` without `start`, `start=0` and `start=x` unchanged;
    - also redirects when the session loads after the first navigation;
    - leaves a reader with `entity:read` in the work area;
  - `test:csp` passes.
- [x] 3.4 Story SCR-051 gains "History" (a restored version, an expanded diff) and "Lineage" (a small graph); the SCREENS.md SCR-051 description names both tabs.

  Verification: `test:stories` passes including a11y; `check_screens.py` passes.

## 4. Documentation

- [x] 4.1 Update:
  - the manual en and de `usage/portal.md`: the tabs "History" and "Lineage", and `covers` US-098 and US-065;
  - the audit event catalog: the channels `portal-history` and `portal-lineage`;
  - US-071, US-098 and US-065: implementation notes;
  - the sprint plan status;
  - `requirements/traceability.md`.

  Verification: `check_manual.py`, `validate_links.py`, `generate_traceability.py --check` and markdownlint pass; the VitePress build passes.

## 5. Checks

- [x] 5.1 All local checks of AGENTS.md "Before Pushing" and of the CI job "Requirements completeness":
  - `openspec validate us-071-portal-entity-lineage-history --strict`;
  - backend `mvn verify`;
  - frontend unit tests, type check, build, `test:stories` and `test:csp`.

  Verification: all pass.
