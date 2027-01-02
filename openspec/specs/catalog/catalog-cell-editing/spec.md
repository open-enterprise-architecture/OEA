# catalog/catalog-cell-editing Specification

## Purpose

Defines how the values of existing entities are changed in the cells of a catalog: the keys, the save, the cells that cannot be edited, and changes of others meanwhile.

## Requirements

### Requirement: Edit a cell

In a catalog, F2 or Enter on a selected cell SHALL let holders of `entity:write` change the name, the description or a property value in the cell. Leaving the cell or Enter SHALL save a changed value as one new version, audited as from the properties panel, and the panel SHALL show it. An unchanged value SHALL write nothing. The web portal SHALL offer no editing.

Trace: US-190 AC1, REQ-244 AC1, AC3, design D1, D3, D5

#### Scenario: Change a value

- **GIVEN** Kurt holds `entity:write` and selected the cell "Vendor" of "ERP"
- **WHEN** he presses F2, types "Oracle" and clicks elsewhere
- **THEN** "ERP" has one new version, and the row and the properties panel show "Oracle"

#### Scenario: Nothing changed

- **WHEN** Kurt opens a cell and leaves it without a change
- **THEN** nothing is written

#### Scenario: Reader

- **GIVEN** Franz holds only `entity:read`
- **WHEN** he presses F2 on a name
- **THEN** no input opens, and Enter opens the change history as before

### Requirement: Keys while editing

Tab and Shift+Tab SHALL save and edit the next or previous cell the person can change, across rows; Enter SHALL save and select the cell; Shift+Enter SHALL start a new line in a text; Esc SHALL restore the old value. On a selected cell, the arrow keys SHALL move to the next cell in that direction.

Trace: US-190 AC2, REQ-244, design D2

#### Scenario: Along the row

- **GIVEN** the columns are name, external ID and vendor, and Kurt edits the name of "ERP"
- **WHEN** he presses Tab
- **THEN** the name is saved and the vendor is edited

#### Scenario: Next row

- **GIVEN** Kurt edits the last cell of "CRM System" he can change
- **WHEN** he presses Tab
- **THEN** the first cell of "ERP" he can change is edited, and the panel shows "ERP"

#### Scenario: Old value

- **WHEN** Kurt changes a value and presses Esc
- **THEN** the cell shows the old value, and nothing is written

### Requirement: Mouse on a cell

In such a catalog a click on a cell SHALL select its entity and a double click SHALL open its change history in a new tab; neither SHALL edit.

Trace: US-190 AC3, design D2

#### Scenario: Double click on a value

- **WHEN** Kurt double-clicks the status of "ERP"
- **THEN** the change history of "ERP" opens, and no input opens

### Requirement: Cells that cannot be edited

F2 on an attribute of a joined entity or of an end of a connection, a system field, a restricted property, a locked field of an imported entity, a deleted entity or a value the person may not write SHALL open no input and SHALL say why in the cell.

Trace: US-190 AC4, REQ-244 AC2, REQ-160, design D6

#### Scenario: Joined entity

- **WHEN** Kurt presses F2 on the protocol of a joined interface
- **THEN** the cell says that the value belongs to another entity

#### Scenario: Imported entity

- **GIVEN** "ERP" was imported with a package
- **WHEN** Kurt presses F2 on its name
- **THEN** the cell says that the package locks it, and properties of the organization can still be edited

### Requirement: Rejected cell

When a save is rejected, nothing SHALL be stored; the cell SHALL stay open with the input and the reason, and no other cell SHALL open. Sorting, filtering and paging SHALL wait for the save and SHALL not happen after a rejection. Closing the tab or logging out SHALL ask for the unsaved input.

Trace: US-190 AC5, REQ-244, US-173 AC5, design D3

#### Scenario: Mandatory value cleared

- **GIVEN** "Owner" is mandatory
- **WHEN** Kurt clears it in the table and presses Tab
- **THEN** nothing is stored, the cell names the missing value, and no other cell is edited

#### Scenario: Missing connection

- **GIVEN** "ERP" lacks its mandatory connection to a domain
- **WHEN** Kurt changes its vendor in the table
- **THEN** nothing is stored, the cell names the connection, and the panel offers to add it

#### Scenario: Sort with an invalid value

- **GIVEN** a cell was rejected
- **WHEN** Kurt clicks a column header
- **THEN** the order stays, and the input stays

### Requirement: Cell changed by others meanwhile

When somebody else changed another field, the value SHALL be saved with the new version. When the same field was changed, nothing SHALL be stored; the cell SHALL show the other value with "Take over" and "Keep mine", and the next save SHALL store the own value.

Trace: US-190 AC6, US-174 AC5, design D4

#### Scenario: Other field

- **GIVEN** Kurt edits the vendor of "ERP"
- **WHEN** Anna saves its status and Kurt leaves the cell
- **THEN** "ERP" has both values

#### Scenario: Same field

- **GIVEN** Kurt typed the vendor "Oracle"
- **WHEN** Anna saved "Microsoft" and Kurt leaves the cell
- **THEN** nothing is stored and the cell shows "Microsoft" beside his input, and the next save stores "Oracle"

### Requirement: Rows while editing

While a cell is open, changes of others SHALL NOT read the rows again; they SHALL be read once it is closed, and the focus SHALL stay on the cell of the same entity.

Trace: REQ-244, REQ-198, design D5

#### Scenario: Sorted column

- **GIVEN** the table is sorted by vendor
- **WHEN** Kurt changes the vendor of "ERP" and presses Enter
- **THEN** the row moves to its new place, and its cell has the focus
