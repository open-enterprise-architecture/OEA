# catalog/catalog-capture Specification

## Purpose

Defines the capture of a new entity in a row of the catalog: the fields of the row and of the properties panel, what has to be there before saving, discarding, and the check of the name.

## Requirements

### Requirement: New row in the catalog

The catalog SHALL show holders of `entity:write` a plus icon that opens a new row at the top of the table with the focus in the name and shows the same new entity in the properties panel. Tab and Shift+Tab SHALL reach the columns the person can fill and pass the others. A connection catalog and the web portal SHALL have no plus icon.

Trace: US-069 AC1, AC2, AC8, REQ-066 AC1, design D3

#### Scenario: Through the columns

- **GIVEN** the columns name, external ID and status
- **WHEN** Kurt clicks the plus icon, enters "SAP ERP" and presses Tab
- **THEN** the focus is in the status, and the panel shows "SAP ERP"

#### Scenario: Empty catalog

- **WHEN** the plus icon is clicked in a catalog without entities
- **THEN** the table shows the new row

#### Scenario: Reader

- **WHEN** a person without `entity:write` opens the catalog
- **THEN** there is no plus icon

### Requirement: Mandatory information of the new row

The row and the panel SHALL mark mandatory values and mandatory connections. While something is missing, nothing SHALL be saved and the row SHALL name what is missing; each entry SHALL lead to its field. When everything is there, saving SHALL write the entity and its connections together.

Trace: US-069 AC3, AC4, REQ-066 AC1 to AC3, design D3, D4

#### Scenario: Field without a column

- **GIVEN** the mandatory property "Owner" has no column
- **WHEN** Kurt presses Enter in the row with only a name
- **THEN** nothing is saved, the row names "Owner", and choosing it puts the focus into the field in the panel

#### Scenario: Complete

- **WHEN** name, mandatory value and domain are filled and Kurt presses Enter
- **THEN** one entity with its connection exists, it stands in the catalog, and the next empty row is open

#### Scenario: Rejected by the server

- **WHEN** the server rejects a value
- **THEN** the message stands at its field and the inputs stay

### Requirement: Discarding the new row

Esc or "Discard" SHALL remove the row without writing anything. Closing the tab, leaving or logging out with a filled row SHALL ask first.

Trace: US-069 AC5, REQ-066 AC4, design D3, D4

#### Scenario: Esc

- **WHEN** Kurt presses Esc in the filled row
- **THEN** the row is gone, no request was sent, and the focus is on the plus icon

#### Scenario: Close the tab

- **WHEN** he closes the tab with a filled row
- **THEN** the question about unsaved inputs names the new entity, and an empty row does not ask

### Requirement: Existing name

Before saving, the row SHALL name the entities of the type with the same name, ignoring case, and SHALL save only after "Create anyway". Another name SHALL ask anew.

Trace: US-069 AC6, design D5

#### Scenario: Same name

- **GIVEN** "SAP ERP" exists
- **WHEN** Kurt enters "sap erp" and presses Enter
- **THEN** the row names "SAP ERP" and nothing is saved until he chooses "Create anyway"

#### Scenario: Saved but not shown

- **WHEN** the saved entity does not match the filter of the catalog
- **THEN** a notice says that it was saved and is not in the rows shown
