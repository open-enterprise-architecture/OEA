## MODIFIED Requirements

### Requirement: One frame for every view

With `entity:read` or `portal:read`, every page SHALL show the menu bar at the top, the explorer on the left, the pages in the work area and the properties panel on the right. Pages for login, setup and a required password or second factor SHALL show without panels. Pages SHALL stay when the session ends.

Trace: US-175 AC1, US-170 AC1, SCR-010, design D1, US-173 AC7, US-164 AC1, design D1 of us-173-work-area-tabs, design D3 of us-175-portal-frame

#### Scenario: Different pages

- **WHEN** Kurt opens a catalog, a dashboard, a diagram, a solution and the authorization roles one after the other
- **THEN** menu bar, explorer, work area and properties panel stay at the same place

#### Scenario: Long page

- **WHEN** Kurt scrolls down a long catalog
- **THEN** only the work area moves; explorer and properties stay

#### Scenario: Required password change

- **WHEN** Franz logs in and has to change his password
- **THEN** the page shows without explorer and properties

#### Scenario: Portal beside a catalog

- **GIVEN** a catalog and a page of the web portal are side by side
- **WHEN** Kurt clicks into the portal page and then into the catalog
- **THEN** the properties panel stays in place, also when the portal alone is in view

### Requirement: Select and open

A click on an entity name SHALL select it and keep the page; a double click or Enter SHALL also open its history, on a portal page its portal view, in a tab. A click on a catalog or diagram in the explorer SHALL do both. Names in dialogs and panels and navigating SHALL NOT change the selection. Unsaved panel inputs SHALL ask first. Logout or another person SHALL clear it, a session end not.

Trace: US-170 AC2, AC7, US-173 AC1, US-174 AC6, US-175 AC3, design D7

#### Scenario: Select in a catalog

- **WHEN** Kurt clicks the name "SAP ERP" in a catalog
- **THEN** the properties panel shows "SAP ERP", and page, filter and scroll position of the catalog stay

#### Scenario: Navigate

- **GIVEN** "SAP ERP" is selected
- **WHEN** Kurt opens the page "Solutions" from the menu
- **THEN** the properties panel still shows "SAP ERP"

#### Scenario: Change the tab

- **GIVEN** "SAP ERP" is selected
- **WHEN** Kurt activates the tab of another page
- **THEN** the properties panel still shows "SAP ERP"

#### Scenario: Open the history

- **WHEN** Kurt double-clicks the name "SAP ERP" in a catalog, and then in a catalog of the web portal
- **THEN** first the change history and then the portal view of "SAP ERP" open in a new tab of the work area, and the properties panel shows the current state of "SAP ERP"

#### Scenario: Name in a dialog

- **GIVEN** "SAP ERP" is selected
- **WHEN** Kurt clicks "CRM Cloud" in the dialog "Add existing" of a diagram
- **THEN** the dialog takes "CRM Cloud", and the properties panel still shows "SAP ERP"

#### Scenario: Another person logs in

- **GIVEN** Kurt selected "SAP ERP" and logged out
- **WHEN** Franz logs in in the same browser tab
- **THEN** nothing is selected
