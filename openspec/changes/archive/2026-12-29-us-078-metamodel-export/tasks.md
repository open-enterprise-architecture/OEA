# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (design D7): implement `exportMetamodelPackage` (remove `x-oea-status: planned` and 501; `format`, `content`; `Content-Disposition`, `Cache-Control`; `application/yaml` and `application/json` as binary with `contentSchema`; 400/401/403/429 as `application/problem+json`), schema `MetamodelExport` with its parts and `MetamodelExportViewpoint`, strings with `maxLength`. Verification: Redocly lint without unused components, `check_openapi_conventions.py`, `check_openapi_authorization.py` and its test

## 2. Backend

- [x] 2.1 Read methods in `core/metamodel` for what the stores do not return yet (origin of categories, enum values and layers, labels by scope, default values of mappings, translations of document collections, last version of each package); tests of the stores
- [x] 2.2 `MetamodelExporter` in `app/metamodel` (design D2–D4, D6): one `REPEATABLE READ` read-only transaction, only the instance configuration, both contents, order, `packages`, `packageAdditions`, audit with `appendIndependently` before the file. Tests: every scenario of "Complete content with origin", "Additions to packages", "Own content only", "Comparable files", "Audited export"; mapping entries dated yesterday, today and tomorrow are all exported; a retired property is left out and a continuum part naming it is unset, an active one is exported; a type of a solution extension is left out, an instance type is exported; every reference is resolved in the file, in `packages` or as built-in, for all shipped packages together
- [x] 2.3 `build-info` goal of the `spring-boot-maven-plugin`; controller in `api/metamodel` with file name, headers, YAML comment and both writers. Tests: YAML equals JSON; texts `No`, `1.0`, `2026-01-01`, `#`, quotes, line breaks and umlauts are read back as texts; the file name date in UTC: an export at 2026-12-29T23:59:59Z is named `…-2026-12-29`, one at 2026-12-30T00:00:00Z `…-2026-12-30`; formats `yaml`, `json` and no format (YAML) accepted, `xml`, `YAML` and an empty value rejected with 400; contents `all`, `organization` and no content (all) accepted, `own` rejected with 400; 400 as `application/problem+json` also with `Accept: application/yaml`; 401, 403; locked metamodel; audit failure sends no file; `POST /metamodel/import` refuses the JSON file with 422
- [x] 2.4 Cucumber feature of the export (positive and without permission)

## 3. Frontend

- [x] 3.1 Shared download helper in `shared/` (`filenameOf` and the temporary link out of `continuum.ts` and `ExportMenu.vue`), used by both; the tests of SCR-036 stay green
- [x] 3.2 Tab "Export" on SCR-030 (design D8), `en.json`, `de.json`. Tests: preselection, each choice sent, file name shown, 429, other failure, unreachable backend, hidden without `metamodel:write`, shown for a locked metamodel
- [x] 3.3 Story of SCR-030 with the tab and accessibility test

## 4. Documentation

- [x] 4.1 REQ-058 0.2.0 (own format, contents instead of `includeBuiltins`, order of the keys, instance slug, collections, additions, viewpoints, settings left out), US-078 `in-progress` with the implementation and AC "re-importable" open for US-033 (design D10), traceability
- [x] 4.2 REQ-033 and US-033: owner decision of 2026-12-29 that own content of an export is editable in the target and content of packages stays read-only; the import reads `MetamodelExport`
- [x] 4.3 ADR-026 §9 (export format next to the package format), `docs/audit-event-catalog.md` (`metamodel.exported`), SCREENS.md (SCR-030), sprint plan S26 (own export format)
- [x] 4.4 User manual en and de: section on exporting the metamodel, story coverage

## 5. Verification

- [x] 5.1 All gates of AGENTS.md locally
- [x] 5.2 Test instances release idle database connections (`OeaApplications`): the instance of the new Cucumber feature exceeded the 200 connection slots of the test server; measured peak of the full run afterwards: 57
