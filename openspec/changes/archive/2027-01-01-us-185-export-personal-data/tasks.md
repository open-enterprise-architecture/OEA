# Tasks: US-185 Export the personal data of a person

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: four operations (D1) and the schema of the file (D2). Redocly lint, conventions, authorization check and its test

## 2. Backend

- [x] 2.1 Store and export (D2, D6): sections, references, one state, cursor. Tests: every section; offboarded; 2,001 events; time limit
- [x] 2.2 Completeness (D3). Test: every foreign key to `persons` is covered or excluded with a reason
- [x] 2.3 Secrets and others (D4). Tests: no stored secret or hash in the file; no name of another person anywhere except in free text
- [x] 2.4 Restricted values (D5). Tests: withheld, readable, override with its event
- [x] 2.5 Operations and limits (D1, D6, D7). Tests: each permission alone 403, unknown and service account 404, no person 404, own export without a role, system admin account 403; search 1, 2, 100 and 101 characters, 50 and 51 results; 10 and 11 exports; 2 and 3 at the same time; event without content

## 3. Frontend

- [x] 3.1 Export button with its messages, profile, page "Persons", menu, texts in both languages. Tests: download, 403, 404, 429, 503, failure; filter; search; without `audit:read`; without `person:manage`
- [x] 3.2 Stories SCR-075 and SCR-005

## 4. Documentation

- [x] 4.1 US-185 (`done`), REQ-189, UC-23 A10, Person, `docs/audit-event-catalog.md`, `docs/screens/SCREENS.md`, `docs/sprint-plan.md`, traceability
- [x] 4.2 Manual en/de: persons, profile, audit log

## 5. Verification

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, unit, story and browser tests, `openspec validate us-185-export-personal-data --strict`
