# Tasks: US-189 Mandatory connections in the metamodel

## 1. Contract and schema

- [x] 1.1 `api/openapi.yaml`: operations, `MetatypeDetail`, metamodel file, data problem, descriptions of the writes and the deletion. Redocly lint, conventions, authorization check and its test
- [x] 1.2 Table `metatype_mandatory_connections` in `V1__schema.sql`; `docs/data-model.puml`

## 2. Backend

- [x] 2.1 Define and remove rules (D1, D2, D8). Tests: 20 rules accepted and the 21st rejected; duplicate also in a base type; subtypes; wrong kinds; not allowed ends; 403, lock mode, 412, 428; later change of the connection type; deletion of named types; audit
- [x] 2.2 Check after a write (D3, D4). Tests: batch with one and with no connection, faulty connection, mutual need, chain of entities, atomic, dry run, upsert of an existing entity; single change; diagram save with and without the connection; canvas, restore, go-live stay lenient
- [x] 2.3 Deletion (D5). Tests: one of two and the last, domain with and without other domains, the entity itself, replacement in one save, cleared parent, preview, go-live
- [x] 2.4 Marking in details, diagram and message log (D6)
- [x] 2.5 Metamodel file (D7). Tests: export and import into another instance, unchanged, missing type

## 3. Frontend

- [x] 3.1 Section and dialog on the metamodel page, entry kind of the import, message log. Unit tests, story with light and dark image

## 4. Documentation

- [x] 4.1 US-189, REQ-243, UC-04, metamodel configuration, audit event catalog, SCREENS.md, manual en/de, sprint plan, traceability

## 5. Verification

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, `openspec validate us-189-mandatory-connections --strict`
