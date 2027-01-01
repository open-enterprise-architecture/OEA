# Tasks: US-186 Release the repository for the web portal

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: two operations, the schema, the description of `getPortalDiagramView` (D1, D3). Redocly lint, conventions, authorization check and its test

## 2. Backend

- [x] 2.1 Setting with columns, store, service, audit (D1, D5). Tests: defaults; change with old and new values; write without a change; 412, 428, 400 with a missing switch, 403
- [x] 2.2 Gate of the portal services (D2). Tests: every operation found by reflection reads nothing; through the API with and without the release, for a reader of the portal and of the work area
- [x] 2.3 Notes (D3). Tests: left out by default, shown after the release, unchanged in the work area
- [x] 2.4 Live events and presence (D4). Tests: a holder of `portal:read` alone with and without the release, a holder of `entity:read` unchanged

## 3. Frontend

- [x] 3.1 Section on SCR-038, hints of the empty lists, home page follows `access_changed`. Tests: defaults, save, notes disabled, 412, failure, unsaved input
- [x] 3.2 Story SCR-038

## 4. Documentation

- [x] 4.1 REQ-242, US-186 (`done`), US-187, US-188, REQ-229, UC-06, data model, `docs/audit-event-catalog.md`, `docs/screens/SCREENS.md`, `docs/sprint-plan.md`, traceability
- [x] 4.2 Manual en/de: new page "Web portal", portal, diagrams

## 5. Verification

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, unit and story tests, `openspec validate us-186-portal-release --strict`
