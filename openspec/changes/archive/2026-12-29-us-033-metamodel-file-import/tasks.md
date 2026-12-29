# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (design D8): `previewMetamodelFile`, `importMetamodelFile`, their schemas and problem responses, the order of the answers 401, 413, 403, 422, 409, `MetamodelExportPackage.publisher`. Verification: Redocly lint, `check_openapi_conventions.py` (every request string with `maxLength`, one tag), `check_openapi_authorization.py` and its test, generated server interfaces compile with `List<String> entries`

## 2. Schema

- [x] 2.1 `V1__schema.sql` (design D11): `metamodel_package_imports` unique on `(batch_id, package_id)` instead of `batch_id`; no new migration file. Tests: two packages with one batch ID are recorded, the same package twice in one batch is rejected by the constraint

## 3. Backend

- [x] 3.1 Safe reader moved to `app/shared` (design D1) without a change of the continuum import; size limit of both paths in `RequestSizeConfiguration`. Tests: the continuum reader tests pass unchanged; syntax error with line and column, global tag, alias bomb and nesting within 2 s, nesting 20 accepted and 21 rejected, duplicate key, unknown extension, `formatVersion` 1.0 accepted and 2.0 rejected, 100 errors listed without and 101 with `truncated`; a file of exactly the maximum size is read and one byte more is a 413, by declared length and by the multipart limit; a request without `metamodel:write` and a normal size is 403, an oversized one 413; `CycleRules` and `LayerRules` pass
- [x] 3.2 Export with `publisher`; tests of store and file, publisher of 200 characters read back and 201 rejected by the reader
- [x] 3.3 `PackageImporter` split into `check` and `install` (design D6) without a change of `importPackage`. Tests: the package import tests pass unchanged; `check` writes nothing and no audit event; `install` uses the given batch ID and writes no `metamodel.package-rejected`; two installs in one transaction followed by a failing check of a third finish without waiting for the audit chain
- [x] 3.4 Plan (design D2–D5): entries, matching by ID and name, status, reasons, changed fields, `requires`, preselection, fingerprint. Tests: every scenario of "Preview of the entries" and every reason of D3; the own export of an instance is unchanged for `content=all` and `content=organization`; a name swap of two own types requires both; an enumeration value with the same ID and another text is added; a retired property name is `retired`; an extension name is `extension`; per list 10,000 elements accepted and 10,001 rejected, a file of 10,000 entries accepted and 10,001 rejected, 20 layers and 21, 50 collections and 51, 100 chapters and 101 in the file; parameterized lengths: names of 100/101 characters (layer, category, property, type, enumeration value), abbreviation 10/11, viewpoint name 255/256 and description 1000/1001, collection name 200/201 and description 2000/2001, chapter title 200/201, prompt 2000/2001 and `chapterId` 60/61, default value 2000/2001, label 200/201 and 2000/2001 for descriptions and prompts
- [x] 3.5 Import of the own content (design D5, D7). Tests: every scenario of "Choice of the entries", "Own content stays editable and is never deleted" and "One transaction on the previewed state"; after the union 20 layers accepted and 21 rejected, 50 collections and 51 (archived ones included), 100 chapters and 101, 200 collection types and 201, 500 viewpoint element types and 501, 500 connection types and 501, 1000 viewpoint mappings and 1001, 1000 sizes and 1001; a choice of 1 entry accepted and 0 rejected, 10,000 keys accepted and 10,001 rejected, a key of 80 characters accepted and 81 rejected, a fingerprint of 64 hex characters accepted and 63 or 65 rejected; a name swap is stored; a base type change that loses a property without values is blocked; a change away from `enum` is blocked; a failure in the last step leaves nothing; two imports at the same time, the second answered 409; a principal without a person is 403
- [x] 3.6 Packages from the file (design D6): definition out of the export, shared batch ID, computed losses. Tests: every scenario of "Packages from the file"; for each kind of loss (values, viewpoints, diagrams, organization mappings, layer assignments) the numbers of the preview equal those of the import; the preview writes no row and no audit event and holds no lock; a package that conflicts or fails a check is blocked; organization additions kept or removed by the re-import setting; a package mapping with a default value is `invalid`
- [x] 3.7 Round trip: a metamodel with every kind of element is exported, imported into an empty instance and exported again; both files are equal apart from the head, for `content=all` and, with the packages installed, for `content=organization`, as YAML and as JSON (REQ-058 AC3)
- [x] 3.8 Audit (design D9) with batch ID; change history of US-034 with the kind of imports. Tests: every scenario of "Audited import of a file" and the delta of change-history; `metamodel.file-rejected` for 422 and 409 after the rollback, none for 413, the preview and a denial
- [x] 3.9 Cucumber feature of the import: AC1–AC5 of US-033, without permission, in `import-only`

## 4. Frontend

- [x] 4.1 API client and tab "Import" on SCR-030 (design D10), labels of the change history, `en.json`, `de.json`. Tests: every scenario of "Import on the metamodel screen" and of the delta of configuration-screen; errors with line; 413 naming the limit, 429, unreachable backend; the transitive choice and removal of required entries; the button disabled with 0 entries and enabled with 1; status not by color alone; keyboard operation and announcements of the choice; tab shown for a locked metamodel
- [x] 4.2 Story of SCR-030 with the preview (every status), the errors and the confirmation, with the accessibility test; `docs/screens/SCREENS.md` (SCR-030)

## 5. Wrap-up

- [x] 5.1 REQ-033 (status, own format, realigned operations, owner decisions), REQ-058 AC3 verified, US-033 and US-078 with their acceptance criteria and status, UC-04 open question on the partial import answered
- [x] 5.2 ADR-026 §9, `docs/audit-event-catalog.md` (`metamodel.file-imported`, `metamodel.file-rejected`, `metamodel.metatype-imported` without `packageId`), `docs/data-model.puml` and `business-objects/metamodel-configuration.md` (design D11)
- [x] 5.3 User manual en and de: importing a metamodel file, what overwriting keeps, what a package version deletes; the export page refers to it
- [x] 5.4 `python3 scripts/generate_traceability.py`, `python3 scripts/validate_links.py` and all gates of AGENTS.md locally
