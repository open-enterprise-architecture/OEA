# Tasks: US-069 Capture an entity in the catalog

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `createEntity` with `EntityCreate` and `EntityCreated`, parameters of `searchEntities`, `missingConnections`. Verification: lint, conventions, authorization check

## 2. Backend

- [x] 2.1 Creation (D1). Tests: with and without connections, both directions, missing value and connection, faulty connection, name 255/256, description 2000/2001, connections 20/21, 403 without `entity:write` and for a scoping type, audit with one batch ID
- [x] 2.2 Candidates and exact name (D2). Tests: subtypes, any type, unknown rule, rule with metatype, exact against contains
- [x] 2.3 `missingConnections` in both details (D6). Tests: missing, fulfilled, deleted

## 3. Frontend

- [x] 3.1 Draft, row and panel of the catalog (D3 to D5). Tests: plus icon by permission and kind of catalog, Tab order, missing entries, save with Enter and "Save", discard, same name, rejection, saved outside the filter, unsaved question
- [x] 3.2 Missing connection in the properties panel and the panel of the canvas (D6). Tests: add, rejection, reader, solution, held-back input
- [x] 3.3 Stories of SCR-020 and SCR-021

## 4. Documentation

- [x] 4.1 US-069, REQ-066, UC-06, SCREENS.md, sprint plan, manual in English and German, traceability

## 5. Checks

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, frontend unit and story tests
