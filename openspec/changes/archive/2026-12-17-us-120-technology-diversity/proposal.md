# Proposal

## Why

S21 change 3 ([sprint plan](../../../../docs/sprint-plan.md)), the remainder of UC-20. The conformance analysis SCR-036 shows the ABB coverage and the standards drift of prohibited and deprecated products (S20 change 7). Three things are still missing:

- There is no view of technology diversity, that is, how many different products are in use per TRM category and which categories lack a standard.
- The drift does not show the TRM deviation of change 1, or classified entities without a product.
- The analysis cannot be handed to decision makers. The owner decided on 2026-12-14 that the export is a CSV per section plus a PDF with an executive summary.

On 2026-12-16 the owner decided:

- An SBB is in use in a TRM category when an entity classified in the category or in one of its subcategories is an instance of it.
- The list "Missing standards" can be filtered between the categories in use, which is the default, and all categories.
- The server produces the PDF.
- The drift lists classified entities without a product under a filter of their own.

Answering the check of the change on 2026-12-16, the owner decided:

- "Standardization potential" and the diversity hotspots apply only to leaf categories; parent categories show their subtree totals without the badge.
- The PDF font is configurable; the default is the bundled Ubuntu font under the Ubuntu Font Licence 1.0, allowed for bundled fonts by an amendment of ADR-043.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-120](../../../../requirements/user-stories/US-120-technology-diversity-analysis.md) AC1–AC3, [US-119](../../../../requirements/user-stories/US-119-standards-drift-analysis.md) AC2 |
| Requirements | [REQ-120](../../../../requirements/req/REQ-120-technology-diversity-analysis.md), [REQ-119](../../../../requirements/req/REQ-119-standards-drift-analysis.md) |
| Use cases | [UC-20](../../../../requirements/use-cases/UC-20-analyze-continuum-conformance.md) section 2 (deviation, without SBB), section 3, A2, A3, A4, BR-01, BR-02 |
| Business objects | [trm-category](../../../../business-objects/trm-category.md), [solution-building-block](../../../../business-objects/solution-building-block.md), [entity](../../../../business-objects/entity.md) |
| Sprint | S21, change 3 (after 1 `us-115-trm-categories` and 2 `us-112-continuum-content-import`; then 4 `us-150-four-eyes-approval`) |
| Owner decisions | 2026-12-14: CSV per section and a PDF with the executive summary; a category without preferred standard and accepted alternative produces no deviation. 2026-12-16: in use including subcategories; "Missing standards" filterable (in use / all); PDF from the server; classified without product as its own drift filter |
| Screens | SCR-036 (section "Technology diversity", drift filters, "Export") |
| ADRs | [ADR-002](../../../../adrs/ADR-002-continuum-repository.md), ADR-013 (spec-first), ADR-028 (package structure), ADR-031 (screens), [ADR-043](../../../../adrs/ADR-043-third-party-license-policy.md) (Apache PDFBox, Apache-2.0; amended on 2026-12-16 to allow the Ubuntu Font Licence 1.0 for bundled fonts) |
| Other requirements | REQ-175 (bulk exports audited), REQ-186 (rate limits), REQ-160 (restricted values) |

### Realigned REQ and US details

- **REQ-120 "via `entity.instanceOfSBBId`":** in use means an active instance-of connection from an active entity classified in the category or in a subcategory to an active SBB (owner decision 2026-12-16, design D1).
- **REQ-120 "more than one SBB in use":** "Standardization potential" is a leaf category with at least 2 distinct SBBs in use (owner decision 2026-12-16). UC-20 counts only `approved` SBBs; REQ-120 is followed instead (design D1).
- **REQ-120 AC2 "Missing standards":** a category without a preferred standard. The default lists those in use; a filter lists all of them (owner decision 2026-12-16).
- **REQ-119 "does not match the `preferredStandard`", US-119 AC2:** the TRM deviation of `continuum/trm-deviation`: an SBB that is neither the preferred standard nor an accepted alternative (owner decision 2026-12-14).
- **REQ-120 AC3, UC-20 A2 "via download or email link":** a download only; e-mail is not part of OEA (design D5).
- **REQ-120 implementation note "Puppeteer or WeasyPrint":** the PDF is drawn with Apache PDFBox in the backend, without an HTML rendering engine (design D5).
- **UC-20 BR-02 "the export may be cached":** not cached; every export reads the current state (design D5).

## What Changes

- **Technology diversity (D1, D2):** `getContinuumDiversity` returns the TRM categories with:
  - the number of distinct SBBs in use, including subcategories;
  - the preferred standard;
  - the number of classified entities;
  - the marker "Standardization potential" for leaf categories;
  - the summary counts.
  
  It is filtered by the analysis scope and offers "Missing standards" with the filter in use / all. `getContinuumDiversityDetail` returns the entities of one category grouped by SBB (UC-20 A3).
- **Drift (D3):** `listContinuumDrift` gains the statuses `trm-deviation` and `classified-without-product`, with their counts and per entity the deviating or classifying categories.
- **Export (D4, D5):**
  - `exportContinuumAnalysis` returns a CSV per section (`coverage`, `drift`, `diversity`) or a PDF of the whole analysis with an executive summary (gap rate, drift counts, top 3 risks) and detail tables.
  - It applies the scope and the reader's restrictions, writes in the reader's language (`locale`, D7), and holds at most 10000 rows per section.
  - The PDF is produced by Apache PDFBox with a configurable font, by default the bundled Ubuntu font.
  - The export is audited as a bulk export (REQ-175) and limited to 10 per principal and minute (REQ-186).
- **Screen SCR-036 (D6):** the section "Technology diversity" with the potential highlighted, the list "Missing standards" with its filter, the category detail grouped by SBB, the new drift filters and "Export" (CSV per section, PDF).

## Capabilities

### New Capabilities

- `continuum/technology-diversity`: the diversity per category, missing standards, the category detail and the section on SCR-036.
- `continuum/conformance-export`: the CSV and PDF export with the executive summary.

### Modified Capabilities

- `continuum/standards-drift`: the TRM deviation and classified entities without product in the drift.
- `platform/request-limits`: the rate limit of conformance exports.

## Impact

- **Contract:**
  - New operations `getContinuumDiversity` (`GET /continuum/diversity`), `getContinuumDiversityDetail` (`GET /continuum/diversity/{id}`), `exportContinuumAnalysis` (`GET /continuum/analysis/export`).
  - New schemas `ContinuumDiversity`, `ContinuumDiversityCategory`, `ContinuumDiversityDetail`, `ContinuumDiversitySbb`, `ContinuumDiversityEntity`.
  - `listContinuumDrift`, `ContinuumDrift` and `ContinuumDriftEntry` extended (statuses, counts, `trmCategories`).
- **Backend:**
  - `io.oea.app.continuum.ContinuumAnalysis` (diversity, drift) and `io.oea.core.continuum.ContinuumAnalysisStore` (subtree, deviation and without-product statements in the scope).
  - New `io.oea.app.continuum.ContinuumAnalysisExport` (CSV, PDF with PDFBox).
  - `io.oea.api.continuum.ContinuumController`.
  - `io.oea.config.web.RateLimitFilter` and `RateLimitConfiguration` (limit `analysis-export`).
  - The dependency `org.apache.pdfbox:pdfbox` (Apache-2.0), the Ubuntu font (Ubuntu Font Licence 1.0) as a resource and the settings `oea.export.font.regular` and `oea.export.font.bold`.
- **Frontend:** `features/continuum` (the diversity section, the drift filters, the export menu), the SCR-036 story.
- **Docs:**
  - `scripts/generate_third_party_licenses.py` (bundled resources, `Ubuntu-font-1.0` for bundled fonts) and `THIRD-PARTY-LICENSES.md` regenerated.
  - ADR-043 amendment (Ubuntu Font Licence 1.0 for bundled fonts).
  - Manual en/de (`usage/continuum.md`, `administration/operations.md`).
  - SCREENS.md (SCR-036).
  - `docs/audit-event-catalog.md`.
  - US-119, US-120 and REQ-119, REQ-120 status notes.
