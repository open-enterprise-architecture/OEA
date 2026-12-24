# platform/live-views Specification

## Purpose

Open catalogs, dashboards, entity details and web portal pages follow the committed changes of others without a reload and without disturbing the reader.

## Requirements

### Requirement: Views follow changes

An open catalog, dashboard, entity details view and their web portal pages SHALL show a committed change that concerns them within 2 seconds (p95) without a reload. Filter, sort, page, scroll position, focus and open tab SHALL stay. New and changed rows, figures and fields SHALL be highlighted for 3 seconds and announced to assistive technology.

Trace: US-167 AC1, AC2, AC3, AC6, REQ-198 AC2, AC4, REQ-202 AC3, REQ-130, design D7, D8

#### Scenario: New row in a catalog

- **GIVEN** Franz has "Application landscape" open on page 2, filtered by status and sorted by name
- **WHEN** Kurt creates an application component that matches the filter
- **THEN** the row appears highlighted at its place, and filter, sort, page and scroll position stay

#### Scenario: Row no longer matches

- **WHEN** Kurt changes the status of a shown component so that the filter excludes it
- **THEN** the row disappears from Franz's catalog

#### Scenario: Dashboard figure

- **GIVEN** Anna has a dashboard open that counts applications by status
- **WHEN** an application changes its status
- **THEN** the figures update without a reload

#### Scenario: Entity details

- **GIVEN** Franz has the tab "Overview" of "SAP ERP" open
- **WHEN** Kurt changes its description
- **THEN** Franz sees the new description highlighted on the same tab

#### Scenario: Documentation tab

- **GIVEN** Franz has the tab "Documentation" of "SAP ERP" open
- **WHEN** Kurt starts a document for "SAP ERP", changes its progress, discards it, reassigns it to another entity or takes it live
- **THEN** the tab shows the new state of the list within 2 seconds, without a reload

#### Scenario: Diagrams tab

- **GIVEN** Franz has the tab "Diagrams" of "SAP ERP" open
- **WHEN** Kurt adds "SAP ERP" to a diagram, removes it, saves the layout of a diagram that shows it, or renames, deletes or restores such a diagram
- **THEN** the tab shows the changed list of diagrams within 2 seconds

#### Scenario: Shape only moved

- **WHEN** Kurt only moves or resizes a shape of "SAP ERP" in a diagram
- **THEN** Franz's tab "Diagrams" does not read again

#### Scenario: Web portal

- **WHEN** a shared catalog, a dashboard or an entity open in the web portal, its documents included, is concerned by a change
- **THEN** the page updates as in the client

#### Scenario: Unrelated change

- **WHEN** an entity of a type changes that Franz's catalog neither lists nor joins
- **THEN** his catalog does not read again

### Requirement: Changed or deleted definition

A view SHALL show the new columns, widgets and name when its catalog or dashboard was changed by another person, and the message of a missing object when it was deleted or the reader may no longer read it.

Trace: US-167 AC4, design D7

#### Scenario: Columns changed

- **WHEN** the owner of the catalog Franz has open adds a column
- **THEN** Franz's catalog shows the new column

#### Scenario: Dashboard deleted

- **WHEN** Kurt deletes the dashboard Anna has open
- **THEN** Anna sees that the dashboard no longer exists

### Requirement: Work in progress is kept

A view SHALL NOT read again while a dialog is open, a save runs or a dashboard is being arranged; it SHALL read once when that ends. A hidden browser tab and a page in a tab of the work area that is not in view SHALL NOT read and SHALL read once when they come into view. A failed background read SHALL leave the shown data in place.

Trace: US-167 AC5, design D7, US-173 AC3, design D7 of us-173-work-area-tabs

#### Scenario: Arranging widgets

- **GIVEN** Kurt arranges the widgets of a dashboard
- **WHEN** an entity changes that a widget counts
- **THEN** his arrangement stays, and the figures update after he ended the edit mode

#### Scenario: Many changes

- **WHEN** 50 changes that concern a catalog are committed within 2 seconds
- **THEN** the open catalog reads at most twice

#### Scenario: Tab of the work area in the background

- **GIVEN** a catalog is open in a tab that is not in view
- **WHEN** 20 changes that concern it are committed, and Kurt then activates the tab
- **THEN** the catalog read nothing meanwhile, and reads once when it is shown

### Requirement: Interrupted stream

A browser SHALL use one stream for all tabs of a person. After a reconnect, every visible live view SHALL read once. When the stream is interrupted for more than 10 seconds, the view SHALL say so and SHALL stay usable.

Trace: US-167 AC8, design D6, D8

#### Scenario: Reconnect

- **GIVEN** Franz's connection was lost for 30 seconds and the catalog says that live updates are interrupted
- **WHEN** the connection returns
- **THEN** the catalog shows the changes made meanwhile, and the notice disappears

#### Scenario: Several tabs

- **WHEN** Franz has seven tabs open and closes the one that holds the stream
- **THEN** another tab opens the stream, and all tabs keep updating

### Requirement: Solutions follow changes

The open page of a solution and the entity details in the state of a solution SHALL show a committed change of that solution, and of an entity they show, within 2 seconds (p95) without a reload, by the rules of the other live views. While the dialog "Modify entity" is open, the page behind it SHALL wait and read once when it closes.

Trace: US-168 AC9, REQ-198, REQ-202 AC3, design D5

#### Scenario: Delta appears

- **GIVEN** Franz has the solution "CRM migration" open
- **WHEN** Kurt captures a delta in it
- **THEN** the delta appears highlighted in Franz's list, and his open section and scroll position stay

#### Scenario: Entity in the state of a solution

- **GIVEN** Franz has the details of "SAP ERP" in the state of "CRM migration" open
- **WHEN** Kurt changes the description of "SAP ERP" in that solution
- **THEN** Franz sees the new description

#### Scenario: Go-live of another solution

- **GIVEN** Franz has the solution "CRM migration" open, whose baseline shows "SAP ERP"
- **WHEN** another solution that changes "SAP ERP" goes live
- **THEN** Franz's baseline shows the new state of "SAP ERP" without a reload
