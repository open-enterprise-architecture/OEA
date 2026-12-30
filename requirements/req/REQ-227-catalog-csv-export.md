---
id: REQ-227
title: Export of a catalog as CSV
type: functional
priority: should
status: accepted
version: 0.2.0
created: 2026-12-26
last_updated: 2026-12-30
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
