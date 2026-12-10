# Tasks

Depends on `us-071-portal-entity-view` (page SCR-051, `PortalEntities`, `PORTAL_ENTITY_LINK`).

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (D1): `listPortalEntityDocuments`, `getPortalEntityDocument`, `getPortalDocumentChapter` and `resolvePortalEntityNames` (`POST /portal/entity-names`, new schema `PortalEntityNameQuery` with `ids` and `deltaIds`, each `maxItems: 200`) with `portal:read`, the parameters and limits of their work-area counterparts and their answers; `getPortalDiagramView` loses `x-oea-status: planned` and `501`, answers `DiagramView` without `ETag`, 400, 404 and 429, and its description names the embedded diagrams of SCR-051; `getRenderingCapabilities` and `renderPlantuml` get `anyOfPermissions: [entity:read, portal:read]` and their descriptions say so; the tag `Portal` is updated. Redocly lint, `check_openapi_conventions.py`, `check_openapi_authorization.py` and its test; regenerate the frontend types.

  Verification: lint and the scripts pass; every new operation has `portal:read`; no other work-area operation changed.

## 2. Backend

- [x] 2.1 The documentation and name reads in `PortalEntities`, `PortalDiagrams`, the mappings shared with `EntityDocumentationController` and `DiagramController`, and the controller methods (D1, D2).

  Verification: integration tests per operation: 200 for `portal-reader`, 403 without `portal:read`; documents: 404 for an unknown and a deleted entity, entity ID 0 → 400 and 1 → answered, `offered`, `availableTemplates` and `revisedIn` empty while a solution revises the document, no `ETag`, unknown collection or chapter → 404, a chapter of another document → 404, `locale` `fr` accepted and `xx` → 400; names: 1 and 200 IDs accepted, 0 and 201 IDs → 400, ID 2147483647 accepted and 0 → 400, a deleted entity and a delta that has not gone live left out, no proposed name returned; diagram: an unknown and a deleted diagram → 404, an ID that is no UUID → 400, a shape of a deleted entity and an edge of a deleted connection left out, `collection` false for a reader without the read role and true with it, no `ETag`, nothing audited; `renderPlantuml` and `getRenderingCapabilities`: 200 for `portal-reader`, 403 for a person with neither `entity:read` nor `portal:read`, the source of 100,000 characters accepted and of 100,001 rejected also for `portal-reader`.
- [x] 2.2 Cucumber feature `portal-entity-documentation.feature` with the backend scenarios of the delta spec.

  Verification: the feature passes in `mvn verify`.

## 3. Frontend

- [x] 3.1 The `portal` documentation adapter, the injectable mention resolver, `PORTAL_ENTITY_LINK` in `EntityMention`, the injectable loader of `OeaDiagramBlock` (D3, D4).

  Verification: the existing SCR-069, chapter editor, mention and `OeaDiagramBlock` tests pass unchanged; a test renders a chapter with Mermaid, PlantUML, a Draw.io block, a chapter reference, a mention and an OEA diagram block through the portal adapter and fails on any request outside `/portal/**` and `/rendering/**`; the mention links to `/portal/entities/{id}` with the key and opens SCR-012 without it; the Draw.io block has no "Open in Draw.io"; the OEA diagram block has no "Open diagram" and shows "Diagram not available" for a 404.
- [x] 3.2 `DiagramCanvas` prop `interactive` (D4).

  Verification: the existing canvas tests pass unchanged; with `interactive` false: a click and a keyboard selection select nothing, no details panel, connection panel, context menu or "Show children" opens, no incomplete or conflict marker, pan, zoom and "Fit" work, and no request is sent (also for a BPMN diagram with assignments).
- [x] 3.3 The tab "Documentation" on `PortalEntityPage.vue` and `portalTarget` (D3, D5); i18n en/de; `test:csp` opens the tab with a chapter holding a Draw.io and an OEA diagram block (canned answers).

  Verification: component tests: the tab absent without documents and for a connection; documents listed, chapter tree read-only, the selected chapter rendered; tab, document and chapter kept in the URL and restored from it; a chapter reference selects its chapter; `portalTarget` sends a reader without `entity:read` from `/entities/7/documentation/{collectionId}` to the portal view and leaves a reader with `entity:read` there; `test:csp` passes.
- [x] 3.4 Story SCR-051 gains "Documentation" with a rendered chapter (Mermaid, PlantUML, an embedded OEA diagram, a mention); SCREENS.md SCR-051 description names the tab.

  Verification: `test:stories` passes including a11y; `check_screens.py` passes.

## 4. Documentation

- [x] 4.1 Manual en and de `usage/portal.md` (the tab "Documentation", embedded diagrams with pan and zoom, mentions; `covers` US-071 and US-072); US-071 AC5 and US-072 AC5 (implementation notes, status); REQ-068 AC7 and REQ-069 AC7 notes; the sprint plan status; `requirements/traceability.md`.

  Verification: `check_manual.py`, `validate_links.py`, `generate_traceability.py --check`, markdownlint pass; the VitePress build passes.

## 5. Checks

- [x] 5.1 All local checks of AGENTS.md "Before Pushing" and of the CI job "Requirements completeness"; `openspec validate us-071-portal-entity-documentation --strict`; backend `mvn verify`; frontend unit tests, type check, build, `test:stories`, `test:csp`.

  Verification: all pass.
