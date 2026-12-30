# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (design D1, D2, D3): the three operations, schemas of the file and the preview, 409 `viewpoint-name-taken` with `suggestedName`, code `UNKNOWN_TYPE`. Verification: Redocly lint, `check_openapi_conventions.py`, `check_openapi_authorization.py` and its test

## 2. Backend

- [x] 2.1 Export (D1, D5). Tests: every scenario of "Download of a viewpoint"; YAML equals JSON; every field present in the file; file name from accents, a name of only other characters (ID), 60 characters kept and 61 cut; no person in the file; audit failure sends no file
- [x] 2.2 Reading (D2). Tests: every scenario of "Safe reading of a viewpoint file"; format version 1.0 and 2.0, 1000 metatypes read and 1001 rejected, 500 and 501 type IDs per kind, 1000 and 1001 mappings and sizes, 100 and 101 errors; a duplicate metatype is rejected; a file of exactly the maximum size and one byte more on both paths; a metatype entry whose kind contradicts its use is rejected; the metamodel import names the viewpoint import in its rejection of this file
- [x] 2.3 Matching and preview (D3). Tests: every scenario of "Types of the file are found in the instance" and the preview scenarios of "Conflict with an existing viewpoint"; ID before name; two types of the file with one target; a type of a solution extension is missing; a name compared stripped and regardless of case; ID held by a package viewpoint; the preview writes no row and no event
- [x] 2.4 Union shared with the metamodel import (D4); the tests of US-033 pass unchanged
- [x] 2.5 Import (D4, D5). Tests: every scenario of "Import as an own viewpoint", "Conflict with an existing viewpoint", "Overwriting keeps what only the instance has" and "Audited exchange of viewpoints"; name of 255 characters accepted and of 256 rejected; proposed name for 251 and 255 characters; union of 500 and 501 types, 1000 and 1001 mappings; unchanged overwrite (no event); overwriting a package viewpoint 422; name of a third viewpoint 409; parts that do not fit the mode (422, not audited); principal without a person 403; two concurrent imports of one file give one viewpoint and one 409 with `viewpoint.import-rejected`; a concurrent name (`DuplicateKeyException`) gives 409 and the rejection event, without waiting on the audit chain
- [x] 2.6 Cucumber feature: AC1–AC5 of US-079, missing type, without permission

## 3. Frontend

- [x] 3.1 API client, export menu and import dialog on SCR-031 (D6), `en.json`, `de.json`. Tests: every scenario of "Exchange on SCR-031"; identical viewpoint; package viewpoint offers only another name; errors with line, 413, 429, unreachable backend; name field empty disables, 1 and 255 characters enable, 256 cannot be entered; keyboard operation
- [x] 3.2 Stories of SCR-031 with the export menu, the preview with a conflict and with missing types, with the accessibility test; `docs/screens/SCREENS.md`

## 4. Wrap-up

- [x] 4.1 REQ-059 (file format, operations, AC5, AC6 dropped, status), US-079, UC-12 A3 and A4, `business-objects/viewpoint.md` (BR-08, BR-10, import as an own viewpoint), `docs/audit-event-catalog.md` (`viewpoint.exported`, `viewpoint.imported`, `viewpoint.import-rejected`; the import note at `viewpoint.created`/`updated`), `docs/sprint-plan.md` if it names the state
- [x] 4.2 User manual en and de: exporting and importing a viewpoint
- [x] 4.3 `generate_traceability.py`, `validate_links.py` and all gates of AGENTS.md locally
