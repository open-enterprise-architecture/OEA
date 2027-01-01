---
id: REQ-227
title: Export of a catalog as CSV
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-12-26
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-06
    - UC-08
  business_objects:
    - catalog
    - entity
  business_rules: []
  stakeholders:
    - SH-02
    - SH-03
  concept:
    - concept/60-integrations/20-grc-gdpr-isms-integration.md
  adrs:
    - ADR-032
supersedes: []
superseded_by: []
---

# REQ-227: Export of a catalog as CSV

## Statement

The system SHOULD export the result of a catalog as a CSV file: the visible columns in their order, the rows of all pages with the active filters and sorting, at most 50,000 rows. Values the reader may not read MUST be empty, and values a spreadsheet program would evaluate as a formula MUST be neutralized. Readers of the web portal export shared catalogs too.

## Rationale

Results of a catalog are handed to people without access to OEA, for example the data flows with personal data for the record of processing activities (GDPR Art. 30).

## Context

Generalizes the CSV export of REQ-064 (AC3, AC4), which left S18 by owner decision of 2026-11-28, to every catalog.

## Type-Specific Fields

### For type=functional

**Trigger**: "Export as CSV" on a catalog

**Input**: the catalog with its filters, sorting and columns

**Output / Behavior**: a UTF-8 file with a header row and one row per result row

**Error cases**: without permission to read the catalog 403; invalid parameters 400; too many exports 429; an export above the time limit 503; an empty result gives a file with the header row only

## Acceptance Criteria

**AC1** (Content):

- Given: a catalog shows 3 rows after filtering, sorted by name
- When: it is exported
- Then: the file has the header row and the 3 rows in the same order with the visible columns

**AC2** (All pages):

- Given: the result has more rows than a page
- When: it is exported
- Then: the file has the rows of all pages

**AC3** (Restricted values):

- Given: a column the reader may not read
- When: the catalog is exported
- Then: the column is empty

**AC4** (Formulas):

- Given: a value starts with `=`, `+`, `-` or `@`
- When: the file is opened in a spreadsheet program
- Then: the value is not evaluated

**AC5** (Boundaries):

- When: a result has 50,000 and 50,001 rows
- Then: the first file is complete; the second holds 50,000 rows and a last line that names the cut, and the client says so; a file has at most 50 MB

**AC6** (Joins):

- When: a join is shown in mode `aggregate`, or in mode `rows`
- Then: a cell holds all values separated by a semicolon and a space, or every join result is a row; the header names the join and the column

**AC7** (Language):

- When: the interface is German
- Then: headers and values of enumerations are written in German, as the page shows them; without a language the file is English, an unknown one gives 400

**AC8** (Numbers stay numbers):

- When: a cell of a number column holds -5
- Then: it is written as `-5`, without the protection against formulas

**AC9** (Deleted entities):

- When: "Show deleted" is on
- Then: the file holds the deleted rows without a mark or a column of their own; `entity:restore` is needed

**AC10** (Web portal):

- When: a holder of `portal:read` exports a shared catalog in the portal
- Then: the file holds what the portal shows; a personal catalog gives 404

**AC11** (Audit):

- When: an export starts
- Then: `catalog.exported` records the catalog, the channel, the number of rows and the cut, without filter values; if this is not possible, no file is sent

**AC12** (Load):

- When: 4 exports are being built, or an export takes longer than 50 seconds
- Then: the fifth is answered with 429, the slow one with 503; no file is sent

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: integration tests of the server, component and story tests of the client
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: change us-181-catalog-csv-export

## Dependencies

- **Prerequisites**: REQ-047 (catalog filters), REQ-126 (restricted properties)
- **Downstream effects**: US-181, US-068

## Risks of Non-Fulfillment

- Results are copied by hand or read from the database directly (medium)

## Trade-offs

- An exported file leaves the access control of OEA; restricted values are therefore never part of it

## Notes

Planned for S27 (owner decision 2026-12-26).

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-30 | Change us-181-catalog-csv-export | Limit of 50,000 rows, export in the web portal, no ID column (owner decisions); implemented |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | AC5 to AC12 from the specification `catalog/catalog-export` (owner decisions 2026-12-30) |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
