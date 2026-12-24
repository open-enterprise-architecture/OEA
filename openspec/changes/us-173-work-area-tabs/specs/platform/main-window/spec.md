# Spec Delta

## MODIFIED Requirements

### Requirement: One frame for every view

The client SHALL show the menu bar at the top, the explorer on the left, the pages in the work area and the properties panel on the right, at the same place on every page of a session with `entity:read`. Pages for login, setup and a required password or second factor SHALL show without panels; the properties panel SHALL NOT show while only portal pages are in view. Pages SHALL stay when the session ends.

Trace: US-170 AC1, SCR-010, design D1, US-173 AC7, US-164 AC1, design D1 of us-173-work-area-tabs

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
- **THEN** the properties panel stays in place, and the portal alone in view shows no properties panel

### Requirement: Select and open

A click on an entity name SHALL select the entity and keep the page; a double click or Enter SHALL select it and open its change history in a tab. A click on a catalog or diagram in the explorer SHALL do both. Names in dialogs, the details modal and the properties panel SHALL NOT select on a click. Navigating by menu, link, "Back" or tab SHALL NOT change the selection. Logout SHALL clear it.

Trace: US-170 AC2, AC7, owner decision 2026-12-23, design D4, US-173 AC1, AC7, design D2 of us-173-work-area-tabs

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

- **WHEN** Kurt double-clicks the name "SAP ERP" in a catalog
- **THEN** the change history of "SAP ERP" opens in a new tab of the work area, and the properties panel shows the current state of "SAP ERP"

#### Scenario: Name in a dialog

- **GIVEN** "SAP ERP" is selected
- **WHEN** Kurt clicks "CRM Cloud" in the dialog "Add existing" of a diagram
- **THEN** the dialog takes "CRM Cloud", and the properties panel still shows "SAP ERP"

#### Scenario: Another person logs in

- **GIVEN** Kurt selected "SAP ERP" and logged out
- **WHEN** Franz logs in in the same browser tab
- **THEN** nothing is selected
