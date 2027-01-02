# Tasks: US-191 Administer persons and their access

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `getPersonAccess`, `listPersonLinkCandidates`, schema `PersonAccess` (D1, D2). Redocly lint, conventions, authorization check and its test

## 2. Backend

- [x] 2.1 Access of a person (D1). Tests: own, temporary and no password; second factors; session open, expired and idle; assignment granted, expired and revoked; reset restricted or not; element by hand, by mapping, deleted; 403; 404 for a service account and an unknown ID
- [x] 2.2 Search of elements to link (D2). Tests: active and free only, subtype, other metatype; 1, 2, 100 and 101 characters; 50 and 51 results; literal `%`; 403

## 3. Frontend

- [x] 3.1 API module, messages, "New person" and links in the list. Tests: created; address taken; name of 200 and 201 characters; without permission
- [x] 3.2 Page of a person with its sections and dialogs (D3 to D7). Tests: every scenario of the spec; subject of 255 and 256 characters, reason of 500 and 501; 412 with reload; own person; refresh when shown
- [x] 3.3 Stories SCR-075 and SCR-076, route, titles in both languages

## 4. Documentation

- [x] 4.1 US-191 (`done`), REQ-245, UC-23, `docs/screens/SCREENS.md`, `docs/sprint-plan.md`, traceability; US-194, US-195, REQ-246, UC-03 (owner decision 2027-01-02)
- [x] 4.2 Manual en/de: persons, identity providers; walkthrough with the page of a person

## 5. Verification

- [x] 5.1 All gates of AGENTS.md "Before Pushing", backend `verify`, unit, story and browser tests, `openspec validate us-191-administer-persons --strict`
