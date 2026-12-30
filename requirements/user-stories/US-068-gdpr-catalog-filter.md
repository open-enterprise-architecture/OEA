# US-068: GDPR Catalog — Filter and Export Data Flows by personalDataCategories

**ID**: US-068
**Story Points**: 3
**Status**: done
**Sprint**: S18

## Story

As a Data Architect, I want to filter out in the catalog all data flows that transport personal data and export them as CSV – so that I can provide the data protection officer with a machine-readable basis for the GDPR record of processing activities (Art. 30) without maintaining a separate compliance tool.

## Reference

**Use Case**: [UC-08](../use-cases/UC-08-model-data-lineage.md)
**Persona**: Lukas – Senior Data Architect (SH-02)
**Requirements**: [REQ-064](../req/REQ-064-gdpr-catalog-filter.md)

## Acceptance Criteria

**AC1** (filter on personalDataCategories):

- Given: DataFlow id=5 with `personalDataCategories="Name,Address,Email"` and DataFlow id=7 without personalDataCategories
- When: Lukas opens the catalog with filter `entityTypeId=data-flow` + `personalDataCategories is not empty`
- Then: Only DataFlow id=5 appears; id=7 does not

**AC2** (combined filter):

- When: Lukas additionally adds `protocol=JDBC`
- Then: Only JDBC data flows with personalDataCategories displayed

**AC3** (CSV export):

- Given: Catalog shows 3 DataFlows after filtering
- When: Lukas clicks "Export as CSV"
- Then: CSV download; contains header + 3 data rows with the visible columns of the catalog; UTF-8 encoding (owner decision 2026-12-30: no fixed field list, the file holds exactly the shown columns)

**AC4** (empty result is not an error):

- Given: No DataFlows with personalDataCategories
- When: Filter applied
- Then: Empty table; export delivers only header; no error

## Technical Notes

- Filter operator `isNotEmpty` on PropertyValue (SQL: `value IS NOT NULL AND value != ''`)
- CSV export: generated backend-side, no client-side CSV

## Implementation Notes

AC1 and AC2 (and the empty result of AC4) are realized by the existing catalog filters and tested in the change `us-065-lineage-model-and-query`. **AC3 and AC4 (CSV export) leave S18** (owner decision 2026-11-28) and become a general catalog export, [US-181](US-181-export-catalog-csv.md) (S27), realized by the change `us-181-catalog-csv-export`.

## Definition of Done

- [x] AC1–AC4 met
- [x] Tests: filter, combination, CSV export, empty state
- [ ] Code review
- [ ] Linter and type checks green
- [ ] Entered in trace matrix
