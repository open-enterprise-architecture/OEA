# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (design D2, D3, D4, "API Changes"):
  - new operations `getContinuumDiversity` (`GET /continuum/diversity`), `getContinuumDiversityDetail` (`GET /continuum/diversity/{id}`, `EntityDetailsIdParam`) and `exportContinuumAnalysis` (`GET /continuum/analysis/export`; 200 with `text/csv` and `application/pdf` as `type: string, format: binary`, headers `Content-Disposition` and `Cache-Control`; errors as `application/problem+json`). All are tagged "Enterprise Continuum", require `entity:read`, declare 429 and have no `x-oea-status`. Parameters and limits follow D2, D4 and D7 (`locale` enum `de`, `en`, `fr`, `it`).
  - new schemas `ContinuumDiversity` (`categories` `maxItems: 5000`, `truncated`, `missingParts`, the summary counts), `ContinuumDiversityCategory`, `ContinuumDiversityDetail` (`sbbs` `maxItems: 50` with `sbbCount`, `withoutProduct` `maxItems: 200` with its count), `ContinuumDiversitySbb` (`entities` `maxItems: 200` with the count), `ContinuumDiversityEntity` (`categories` `maxItems: 5` with the count).
  - `listContinuumDrift`: `status` gains `trm-deviation` and `classified-without-product`. `ContinuumDrift` gains `trmDeviationEntityCount` and `classifiedWithoutProductEntityCount`, and `ContinuumDriftEntry` gains `trmCategories` (`maxItems: 20`) and `trmCategoryCount`, all required. The description is updated (D3: products under the new statuses, unset parts).

  Verification: Redocly lint, `python3 scripts/check_openapi_conventions.py` with its test, `python3 scripts/check_openapi_authorization.py` and `python3 scripts/test_check_openapi_authorization.py` pass. No existing `x-oea-authorization` changed. Backend models and `frontend/src/shared/api/generated/schema.d.ts` are regenerated and compile.

## 2. Backend

- [x] 2.1 Diversity (D1, D2): in `ContinuumAnalysis` and `ContinuumAnalysisStore`, one recursive statement over the category subtree per request with the `retired` set of the scope (modeled on the tree query of `TrmCategoryStore`); views, `missingStandards`, `q`, the 5000 limit, the summary over all categories, `missingParts`; the detail with the roles, the readable planned status, 50 SBBs and 200 entities per SBB with the counts, and classified entities without product. Controller methods in `ContinuumController`.

  Verification, in a new `ContinuumDiversityTests` (parameterized where values test one rule) and the Cucumber feature `continuum/technology-diversity.feature` with the scenarios of `continuum/technology-diversity`. Cover:
  - SBB counts with subcategories, and the same SBB counted once;
  - the potential of a leaf category at 1 SBB (false) and at 2 (true); a parent with 2 SBBs below it has none, is not counted and is not in the view `potential`; a parent whose only subcategory is retired in the scope is a leaf;
  - deleted connection, deleted SBB and deleted entity not counted;
  - retired in a plateau and in a solution scope, proposed entity not counted;
  - missing standards with `in-use` and `all`, and both counts;
  - views `potential` and `missing-standards`;
  - name part 100 → 200 and 101 → 400;
  - 5000 categories → `truncated` false, 5001 → true;
  - detail with 200 entities per SBB (count 200) and 201 (count 201), 50 SBBs (count 50) and 51 (count 51);
  - detail order by entity count, then name;
  - detail of a category retired in the scope → 404, ID 0 → 400;
  - view `hotspots` and `missingStandards=some` → 400;
  - summary unchanged by view and `q`;
  - restricted governance status shown as restricted without override audit;
  - unknown and non-category ID → 404;
  - unset parts → `missingParts`;
  - 403 without `entity:read`;
  - no audit event and no write;
  - statement count constant in the number of categories.
- [x] 2.2 Drift extensions (D3): in `ContinuumAnalysisStore`, one statement for the TRM deviation and one for classified entities without product over all entities of the scope (`retired` set, source name and metatype), with the conditions of `ContinuumStore.trmDeviations`. In `ContinuumAnalysis.drift`: the statuses, the counts, `trmCategories` (20 and the count), the products under the new statuses, the union without `status` in the existing order and cursor, and the independent evaluation of governance and TRM parts.

  Verification, in `ContinuumDriftTests` and `continuum/standards-drift.feature`:
  - deviation, accepted alternative and preferred standard not listed;
  - a category without preferred standard and accepted alternative produces none;
  - classified without product, including an entity whose only instance-of connection is deleted, and an entity whose classification is deleted not listed;
  - an entity in several kinds is listed once and counted per kind;
  - categories 20 and 21;
  - deviation in a plateau scope with a retired instance-of connection;
  - TRM parts unset → 0 and `missingParts`, prohibited still listed; governance status unset → TRM kinds still listed;
  - `status=classified-without-product` → 200, `status=unclassified-product` → 400;
  - the analysis deviation statement and `ContinuumStore.trmDeviations` give the same entities and categories for the whole repository;
  - statement count constant in the number of entities;
  - the existing drift scenarios unchanged.
- [x] 2.3 Export (D4, D5): a new `io.oea.app.continuum.ContinuumAnalysisExport` built on the analysis.
  - CSV: BOM, CRLF, RFC 4180, localized header and values, formula escaping, the columns of D4, 10000 rows and the truncation line.
  - PDF with Apache PDFBox 3 and the font of D5 (bundled Ubuntu regular and bold by default, or the configured files) as a subset: title, executive summary with the top 3 risks, tables of 500 rows with the note, cells cut with "…", page breaks with a repeated header, `?` for a character without glyph.
  - `locale` (D7) with texts in `de` and `en`.
  - Audit `continuum.analysis-exported` (D5) in its own transaction before the body is sent.
  - Controller with `Content-Disposition`, `Cache-Control: no-store` and problem bodies for errors whatever the `Accept` of the request.
  - Rate limit `analysis-export` (10 per minute, `oea.web.rate-limit.analysis-export-per-minute`, at least 1) in `RateLimitFilter` and `RateLimitConfiguration`.
  - The settings `oea.export.font.regular` and `oea.export.font.bold` (`OEA_EXPORT_FONT_REGULAR`, `OEA_EXPORT_FONT_BOLD`), loaded and checked at startup; a missing, unreadable or non-font file fails the start naming the setting and the path.
  - The dependency `org.apache.pdfbox:pdfbox` and the Ubuntu font (regular, bold) under `backend/src/main/resources/fonts/` with the Ubuntu Font Licence 1.0 text.

  Verification, in a new `ContinuumAnalysisExportTests`, which parses the PDF with PDFBox and the CSV with a parser, the Cucumber feature `continuum/conformance-export.feature` with the scenarios of `continuum/conformance-export`, and the rate limit scenarios of `platform/request-limits` in the existing rate limit tests. Cover:
  - each CSV section with its columns;
  - `=`, `+`, `-`, `@`, tab and CR prefixed with `'`, and plain values unchanged;
  - 10000 rows without and 10001 with the truncation line;
  - `csv` without `section`, `csv` with an unknown section, `pdf` with `section`, unknown or missing `format` → 400 with a problem body, also with `Accept: text/csv`;
  - `locale` `de`, `en`, `fr` (English) → 200, `es` → 400;
  - a name with a character outside the font → PDF produced;
  - font: unset → Ubuntu embedded; a configured readable TTF → that font embedded; bold unset with a configured regular → regular used for bold; a missing path and a file that is no font → start fails with the setting and the path in the message;
  - PDF text holds the summary values and the top 3 risks;
  - 500 drift rows without and 501 with "1 more – see the CSV export";
  - German headings and an umlaut name;
  - gap rate without approved ABBs → "n/a", a risk without findings → "None";
  - restricted status not listed and no override audit;
  - scope applied;
  - audit event with format, section, scope and rows; no event for a 400, 403 or 429;
  - 10 exports in a minute → 200, the 11th → 429 with `Retry-After` and `auth.throttled` with `limit` `analysis-export`; other requests unaffected; a limit of 0 fails the start;
  - 403 without `entity:read`;
  - file names.

## 3. Frontend

- [x] 3.1 API client: `features/continuum/api/continuum.ts` gains `fetchDiversity`, `fetchDiversityDetail`, the drift statuses, and the export as a blob download with `Accept: text/csv, application/pdf, application/problem+json`, the current language as `locale` and the file name from `Content-Disposition` (no download helper exists yet; a small one in `shared/` if the frontend engineer sees a second use, else in the feature).

  Verification, in `continuum.spec.ts`: parameters passed, the download started with the file name, a problem body of 400 and 429 mapped to an error.
- [x] 3.2 SCR-036 (D6):
  - the section "Technology diversity" (counts as filters, indented table, amber badge, the switch "Only categories in use" in the URL, the category detail with entity links, empty and missing-parts states);
  - the drift filters "TRM deviation" and "Classified without product" and the column "TRM categories";
  - the menu "Export" with PDF and the three CSVs, using the current scope;
  - i18n en and de;
  - small text in `text-toned`, not `text-muted` (contrast), and a valid heading order.

  Verification, in `ContinuumAnalysisPage.spec.ts` or the section specs:
  - badge at 2 SBBs and not at 1;
  - the switch filters and survives a reload;
  - the detail lists SBBs by role and links entities;
  - the drift filters send the status;
  - the export calls the API with scope, format and section;
  - empty TRM state.
- [x] 3.3 The story `frontend/src/screens/SCR-036-*.stories.ts` and its mock data are extended with the diversity section, the drift filters and the export menu.

  Verification: Storybook build and story tests (a11y) pass in CI.

## 4. Documentation

- [x] 4.1 `docs/screens/SCR-036` entry in SCREENS.md describes the diversity section, the drift filters and the export.
- [x] 4.2 Manual en and de, `usage/continuum.md`: technology diversity, missing standards, the drift filters, the export with the report content. The front matter `covers` gains US-120 (SCR-036 is already listed). The German page is translated in the same change.
- [x] 4.3 Requirements:
  - US-120 status `done`, US-119 AC2 done (US-119 `done` when AC1–AC3 are done), with the realignments of the proposal noted in REQ-119 and REQ-120;
  - `python3 scripts/generate_traceability.py`;
  - `docs/audit-event-catalog.md`: `continuum.analysis-exported`, and `analysis-export` among the `limit` values of `auth.throttled`;
  - manual en and de `administration/operations.md`: the settings `oea.web.rate-limit.analysis-export-per-minute`, `oea.export.font.regular` and `oea.export.font.bold` with their environment variables, the default (bundled Ubuntu) and the failing start on an invalid file;
  - `scripts/generate_third_party_licenses.py` gains the list of bundled backend resources (D5) and `Ubuntu-font-1.0` as allowed for bundled fonts only (ADR-043 amendment 2026-12-16), and `THIRD-PARTY-LICENSES.md` is regenerated with PDFBox, its dependencies and the Ubuntu font;
  - the ADR-043 amendment of 2026-12-16 is written by the check of the change (done).

  Verification for 4.1–4.3:
  - `python3 scripts/validate_links.py`;
  - `python3 scripts/check_screens.py`;
  - `python3 scripts/generate_traceability.py --check`;
  - `python3 scripts/generate_third_party_licenses.py --check`;
  - markdownlint-cli2 with `.markdownlint.json`;
  - the manual coverage check.

## 5. Checks

- [x] 5.1 Run all of:
  - `openspec validate us-120-technology-diversity --strict` and `openspec validate --specs --strict`;
  - backend `./mvnw verify`;
  - frontend type check, unit tests and Storybook build;
  - the checks of AGENTS.md "Before Pushing".
