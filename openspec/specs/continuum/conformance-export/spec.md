# continuum/conformance-export Specification

## Purpose

The export of the conformance analysis (UC-20, US-120 AC3): a CSV per section (ABB coverage, standards drift, technology diversity) with a row limit and formula escaping, a localized PDF report with an executive summary and the top 3 risks, the configurable embedded font, the audit of each export and its rate limit.

## Requirements

### Requirement: CSV export per section

`exportContinuumAnalysis` with `format=csv` SHALL return one section (coverage, drift or diversity) of the scope as UTF-8 CSV with a header in the reader's language, formula-like values prefixed with `'`, and at most 10000 rows followed by a truncation line. A missing or unknown section SHALL answer 400.

Trace: US-120 AC3, REQ-120, UC-20 A2, owner decision 2026-12-14

#### Scenario: Drift as CSV

- **WHEN** Kurt exports the standards drift as CSV for "Target 2027"
- **THEN** he downloads `conformance-drift-<date>.csv` with one row per drift entity of "Target 2027" and the columns of the drift

#### Scenario: Formula escaped

- **GIVEN** an entity is named "=HYPERLINK(...)", and another "CRM"
- **WHEN** Kurt exports the drift as CSV
- **THEN** the first cell starts with `'=HYPERLINK`, and "CRM" is written unchanged

#### Scenario: Row limit

- **WHEN** the drift has 10000 entries, and then 10001
- **THEN** the first CSV has 10000 rows and no truncation line, and the second 10000 rows and the line "Truncated after 10000 rows"

#### Scenario: Section missing

- **WHEN** Kurt requests `format=csv` without `section`, and with `section=summary`
- **THEN** both answers are 400 with a problem body

### Requirement: PDF report with executive summary

`exportContinuumAnalysis` with `format=pdf` SHALL return a PDF with the scope, the export time, an executive summary (gap rate, drift counts, the top 3 risks: prohibited entities, gap rate, diversity hotspots among the leaf categories) and a detail table per section of at most 500 rows, with a note pointing to the CSV beyond. A `section` SHALL answer 400.

Trace: US-120 AC3, REQ-120 AC3, UC-20 A2, owner decisions 2026-12-14 and 2026-12-16

#### Scenario: Executive summary

- **GIVEN** 3 entities use prohibited products, the gap rate is 27% and "Container Orchestration" has 3 SBBs in use
- **WHEN** Kurt exports the PDF report
- **THEN** he downloads `conformance-report-<date>.pdf` whose executive summary names 3 prohibited entities, the gap rate 27% and "Container Orchestration" among the diversity hotspots, followed by a table per section

#### Scenario: Detail table limit

- **WHEN** the drift has 500 entries, and then 501
- **THEN** the PDF drift table has 500 rows without a note, and then 500 rows and "1 more – see the CSV export"

#### Scenario: Section with PDF

- **WHEN** Kurt requests `format=pdf` with `section=drift`
- **THEN** the answer is 400

### Requirement: Language of the export

The export SHALL write its headings, labels and notes in the language of `locale` (`de` or `en`; `fr` and `it` in English; English by default) and keep names as stored; another `locale` SHALL answer 400. The font SHALL be configurable, by default the bundled Ubuntu font; a character it lacks SHALL NOT fail the export.

Trace: US-120 AC3, UC-20 A2, US-140

#### Scenario: German report

- **WHEN** Kurt exports the PDF with `locale=de`, and an entity is named "Größenrechner"
- **THEN** the headings are German, and "Größenrechner" is shown unchanged

#### Scenario: Unsupported language

- **WHEN** Kurt exports with `locale=es`
- **THEN** the answer is 400

#### Scenario: Character without glyph

- **GIVEN** an entity is named "数据平台"
- **WHEN** Kurt exports the PDF report
- **THEN** the PDF is produced

### Requirement: Configurable PDF font

The operator SHALL configure the PDF font by the path of a TrueType (TTF) file for the regular face and optionally one for bold; unset, the bundled Ubuntu font SHALL be used. A configured file that is missing, unreadable or no font SHALL fail the start with a message naming the setting and the path.

Trace: US-120 AC3, ADR-043 amendment 2026-12-16, owner decision 2026-12-16

#### Scenario: Default font

- **GIVEN** no font is configured
- **WHEN** Kurt exports the PDF report
- **THEN** the PDF embeds the Ubuntu font

#### Scenario: Configured font

- **GIVEN** the operator configures a readable TTF file as regular face
- **WHEN** Kurt exports the PDF report
- **THEN** the PDF embeds the configured font

#### Scenario: Missing font file

- **WHEN** the operator configures a regular face path that does not exist, or a file that is no font
- **THEN** the backend does not start, and the message names `oea.export.font.regular` and the path

### Requirement: Export under the rules of the analysis

The export SHALL show what the reader sees on SCR-036, with the same scope, restricted values as "Restricted" and no read through an override role. It SHALL need `entity:read`, be audited as `continuum.analysis-exported` with format, section, scope and row counts before the file is sent, and be offered on SCR-036 by the menu "Export" with the current scope.

Trace: US-120 AC3, UC-20 A2, BR-01, REQ-175, REQ-160, design D4, D5

#### Scenario: Restricted status

- **GIVEN** Michael may read the governance status of "Oracle 11g" only through an override role
- **WHEN** Michael exports the drift as CSV
- **THEN** no entity is listed for "Oracle 11g", and no `property-override-access` event is written

#### Scenario: Audited export

- **WHEN** Kurt exports the PDF report for "Target 2027"
- **THEN** the audit trail holds `continuum.analysis-exported` with the format `pdf` and the plateau

#### Scenario: Rejected export not audited

- **WHEN** Kurt requests `format=csv` without `section`
- **THEN** no `continuum.analysis-exported` event is written

#### Scenario: Without entity:read

- **WHEN** a person with only `portal:read` requests the export
- **THEN** the answer is 403

#### Scenario: Export menu

- **WHEN** Kurt chooses "Export" → "CSV – Technology diversity" on SCR-036 with the scope "Target 2027"
- **THEN** the CSV of the diversity of "Target 2027" is downloaded
