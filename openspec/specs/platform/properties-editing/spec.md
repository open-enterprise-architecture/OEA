# platform/properties-editing Specification

## Purpose

Defines how the selected object is changed in the properties panel of the main window: an entity of the repository, an entity in a solution, and name and description of a diagram, a catalog or a dashboard.

## Requirements

### Requirement: Edit the selected entity

Outside a diagram canvas, the properties panel SHALL offer inputs for the name, the description and the property values of the selected entity that the person may change, in every view and next to an open change history. "Save" SHALL store all changed fields as one new version; every open view SHALL show it without a reload.

Trace: US-174 AC1, REQ-215 AC1, design D1, D4, D9

#### Scenario: Correct a value from a catalog

- **GIVEN** Kurt holds `entity:write` and selected "SAP ERP" in a catalog
- **WHEN** he changes "Owner" in the panel and saves
- **THEN** "SAP ERP" has one new version, and the catalog shows the new value without a reload

#### Scenario: Next to the history

- **GIVEN** the change history of "SAP ERP" shows version 2 of 4
- **WHEN** Kurt changes "Owner" in the panel and saves
- **THEN** the history lists version 5, and version 2 is unchanged

#### Scenario: From the lineage

- **GIVEN** Kurt selected "SAP ERP" in the lineage
- **WHEN** he changes its name and saves
- **THEN** the lineage shows the new name and keeps its expanded levels

### Requirement: Edit in a solution

For an entity selected in a solution that is not completed, the panel SHALL capture the change in the solution for a person with `solution:write` and leave the repository unchanged. Changes the solution already holds SHALL stay. An entity proposed by this solution SHALL be changed in its delta. A connection, a retiring entity and a proposal of another solution SHALL be read-only.

Trace: US-174 AC2, REQ-215 AC2, design D2, D4

#### Scenario: First change of an entity

- **GIVEN** Michael selected "SAP ERP" in the solution "CRM Migration", which does not change it yet
- **WHEN** he changes "Status" and saves
- **THEN** the solution holds the change of "Status", and "SAP ERP" in the repository keeps its version

#### Scenario: Further change

- **GIVEN** the solution already changes "Status" of "SAP ERP"
- **WHEN** Michael changes "Owner" and saves
- **THEN** the solution holds both changes

#### Scenario: Proposed entity

- **GIVEN** the solution proposes "CRM Cloud"
- **WHEN** Michael changes its description in the panel and saves
- **THEN** the proposal has the new description, and no entity is created

#### Scenario: Completed solution

- **GIVEN** the solution is implemented
- **WHEN** Michael selects "SAP ERP" in it
- **THEN** the panel has no input fields and says that the solution is completed

### Requirement: Values that cannot be changed

A value the person may read but not change SHALL show as text, a value they may not read as "Restricted". Without any field they may change, the panel SHALL have no input field and no "Save". A deleted entity SHALL be read-only, and an imported one except for the properties of the organization.

Trace: US-174 AC3, REQ-215 AC3, REQ-160, REQ-162, design D2

#### Scenario: Only reading

- **GIVEN** Franz holds only `entity:read`
- **WHEN** he selects "SAP ERP"
- **THEN** the panel shows the values without input fields

#### Scenario: Restricted property

- **GIVEN** Kurt may not read "Cost"
- **WHEN** he changes "Owner" and saves
- **THEN** "Cost" shows as "Restricted", its value is not sent, and it stays as it is

### Requirement: Rejected inputs

When a save is rejected, nothing SHALL be stored, all inputs SHALL stay, and the message SHALL stand at the field it concerns, else above the buttons. The first field with a message SHALL get the focus.

Trace: US-174 AC4, REQ-215 AC4, design D6

#### Scenario: Mandatory value cleared

- **GIVEN** "Owner" is mandatory
- **WHEN** Kurt clears it, changes "Status" and saves
- **THEN** neither is stored, the message stands at "Owner", and both inputs stay

#### Scenario: Entity with an open issue

- **GIVEN** a solution holds an open issue on "SAP ERP"
- **WHEN** Kurt saves a change
- **THEN** nothing is stored, and the message names the solution

### Requirement: Changed by others meanwhile

While the panel holds inputs, a change of others SHALL be merged field by field: a field the person did not touch follows, a field both changed SHALL keep the own value and show the other one with "Take over" and "Keep mine". The next save SHALL store the own value. A conflict not shown yet SHALL stop a save first.

Trace: US-174 AC5, REQ-198, design D5

#### Scenario: Other attribute

- **GIVEN** Kurt changed "Owner" in the panel, not saved
- **WHEN** Anna saves a new "Status" and Kurt then saves
- **THEN** the entity has both values

#### Scenario: Same attribute

- **GIVEN** Kurt changed "Owner" to "Sales", not saved
- **WHEN** Anna saves "Owner" as "Finance"
- **THEN** the panel keeps "Sales" and shows a notice with "Finance", and saving stores "Sales"

#### Scenario: Conflict found by the save

- **GIVEN** Anna saved "Owner" as "Finance" and the panel does not know it yet
- **WHEN** Kurt saves "Sales"
- **THEN** nothing is stored, the notice shows, and the next save stores "Sales"

#### Scenario: Deleted meanwhile

- **GIVEN** the panel holds an input for "SAP ERP"
- **WHEN** Anna deletes "SAP ERP"
- **THEN** the input stays with a message, and it cannot be saved

### Requirement: Another selection asks for unsaved inputs

When the panel holds unsaved inputs and another object is selected, the client SHALL ask whether to save, discard or stay. The new object SHALL show only after a successful save or "Discard". Collapsing the panel, changing tabs and navigating SHALL keep the inputs without a question. When the session ends, the same person SHALL find them after logging in; a logout and another person SHALL clear them.

Trace: US-174 AC6, REQ-216 AC1, AC3, design D7

#### Scenario: Stay

- **GIVEN** the panel holds an unsaved value of "SAP ERP"
- **WHEN** Kurt clicks "CRM Cloud" and chooses "Stay"
- **THEN** the panel shows "SAP ERP" with his input

#### Scenario: Save first

- **GIVEN** the panel holds an unsaved value of "SAP ERP"
- **WHEN** Kurt clicks "CRM Cloud" and chooses "Save"
- **THEN** the value is stored and the panel shows "CRM Cloud"

#### Scenario: Failed save

- **GIVEN** the panel holds an invalid value of "SAP ERP"
- **WHEN** Kurt clicks "CRM Cloud" and chooses "Save"
- **THEN** the panel keeps "SAP ERP", his input and the message

#### Scenario: Session ended

- **GIVEN** the panel holds an unsaved value and the session of Kurt ends
- **WHEN** Kurt logs in again in the same browser tab
- **THEN** the panel shows "SAP ERP" with his input

#### Scenario: Another person

- **GIVEN** the panel holds an unsaved value and the session of Kurt ends
- **WHEN** Franz logs in in the same browser tab
- **THEN** nothing is selected, and the input of Kurt is gone

### Requirement: Edit a diagram, a catalog or a dashboard

For a selected diagram, catalog or dashboard that the person may change, the panel SHALL offer inputs for name and description and save them by the rules of its page; the requirements for rejected inputs, changes of others and unsaved inputs SHALL apply. Open pages and the explorer SHALL show the new name.

Trace: US-174 AC7, design D3, D8

#### Scenario: Rename a catalog

- **GIVEN** Kurt holds `catalog:manage` and selected the catalog "Applications" in the explorer
- **WHEN** he changes the name to "Application Inventory" and saves
- **THEN** explorer, tab and page show "Application Inventory"

#### Scenario: Name taken

- **WHEN** Kurt saves a name that another catalog has
- **THEN** nothing is stored, and the message stands at the name

#### Scenario: No permission

- **GIVEN** Franz holds only `entity:read`
- **WHEN** he selects an instance catalog
- **THEN** the panel shows name and description without input fields

#### Scenario: Diagram open in the editor

- **GIVEN** the diagram "Order to Cash" is open with unsaved shapes
- **WHEN** Kurt changes its name in the panel and saves
- **THEN** the page shows the new name, keeps the shapes, and they can be saved
