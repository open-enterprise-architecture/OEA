# catalog/catalog-export Specification

## Purpose

Defines the export of the result of a catalog as a CSV file in the client and the web portal: content and format, language, visibility, limits of rows, size and time, the audit, and the button on SCR-020 and SCR-050.

## Requirements

### Requirement: Export of the shown result

`exportCatalog` SHALL return the result of a catalog as a CSV file with a header row, the shown columns in their order, and the rows of all pages, with the view, filters, join modes and sorting of the request under the rules of the catalog query. Without rows the file SHALL have the header row only. It SHALL need `entity:read`.

Trace: US-181 AC1–AC3, US-068 AC3, AC4, REQ-227 AC1, AC2, REQ-064 AC3, AC4, owner decision 2026-12-30

#### Scenario: Filtered data flows

- **GIVEN** the catalog "Data Flow Overview" shows 3 rows after filtering and is sorted by name
- **WHEN** Lukas exports it as CSV
- **THEN** the file has one header row and the 3 rows, with the shown columns in their order and the same sorting

#### Scenario: Rows of all pages

- **GIVEN** a filtered catalog with 120 rows and a page size of 50
- **WHEN** Lukas exports it from page 2
- **THEN** the file has all 120 rows, each once

#### Scenario: Empty result

- **WHEN** Lukas exports a catalog whose filter matches no row
- **THEN** the file has the header row only

#### Scenario: Columns of a view

- **GIVEN** the view "GDPR" shows the columns "Name" and "Personal data categories"
- **WHEN** Lukas exports the catalog with this view
- **THEN** the file has these two columns only, without a column for the ID

#### Scenario: Invalid request

- **WHEN** an API call exports the catalog with a filter on an unknown column
- **THEN** the response is 400 naming `filter`

#### Scenario: Personal catalog of another person

- **WHEN** Lukas exports the personal catalog of Kurt
- **THEN** the response is 404

### Requirement: Joins in the file

The columns of a join SHALL follow the primary columns, headed by the name of the join and the column. In mode `rows` every join result SHALL be a row; in mode `aggregate` a cell SHALL hold the values of all results, separated by a semicolon and a space.

Trace: US-181 AC1, REQ-227 AC1

#### Scenario: Aggregate join

- **GIVEN** "CRM System" has the interfaces "REST API" and "SFTP Export", and the join "Interfaces" is in mode `aggregate`
- **WHEN** Lukas exports the catalog
- **THEN** the column "Interfaces: Name" of "CRM System" holds `REST API; SFTP Export`

#### Scenario: Rows join

- **WHEN** Lukas exports the same catalog with "Interfaces" in mode `rows`
- **THEN** the file has one row of "CRM System" per interface

### Requirement: Format of the file

The file SHALL be UTF-8 with a byte order mark, commas, CRLF line ends and quoted cells where needed. A text a spreadsheet program would evaluate SHALL be prefixed with `'`, headers included; a number SHALL stay unchanged. The file name SHALL hold the name of the catalog and the date.

Trace: US-181 AC1, AC5, REQ-227 AC4

#### Scenario: Formula neutralized

- **GIVEN** entities named "=1+1", "+1", "-1", "@SUM(A1)" and "CRM"
- **WHEN** Lukas exports the catalog
- **THEN** the first four names start with `'`, and "CRM" is written unchanged

#### Scenario: Negative number

- **GIVEN** a column of type integer with the value -5
- **WHEN** Lukas exports the catalog
- **THEN** the cell is `-5`

#### Scenario: Comma, quote and line break

- **GIVEN** a description with a comma, a double quote and a line break
- **WHEN** Lukas exports the catalog
- **THEN** a CSV reader gets the description back unchanged as one cell

### Requirement: Language of the file

Headers and values of enumerations SHALL be written in the language of `locale`, as the catalog page shows them; a configured header SHALL be written as configured, and a value without a label as stored. Without `locale` the file SHALL be English; another value than `de`, `en`, `fr` or `it` SHALL answer 400.

Trace: US-181 AC1, US-140, US-172

#### Scenario: German file

- **GIVEN** the property "Status" has the German label "Zustand" and its value "active" the German label "aktiv"
- **WHEN** Lukas exports the catalog with the interface in German
- **THEN** the header is "Zustand" and the value "aktiv"

#### Scenario: Unsupported language

- **WHEN** an API call exports the catalog with `locale=es`
- **THEN** the response is 400

### Requirement: Limit of the file

A file SHALL have at most 50,000 rows and 50 MB. A longer result SHALL be cut, and a last line SHALL say after how many rows; the answer SHALL tell the client that it was cut. All rows SHALL come from one state of the repository.

Trace: US-181, REQ-227, REQ-186, owner decision 2026-12-30

#### Scenario: Row limit

- **WHEN** a catalog has 50,000 rows, and then 50,001
- **THEN** the first file has 50,000 rows and no further line, and the second 50,000 rows and the line "Truncated after 50000 rows", and only its answer carries `X-OEA-Truncated: true`

#### Scenario: Size limit

- **WHEN** the next row would exceed the size limit
- **THEN** the file ends with the rows before it and the line naming their number

### Requirement: Time limit of the export

An export whose statement exceeds the limit of the catalog query, or that takes longer than 50 seconds in total, SHALL be answered with 503 `query-timeout`, SHALL send no file and SHALL be audited as `catalog.query-timeout`. At most 4 exports SHALL be built at the same time per backend instance; a further one SHALL be answered with 429 and `Retry-After`, without a file.

Trace: REQ-186

#### Scenario: Export takes too long

- **WHEN** an export exceeds a time limit
- **THEN** the response is 503 with the problem type `urn:oea:problem:query-timeout`, no file is sent, and `catalog.query-timeout` names the catalog and the exceeded limit

#### Scenario: Fifth export at the same time

- **GIVEN** 4 exports of different readers are being built
- **WHEN** Kurt starts a fifth
- **THEN** the response is 429 with `Retry-After`, and no `catalog.exported` event is written for it

### Requirement: Visibility of the export

The file SHALL hold only what the catalog query shows the reader: a column on a property the reader may not read SHALL be empty, and a connection-scoped value SHALL be written only in the reader's scope. Values read through an override role SHALL be audited as `property-override-access`.

Trace: US-181 AC4, REQ-227 AC3, REQ-126, REQ-127, REQ-128, REQ-160

#### Scenario: Restricted column

- **GIVEN** the catalog shows `investmentCost`, which Lukas may not read
- **WHEN** Lukas exports it
- **THEN** the column has its header and empty cells

#### Scenario: Override role

- **GIVEN** Anna reads `investmentCost` only through an override role
- **WHEN** Anna exports the catalog
- **THEN** the file has the values, and `property-override-access` names the property, the entities and that they were exported

### Requirement: Deleted rows in the export

With `includeDeleted` the export SHALL hold the deleted rows too and a last column "Deleted" with the time of deletion, empty for active rows; it SHALL need `entity:restore`. Without it the file SHALL have neither.

Trace: ADR-019, US-181 AC1

#### Scenario: Show deleted

- **GIVEN** "Legacy CRM" is deleted, and Petra, holding `entity:restore`, has "Show deleted" switched on
- **WHEN** Petra exports the catalog
- **THEN** the file has the row "Legacy CRM" with its time of deletion in the column "Deleted"

#### Scenario: Without entity:restore

- **WHEN** an API call by Anna, without `entity:restore`, exports with `includeDeleted=true`
- **THEN** the response is 403

#### Scenario: Without "Show deleted"

- **WHEN** Petra exports the catalog with "Show deleted" switched off
- **THEN** the file has neither the row "Legacy CRM" nor the column "Deleted"

### Requirement: Export in the portal

`exportPortalCatalog` SHALL export a shared catalog for a reader with `portal:read`, with the configured columns, the default join modes and the sort of the request, under the rules above. A personal or unknown catalog SHALL be answered with 404.

Trace: US-181, REQ-227, owner decision 2026-12-30

#### Scenario: Portal reader

- **GIVEN** Petra holds only the role `portal-reader`
- **WHEN** she exports the shared catalog "Application Inventory" on SCR-050
- **THEN** the file has the columns and rows she sees there on all pages

#### Scenario: Personal catalog

- **WHEN** Petra or Kurt exports Kurt's personal catalog through the portal
- **THEN** the response is 404

#### Scenario: Export of the client with portal rights only

- **WHEN** Petra calls `exportCatalog`
- **THEN** the response is 403

### Requirement: Audit of the export

Every export SHALL be audited as `catalog.exported` with the channel, the number of rows and whether the file was cut, before the file is sent; if the event cannot be written, no file SHALL be sent. The event SHALL hold no filter values. A rejected export SHALL NOT write it.

Trace: REQ-175, ADR-033

#### Scenario: Audited export

- **WHEN** Lukas exports "Data Flow Overview" with 3 rows
- **THEN** the audit trail holds `catalog.exported` with the catalog, the channel `catalog` and 3 rows

#### Scenario: Rejected export

- **WHEN** an export is rejected with 400
- **THEN** no `catalog.exported` event is written

### Requirement: Export button

SCR-020 and SCR-050 SHALL offer "Export as CSV" to every reader of the catalog. It SHALL export the state the page shows in the language of the interface, SHALL be blocked while a file is built, and SHALL announce the file name, a cut file or the reason of a failure.

Trace: US-181 AC1, UC-06, UC-08

#### Scenario: Export with the state of the page

- **GIVEN** the page shows a view, two filters, a join in rows and a descending sort
- **WHEN** Lukas chooses "Export as CSV"
- **THEN** the export is requested with exactly this state, and the message names the downloaded file

#### Scenario: Cut file

- **WHEN** the file was cut
- **THEN** the message says that it does not hold all rows

#### Scenario: Too many exports

- **WHEN** the export is answered with 429
- **THEN** nothing is downloaded, and the message asks to try again later

### Requirement: Labels in the portal catalog

The catalog page of the portal SHALL show the headers and the values of enumerations in the language of the interface, by the rules of the catalog page of the client.

Trace: US-140, US-172, SCR-050

#### Scenario: German portal

- **GIVEN** the property "Status" has the German label "Zustand" and its value "active" the German label "aktiv"
- **WHEN** Petra opens "Application Inventory" in the portal with the interface in German
- **THEN** the table shows the header "Zustand" and the value "aktiv"
