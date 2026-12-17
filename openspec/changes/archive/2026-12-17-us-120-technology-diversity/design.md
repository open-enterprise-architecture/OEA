# Design

## Context

- **Owner decisions.**
  - 2026-12-14:
    - The export is a CSV per section plus a PDF with the executive summary.
    - A category without a preferred standard and without an accepted alternative produces no TRM deviation.
  - 2026-12-16:
    - An SBB is in use in a TRM category when an entity classified in the category or in one of its subcategories is an instance of it.
    - "Missing standards" can be filtered between the categories in use (default) and all categories.
    - The server produces the PDF.
    - The drift lists classified entities without a product under a filter of their own.
  - 2026-12-16, answers to the check of change (3):
    - "Standardization potential" and the diversity hotspots apply only to leaf categories, those without active subcategories; parent categories show their subtree totals without the badge. The SBB count and "in use" of the missing standards keep the subtree rule.
    - The PDF font is configurable; the default is the bundled Ubuntu font (regular and bold) under the Ubuntu Font Licence 1.0, allowed for bundled fonts by an amendment of ADR-043.
- **Analysis today.** `io.oea.app.continuum.ContinuumAnalysis` with `io.oea.core.continuum.ContinuumAnalysisStore` serves:
  - `getContinuumCoverage`, `getContinuumCoverageDetail` and `listContinuumDrift` (statuses `prohibited` and `deprecated`);
  - `listContinuumAnalysisPlateaus`.

  `AnalysisScopes` resolves the scope: a plateau that is not realized, or an active solution, with the planned statuses. Statuses count only when the reader may read them without an override role, and such reads are not audited. Everything needs `entity:read` and is not part of the portal.
- **TRM.**
  - TRM categories are entities of the `trmCategory` part, and their hierarchy is the parent.
  - The assignments are the connection types of the `preferredStandard`, `acceptedAlternative` and `deprecatedOption` parts.
  - The classification is the connection type of the `classifiedIn` part.
  - The TRM deviation (`continuum/trm-deviation`) is computed for entity details and catalogs by `ContinuumStore.trmDeviations` in `io.oea.core.continuum`, for a given set of entity IDs and without a scope.
- **Screens.** SCR-036 at `/continuum/analysis` shows the scope select, the section "ABB coverage" and the section "Standards drift".
- **Export.** No PDF support exists in OEA. `getAccessReview` (planned) is the only operation declaring `text/csv`; no implemented operation answers a file yet, and the frontend has no download helper.
- **Language.** A person may choose `de`, `en`, `fr` or `it`, or none for the browser language (US-140); static texts exist in English and German. The documentation operations take the language as the query parameter `locale`.
- **Limits.** `RateLimitFilter` applies 600 requests per principal and minute and a separate limit of 10 entity batches.

## Goals / Non-Goals

**Goals:**

- the technology diversity with "Standardization potential" and "Missing standards" (US-120 AC1, AC2, UC-20 section 3, A3);
- the TRM deviation and classified entities without product in the drift (US-119 AC2, UC-20 section 2);
- the CSV and PDF export with the executive summary (US-120 AC3, UC-20 A2);
- all of it under the scope of A4.

**Non-Goals:**

- sending the report by e-mail;
- scheduled or cached reports (UC-20 BR-02 allows a cache; it is not needed);
- the analysis in the web portal;
- a diversity measure stored as an entity or a solution created from the analysis (UC-20 A3 step 3 is done in solutions);
- a metamodel rule conformance (`getConformanceResult` stays planned).

## Decisions

### D1 – Diversity per category

- **Classified entity:** an active entity that is the source of an active `classifiedIn` connection to an active TRM category. Building blocks themselves (TRM categories, ABBs, SBBs, patterns, reference architectures) are not counted as classified entities. Reason: the shipped TRM package classifies its ABBs in the categories; counting them would mark every category as in use and list every ABB as classified without product (decided during implementation).
- **In use:** an SBB is in use in category C when a classified entity of C or of any descendant of C is the source of an active `instanceOf` connection to it, and the SBB is active (owner decision 2026-12-16). In a scope the rules of `AnalysisScopes` apply:
  - entities and connections retired by the scope do not count, categories and preferred-standard connections included;
  - proposed entities do not count;
  - statuses come from the planned values.
- **Per category:**
  - the number of distinct SBBs in use (subtree);
  - the number of distinct classified entities (subtree);
  - the preferred standard of the category itself (name and ID, or none);
  - `leaf`, true when the category has no active subcategory in the scope (a subcategory retired in the scope does not count);
  - the marker `standardizationPotential`, true for a leaf category at 2 or more distinct SBBs in use, so 1 is false and 2 is true; always false for a parent category, which shows its subtree totals without the badge (owner decision 2026-12-16);
  - `missingStandard`, true without an active preferred-standard connection;
  - the level and the parent ID, so that the client can show the tree.
- **Summary**, over all categories of the scope, whatever the view and `q`:
  - the number of categories;
  - the number of leaf categories with standardization potential;
  - the number of missing standards in use;
  - the number of missing standards in total.
- **Missing standards:** a category without an active preferred-standard connection. The default `missingStandards=in-use` shows those with at least one classified entity in the subtree; `all` shows all of them.
- **Hotspots:** the leaf categories with potential, sorted by the number of SBBs in use, descending, then by name, then ID. The first 3 are the "diversity hotspots" of the executive summary.
- **Restrictions:** the diversity reads no property value: classification, instance-of and assignment connections and entity names are not restricted, so the result is the same for every reader with `entity:read`, and nothing is audited. Only the detail (D2) reads the governance status.
- **Reuse:** the subtree is computed by one recursive query (the hierarchy is at most 5 levels deep, see `continuum/trm-categories`), modeled on the tree query of `TrmCategoryStore`, in a new method of `ContinuumAnalysisStore` that takes the `retired` set of the scope like the other methods of the store. The counts per category are aggregated in the same statement (ancestor-descendant pairs joined to the classifications and instance-of connections), so that the number of statements of a request does not depend on the number of categories.
- **Dropped:** a count of "non-standard SBBs in use" per category is not part of the answer: with the subtree rule an SBB that is the standard of a subcategory would count as non-standard at the parent, and no acceptance criterion needs it. The deviation stays in the drift (D3).

### D2 – Diversity operations

The paths follow the existing analysis operations (`/continuum/coverage`, `/continuum/drift`).

- **`getContinuumDiversity` (`GET /continuum/diversity`):**
  - query: `plateauId`, `solutionId` as in `getContinuumCoverage`, `view` (`all` default, `potential` for the leaf categories with potential, `missing-standards`), `missingStandards` (`in-use` default, `all`; only applies to the view `missing-standards`), `q` (0–100 characters, part of the category name, ignoring case);
  - answer: the scope, the summary counts and the categories of the view in tree order (depth first, parent before child, siblings by name ignoring case, then ID), at most 5000 (the limit of `listTrmCategories`) with `truncated` when the view holds more; `missingParts` names the unset parts among `trmCategory`, `classifiedIn`, `instanceOf` and `preferredStandard`. Without `trmCategory` or `classifiedIn` no category is listed and the counts are 0. Without `instanceOf` no SBB is in use; without `preferredStandard` every category is a missing standard.
  - In a filtered view (`potential`, `missing-standards`, `q`) a parent that does not match is left out; the client indents by `level`.
- **`getContinuumDiversityDetail` (`GET /continuum/diversity/{id}`, path parameter `EntityDetailsIdParam`):**
  - for one category, scope parameters as above: the SBBs in use in the subtree, at most 50 by number of entities descending, then name, with `sbbCount`. Each SBB with its governance status (planned value of the scope, readable without an override role, else null and `governanceStatusRestricted`), its role in this category (`preferred`, `accepted`, `deprecated`, `not-listed`; the role in a subcategory is not shown), and its entities (name, metatype, the categories of the subtree the entity is classified in, at most 5 with their number), at most 200 per SBB by name then ID, with the count;
  - the classified entities of the subtree without product (D3), at most 200 with the count;
  - 404 for an unknown, deleted or non-category ID, for a category retired in the scope, and while `trmCategory` is unset. An ID below 1 answers 400.
- **Common:** both need `entity:read`, are not audited (a status read through an override role does not count and is not audited, as in the coverage detail), write nothing and are not in the portal. Invalid parameters answer 400 and an invalid scope answers 422, both as in `getContinuumCoverage`.

### D3 – Drift extensions

`listContinuumDrift` gains two values of `status` and the matching counts:

- **`trm-deviation`:** entities that deviate from the TRM standard per `continuum/trm-deviation`, evaluated in the scope (retired entities and connections do not count; no property value is read, so no restriction applies). Each entry carries `trmCategories`, the categories it deviates in, at most 20 by name with `trmCategoryCount`. The count is `trmDeviationEntityCount`.
- **`classified-without-product`:** entities classified in at least one category that are the source of no active `instanceOf` connection to an active entity in the scope. Each entry carries the categories it is classified in, at most 20 with the count. The count is `classifiedWithoutProductEntityCount`. (The draft name `unclassified-product` read as "a product that is not classified" and is replaced.)
- **Categories of an entry:** a deviating entity has an instance-of connection and an entity without product has none, so an entity is never both; `trmCategories` holds the deviating categories of the one and the classifying categories of the other, and is empty for an entity listed only for prohibited or deprecated products.
- **Products of an entry:** `products` stays the prohibited and deprecated products. With `status=prohibited` or `deprecated` it keeps the products of that status as today; with the two new statuses it holds all prohibited and deprecated products of the entity, possibly none. The deviating products themselves are not listed: the deviation names categories, as the notice of `continuum/trm-deviation` does (assumption, see "Assumptions").
- **Without `status`:** the list holds the union of all four kinds. An entity is listed once, with its products and its categories. Order (name ignoring case, then ID), page size and cursor stay; the cursor fingerprint already contains `status`.
- **Reuse:** the deviation query of `io.oea.core.continuum.ContinuumStore.trmDeviations` takes a set of entity IDs and no scope. The analysis needs it over all entities of a scope with the source name and metatype, so `ContinuumAnalysisStore` gains one statement per kind (deviation with the `retired` set, classified without product with the `retired` set), with the same conditions as `trmDeviations`; a shared SQL fragment or a test that both give the same entities for the whole repository keeps them aligned. The drift then merges the entities of `uses`, of the deviation and of the classified-without-product statement in memory, as it groups `uses` today; the number of statements does not depend on the number of entities.
- **Unset parts:** the governance kinds and the TRM kinds are evaluated independently. Without `governanceStatus` or both value parts the prohibited and deprecated counts are 0, and the TRM kinds are still listed. Without `trmCategory`, `classifiedIn` or `instanceOf`, or without both `preferredStandard` and `acceptedAlternative`, the deviation count is 0; without `trmCategory`, `classifiedIn` or `instanceOf` the classified-without-product count is 0. `missingParts` names the unset parts among `instanceOf`, `governanceStatus`, `prohibitedStatus`, `deprecatedStatus`, `trmCategory`, `classifiedIn`, `preferredStandard`, `acceptedAlternative`.

### D4 – Export content

`exportContinuumAnalysis` (`GET /continuum/analysis/export`, next to `/continuum/analysis/plateaus`) takes `plateauId`, `solutionId`, `format` (`csv`, `pdf`, required), `section` (`coverage`, `drift`, `diversity`; required with `csv`, 400 with `pdf`) and `locale` (D7).

- **CSV:**
  - UTF-8 with BOM, comma, CRLF line ends, RFC 4180 quoting, a header row in the language of the reader;
  - one row per approved ABB, per drift entity or per category of the scope, unfiltered by the view filters of the screen;
  - columns:
    - `coverage`: ABB, entity type, continuum level, conforming entities, entities via SBB, implementing SBBs, covered;
    - `drift`: entity, entity type, prohibited, deprecated, TRM deviation, classified without product (each yes/no), products (name and status, separated by a semicolon and a space, at most 20, then "+N"), TRM categories (as products);
    - `diversity`: category, level, parent, SBBs in use, preferred standard, classified entities, standardization potential, missing standard;
  - a value starting with `=`, `+`, `-`, `@`, tab or CR is prefixed with `'` (CSV injection);
  - a restricted value is written as "Restricted" in the reader's language;
  - at most 10000 data rows; with more, the 10000 rows are followed by one line "Truncated after 10000 rows" (localized).
- **PDF**, A4 portrait:
  1. Title with the scope and the time of the export (`yyyy-MM-dd HH:mm UTC`).
  2. **Executive summary:**
     - the gap rate (approved ABBs without coverage; "n/a" without approved ABBs);
     - the drift counts (prohibited, deprecated, TRM deviation, classified without product);
     - the number of categories with standardization potential and of missing standards in use;
     - the **top 3 risks** in the order of REQ-120: prohibited entities (count and the first 5 names), gap rate (the first 5 uncovered ABBs by name), diversity hotspots (the first 3 leaf categories of D1 with their SBB count). A risk without findings reads "None".
  3. **Detail tables** per section (ABB coverage, standards drift, technology diversity), at most 500 rows each, then "N more – see the CSV export" (localized).
  - A cell text wider than its column is cut with "…"; the CSV holds the full text.
  - The PDF tables are condensed to fit the page: the drift table has one combined status column and the diversity table has no parent column; the CSV holds all columns (decided during implementation).
- **Restrictions:** the content is what the reader sees on SCR-036: the same restricted statuses, the same scope, no read through an override role and therefore no `property-override-access` event.
- **File name:** `conformance-<section>-<yyyy-mm-dd>.csv` or `conformance-report-<yyyy-mm-dd>.pdf` (date in UTC), sent as `Content-Disposition: attachment; filename="…"`, with `Cache-Control: no-store`.

### D5 – Export production and limits

- **Library:** Apache PDFBox 3 (`org.apache.pdfbox:pdfbox`, Apache-2.0; its dependencies `fontbox`, `pdfbox-io` and `commons-logging` are Apache-2.0 as well), allowed by ADR-043 and listed by the Maven license report. No HTML rendering. A simple table layout with page breaks and a repeated header row.
- **Font (owner decision 2026-12-16):** a TrueType or OpenType font is embedded as a subset so that umlauts and names beyond Latin-1 render.
  - Default: the bundled **Ubuntu** font, regular and bold (Ubuntu Font Licence 1.0, SPDX `Ubuntu-font-1.0`; Latin, Greek, Cyrillic), under `backend/src/main/resources/fonts/` with the licence text in the jar. The licence was not allowed by ADR-043; this change amends ADR-043 to allow it for bundled fonts (amendment of 2026-12-16).
  - Settings: `oea.export.font.regular` (`OEA_EXPORT_FONT_REGULAR`) and `oea.export.font.bold` (`OEA_EXPORT_FONT_BOLD`), each the path of a TrueType (TTF) file, both unset by default (bundled Ubuntu). An unset bold face takes the configured regular face when one is set, else the bundled Ubuntu Bold.
  - A configured file that is missing, unreadable or not a TrueType/OpenType font **fails the start** with a message naming the setting and the path. A fallback with a warning was not chosen: the operator configures a font for a reason (for example a script the default lacks), and a silent fallback would produce reports with `?` that are only noticed by readers. The rate limit settings also fail the start on an invalid value. The font is loaded and checked once at startup, not per export.
  - A character the font lacks is written as `?` instead of failing the export.
- **License list:** the generator only reads the Maven report and the frontend manifest, so a font file would not appear. `scripts/generate_third_party_licenses.py` gains a list of bundled backend resources (name, version, SPDX license, project URL), rendered with the backend libraries and checked against the allowed licenses like them, as `BOOT_PLUGIN_LIBRARIES` is today; `Ubuntu-font-1.0` is added to the allowed licenses for bundled fonts only (ADR-043 amendment 2026-12-16), so a library under it still fails the check. A font configured by the operator is not distributed by OEA and not listed.
- **Synchronous:** the export is produced in the request; the analysis is bounded by the limits of D2 and D4. A target below 10 s for 5000 categories and 10000 drift entries is measured, not asserted.
- **No cache:** every export reads the current state (UC-20 BR-02 allows a cache, but it is not used).
- **Audit:** `continuum.analysis-exported` (category `access`, severity `info`, outcome `success`; target `continuum-analysis`, the scope ID or `repository`) with `format`, `section` (omitted for the PDF), `scopeKind`, `scopeId` (omitted for the repository), `locale` and `rows` per section (and `truncated`). Reason: REQ-175 requires bulk exports to be audited, and an export leaves the system as a document; UC-20 BR-01 forbids writes to repository data, and an audit record is none. The analysis and its views stay unaudited. The event is written in its own transaction before the body is sent; if it cannot be written, the answer is 500 and no file is sent. A rejected request (400, 403, 422, 429) writes no such event.
- **Throttling:** besides the per-principal limit of 600 requests per minute, the export counts against a limit of its own, 10 exports per principal and minute (`oea.web.rate-limit.analysis-export-per-minute`, at least 1), in `RateLimitFilter` like the entity batch limit; above it, 429 with `Retry-After` and `auth.throttled` with `limit` `analysis-export`. A PDF export reads the whole analysis, so 600 per minute would allow one principal to keep the backend busy.
- **Errors of a binary operation:** errors are `application/problem+json` with the existing problem types (`urn:oea:problem:validation-failed` for 400 and 422 as the other analysis operations, `forbidden`, `too-many-requests`). The client sends `Accept: text/csv, application/pdf, application/problem+json`, and a test asserts that a 400 of the export carries a problem body rather than 406.
- **Access:** `entity:read`, as the analysis. Not in the portal.

### D6 – Screen SCR-036

- **Section "Technology diversity"** below "Standards drift":
  - the counts "Categories with standardization potential" and "Missing standards" as filters;
  - the table as an indented tree with category, SBBs in use, preferred standard, classified entities and the badge "Standardization potential" (amber) for a leaf category with 2 or more SBBs; a parent row shows its subtree totals without the badge;
  - "Missing standards" with the select "Missing standards" (In use, the default, or All), kept in the URL as `missing`;
  - a row opens the category detail: the SBBs in use with their role in the category (preferred, accepted, deprecated, not listed) and their entities as links to SCR-012, plus the classified entities without a product.
- **Drift:**
  - the filters "TRM deviation" and "Classified without product" next to "Prohibited" and "Deprecated";
  - the column "TRM categories".
- **Export:** the menu "Export" in the page header with "PDF report" and "CSV – ABB coverage", "CSV – Standards drift", "CSV – Technology diversity". It downloads with the current scope and the current language, takes the file name from `Content-Disposition`, and shows a toast with the problem title on error (including 429).
- **States:** an empty TRM shows "No TRM categories yet. Configure them in the Technical Reference Model.", with a link to SCR-033. Missing parts show the existing notice.

### D7 – Language of the export

The backend has no reliable language of the reader: the chosen language of a person (`LanguagePreferences`) may be null, meaning the language of the browser. The export therefore takes `locale` (`de`, `en`, `fr`, `it`, default `en`) as a query parameter, as the documentation operations do, and the client sends its current language. Static texts exist in English and German, so `fr` and `it` produce English texts, as in the frontend. Another value answers 400. Names and enum values stay as stored. Numbers in the PDF use the decimal separator of the language (27.0 % / 27,0 %); the CSV writes plain numbers.

## Assumptions

- **Columns of UC-20 section 2:** the drift shows the deviating categories but not the preferred standard per entry and not the "last changed by"; the preferred standard is visible in the diversity section. No acceptance criterion of US-119 or US-120 asks for more.
- **Deviating products:** the drift names the categories of a deviation, not the deviating SBBs (D3), as the notice of US-116 does.

## API Changes

- **New:**
  - `getContinuumDiversity` (`GET /continuum/diversity`) and `getContinuumDiversityDetail` (`GET /continuum/diversity/{id}`), tag "Enterprise Continuum", `entity:read`, responses 200, 400, 401, 403, (404 for the detail), 422, 429;
  - `exportContinuumAnalysis` (`GET /continuum/analysis/export`), `entity:read`, 200 with `text/csv` and `application/pdf` (`type: string, format: binary`) and the headers `Content-Disposition` and `Cache-Control`, and 400, 401, 403, 422, 429 as `application/problem+json`.
- **New schemas:** `ContinuumDiversity`, `ContinuumDiversityCategory`, `ContinuumDiversityDetail`, `ContinuumDiversitySbb`, `ContinuumDiversityEntity`.
- **Changed:** `listContinuumDrift` `status` gets `trm-deviation` and `classified-without-product`; `ContinuumDrift` gets `trmDeviationEntityCount` and `classifiedWithoutProductEntityCount` (both required); `ContinuumDriftEntry` gets `trmCategories` (`maxItems: 20`, `ContinuumBuildingBlockRef`) and `trmCategoryCount` (both required). Adding required response properties is compatible for clients, as the generated client is regenerated in the same change.

## Risks / Trade-offs

- **Subtree aggregation:** a recursive query over at most 5 levels; the cost is bounded by one statement per request over all categories, not one per category.
- **PDF layout without HTML:** tables are drawn by hand, which costs code but avoids a rendering engine and its attack surface.
- **Font size:** the two bundled faces add about 700 KB to the backend jar; only the used glyphs are embedded in a PDF.
- **Font licence:** the Ubuntu Font Licence is a font-specific copyleft on the font itself (a modified font must be renamed and stay under the licence); OEA ships it unmodified, so the obligation is to ship the licence text.
- **Union drift list:** an entity in several kinds is listed once; the counts still count it per kind. The drift is computed in memory over the whole scope, as today; with the new kinds the in-memory set grows by the classified entities of the scope.
- **Two deviation queries:** the entity-detail query and the analysis query must stay equivalent; a test compares them for the whole repository.

## Migration Plan

No database migration. The PDFBox dependency and the Ubuntu font are added to the backend; `THIRD-PARTY-LICENSES.md` lists both through the Maven report and the new list of bundled resources. The setting `oea.web.rate-limit.analysis-export-per-minute` defaults to 10; `oea.export.font.regular` and `oea.export.font.bold` are unset by default.

## Open Questions

None. The owner answered both questions of the check on 2026-12-16 (leaf categories for the potential, configurable font with Ubuntu as default).
