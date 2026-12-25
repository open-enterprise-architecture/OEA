# platform/message-log Specification

## Purpose

The message log under the work area of the main window: the data problems a person may see, with filters and a jump to the field, and the latest changes of the repository. Both lists follow the visibility of the reader and update live.

## Requirements

### Requirement: Read of the data problems

With `entity:read`, the system SHALL answer the missing mandatory (error) and recommended (warning) values of active entities, connections and entities proposed in an open solution, and the open issues of solutions (error), errors first, in pages of 1 to 200 with the total number. A missing value that is also an open issue SHALL be one row.

Trace: US-172 AC1, REQ-222, REQ-149, design D1, D3

#### Scenario: Missing values

- **GIVEN** "SAP ERP" has no value for the mandatory "Owner" and the recommended "Cost center"
- **WHEN** Kurt reads the data problems
- **THEN** an error names "SAP ERP", its type and "Owner", and after all errors a warning names "Cost center"

#### Scenario: Open issue of a solution

- **GIVEN** the go-live of "CRM migration" left "Owner" of "Salesforce" empty
- **WHEN** Kurt reads the data problems
- **THEN** one row names "Salesforce", "Owner" and "CRM migration"

#### Scenario: Proposed entity

- **GIVEN** the open solution "CRM migration" proposes "Salesforce" without the recommended "Cost center"
- **WHEN** Kurt reads the data problems
- **THEN** a warning names "Salesforce" and "CRM migration"

#### Scenario: Deleted entity

- **WHEN** "SAP ERP" is deleted
- **THEN** no row names it

#### Scenario: Page size

- **WHEN** a page of 200 rows and then one of 201 is requested
- **THEN** the first is answered, and the second is rejected with 400

#### Scenario: Without permission

- **WHEN** a person without `entity:read` reads the data problems
- **THEN** the request is rejected with 403

### Requirement: Filters of the data problems

The read SHALL filter by severity, by type, and by at most one view: a diagram, a solution, a catalog or an entity. The number SHALL count the matching rows. Two views SHALL be rejected with 400, an object that does not exist or that the caller may not see with 404.

Trace: US-172 AC4, REQ-222, design D1

#### Scenario: Severity and type

- **WHEN** Kurt filters by "Error" and the type "Application Component"
- **THEN** only errors of application components are answered, with their number

#### Scenario: Diagram

- **WHEN** Kurt filters by the diagram "Order to Cash"
- **THEN** only problems of the entities and connections drawn on it are answered

#### Scenario: Catalog

- **WHEN** Kurt filters by the catalog "Application landscape" of application components
- **THEN** only problems of active application components are answered, not of a subtype, whatever filters the catalog page shows

#### Scenario: Personal catalog of another person

- **WHEN** Kurt filters by a personal catalog of Anna
- **THEN** the request is rejected with 404

### Requirement: Nothing hidden in the log

A problem of a property the caller may not read for the entity SHALL be neither listed nor counted; an override role SHALL NOT widen this. A recent change SHALL name a restricted field only as "Restricted" and leave out a hidden one, by the rule of the change history, and SHALL carry no value.

Trace: US-172 AC6, REQ-160, REQ-222 AC3, REQ-224, design D2, D4

#### Scenario: Unreadable property

- **GIVEN** Franz may not read "Cost", and "Cost" is missing at "SAP ERP"
- **WHEN** he reads the data problems
- **THEN** no row and no number refers to it

#### Scenario: Connection-scoped property

- **GIVEN** Franz may read "Cost" only for applications of his unit, and it is missing at one inside and one outside of it
- **WHEN** he reads the data problems
- **THEN** only the application of his unit is listed and counted

#### Scenario: Override role

- **GIVEN** Michael holds an override role but no read role of "Cost"
- **WHEN** he reads the data problems
- **THEN** the missing "Cost" of "SAP ERP" is not listed, and no access through the override is audited

#### Scenario: Restricted field of a change

- **WHEN** Kurt changes "Cost" of "SAP ERP" and Franz reads the recent changes
- **THEN** the row shows "Restricted" instead of the field, without a value

### Requirement: Recent changes

With `entity:read`, the system SHALL answer the latest versions of all entities and connections and their deletions and restores, newest first, with time, entity, changed fields and person, in pages of 1 to 100 by cursor. A deletion and a restore of a deleted entity SHALL be rows of their own, one per operation, counting the dependent objects they took along. The rows of a deleted entity SHALL stay and show it as deleted.

Trace: US-172 AC5, REQ-224, design D4

#### Scenario: Latest change

- **WHEN** Michael changes "Owner" of "SAP ERP" and Kurt opens the tab "Recent changes"
- **THEN** the first row shows the time, "SAP ERP", "Owner" and Michael

#### Scenario: New entity

- **WHEN** Michael creates "Billing"
- **THEN** the first row says that "Billing" was created

#### Scenario: Deleted entity

- **WHEN** Michael changes "Billing" and then deletes it
- **THEN** the first row says that Michael deleted "Billing", the row of the change stays below it, and both show "Billing" as deleted

#### Scenario: Deletion with dependent objects

- **GIVEN** "ERP" has 3 children and 4 connections
- **WHEN** Michael deletes "ERP"
- **THEN** one row says "Deleted, with 7 dependent objects", and the children and connections have no row of their own

#### Scenario: Restore of a deleted entity

- **GIVEN** Michael deleted "ERP" with 7 dependent objects
- **WHEN** Kurt restores "ERP"
- **THEN** a row says that Kurt restored "ERP" after the deletion, with 7 dependent objects, and the row of the deletion stays

#### Scenario: Deleted, restored and deleted again

- **WHEN** Michael deletes "Billing", Kurt restores it and Michael deletes it again
- **THEN** three rows of "Billing" name the deletion, the restore and the deletion, newest first, each with its person

#### Scenario: Rejected deletion

- **WHEN** a deletion of "ERP" is rejected, e.g. for an open issue or a stale version, or fails and is rolled back
- **THEN** no row of "ERP" is added

#### Scenario: Deletion before the rows existed

- **GIVEN** "Old Interface" was deleted before the deletions were recorded
- **THEN** one row shows the deletion with its time and person, and a restore before that time has no row

#### Scenario: Next page

- **WHEN** Kurt loads more while Michael changes further entities
- **THEN** the next page continues after the last row shown, without a repeated or missing row

### Requirement: Latency of the log

With 10,000 entities, 1,000 problems and 50 concurrent sessions, the first page of 50 data problems with the number SHALL be answered within 500 ms (p95). With 200 concurrent sessions, a solved problem SHALL disappear from an open log within 2 s (p95).

Trace: US-172, REQ-226, REQ-202, owner decision 2026-12-25, design D3

#### Scenario: First page

- **GIVEN** 10,000 entities with 1,000 problems
- **WHEN** 50 sessions read the first page
- **THEN** 95 % of the reads are answered within 500 ms

#### Scenario: Solved by another person

- **GIVEN** 200 sessions have the log open
- **WHEN** Michael solves a problem
- **THEN** the row is gone within 2 s in 95 % of them

### Requirement: Log panel

With `entity:read`, pages with the frame SHALL have a log under the work area, collapsed at first. Its upper edge SHALL set its height by mouse and arrow keys from 120 to 480 px, a double click 200 px; the work area SHALL keep 240 px. Height and state SHALL be kept on the device. Below 1,024 px it SHALL lie over the work area, one of the three panels at a time. A collapsed log SHALL read nothing.

Trace: US-172 AC7, US-175, REQ-208, REQ-130, design D5

#### Scenario: Expand

- **WHEN** Kurt expands the log
- **THEN** it reads the problems once and lies under the work area, between explorer and properties

#### Scenario: Limits

- **WHEN** Kurt drags the upper edge to 119 px and then to 481 px
- **THEN** the log is 120 px and then 480 px high

#### Scenario: Low window

- **WHEN** the window gets so low that the work area would have less than 240 px
- **THEN** the log shrinks, and it has its height again when the window grows

#### Scenario: Web portal

- **WHEN** Petra, holding only `portal:read`, and Kurt, holding `entity:read` and `portal:read`, open a portal page
- **THEN** Petra has no log, and Kurt has it

### Requirement: List of the log

The tab "Validation" SHALL show severity as icon and text, entity, type, field, message and solution of each problem, with the filters severity, type and "Only this view" and the number of matching rows. "Only this view" SHALL follow the active tab and be disabled with a reason on a page without own objects. The rows SHALL be usable by keyboard with one tab stop.

Trace: US-172 AC1, AC4, REQ-222, REQ-130, design D6

#### Scenario: Only this view

- **GIVEN** the diagram "Order to Cash" is in the active tab and "Only this view" is on
- **WHEN** Kurt activates the tab of the solution "CRM migration"
- **THEN** the log lists the problems of that solution

#### Scenario: No problems

- **WHEN** no problem matches the filters
- **THEN** the log says so, with the number 0

#### Scenario: Click

- **WHEN** Kurt clicks a row once
- **THEN** the properties panel shows its entity, and the work area stays

### Requirement: Live update of the log

An open log SHALL show new and solved problems and new changes without a reload, by the rules of the live views, and SHALL keep filters, scroll position and focus. When the focused row disappears, the next one SHALL get the focus. It SHALL show at most 1,000 rows and then ask to filter.

Trace: US-172 AC3, REQ-222 AC2, REQ-198, design D7

#### Scenario: Value entered

- **GIVEN** the log names the missing "Owner" of "SAP ERP"
- **WHEN** Michael enters it
- **THEN** the row disappears from Kurt's log and the number falls by one

#### Scenario: New mandatory property

- **WHEN** an administrator makes "Cost center" mandatory
- **THEN** the log lists the entities without it as errors

#### Scenario: Many rows

- **GIVEN** 1,200 problems match
- **WHEN** Kurt loads more until 1,000 rows are shown
- **THEN** "Load more" is gone, and the log asks him to filter

#### Scenario: Collapsed

- **WHEN** entities change while the log is collapsed
- **THEN** nothing is read, and expanding shows the current state

### Requirement: Jump to the field

A double click or Enter on a missing value SHALL select the entity, expand the properties panel and set the cursor in the field. A diagram in view that draws the entity SHALL select its shape and move it into view; otherwise the change history SHALL open. A field without write access SHALL be marked and not editable. Unsaved inputs of the panel SHALL ask first.

Trace: US-172 AC2, REQ-223, REQ-210, design D8

#### Scenario: From a catalog

- **GIVEN** the properties panel is collapsed
- **WHEN** Kurt double-clicks the row of the missing "Owner" of "SAP ERP"
- **THEN** the history of "SAP ERP" opens in a tab, the panel expands, and the cursor is in "Owner"

#### Scenario: From a diagram

- **GIVEN** the open diagram draws "SAP ERP" outside the visible part
- **WHEN** Kurt presses Enter on the row
- **THEN** the diagram stays, the shape is selected and visible, and the cursor is in "Owner"

#### Scenario: Collapsed sub-process

- **GIVEN** the diagram draws "SAP ERP" only inside a collapsed sub-process
- **WHEN** Kurt double-clicks the row
- **THEN** the history opens, and the diagram is not changed

#### Scenario: Read only

- **WHEN** Franz, without `entity:write`, double-clicks the row
- **THEN** the field is marked and focused, and he cannot change it

#### Scenario: Unsaved inputs

- **GIVEN** the panel holds unsaved inputs of "Billing"
- **WHEN** Kurt double-clicks the row and answers "Stay"
- **THEN** the panel still shows "Billing", and no tab opens

#### Scenario: Entity deleted meanwhile

- **WHEN** "SAP ERP" was deleted before the double click
- **THEN** the panel shows it as in the details of a deleted entity

### Requirement: Jump to an open issue

A double click or Enter on an open issue of a solution SHALL select the entity and open the solution with the dialog of its open issues and the cursor at this issue, as the entity is blocked. Without permission to resolve, or for an issue no longer pending, it SHALL show the issue in the solution's list. A recent change SHALL open the history of its entity.

Trace: US-172 AC2, AC5, US-153, REQ-223, REQ-224 AC2, design D8

#### Scenario: Open issue

- **WHEN** Kurt double-clicks the open issue "Owner" of "Salesforce" from "CRM migration"
- **THEN** "CRM migration" opens with its open issues, and the cursor is in the field of this issue

#### Scenario: Resolved meanwhile

- **WHEN** the issue was resolved before Kurt's double click reached the solution
- **THEN** "CRM migration" opens without the dialog, and its list shows the issue as resolved

#### Scenario: Without permission to resolve

- **WHEN** Franz, without `solution:write` and `entity:write`, double-clicks the open issue
- **THEN** "CRM migration" opens with the issue focused in its list, and no dialog opens

#### Scenario: Recent change

- **WHEN** Kurt double-clicks a row of the tab "Recent changes"
- **THEN** the history of the entity opens in a tab, and the panel shows the entity
