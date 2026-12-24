# platform/main-window Delta

## MODIFIED Requirements

### Requirement: Select and open

A click on an entity name SHALL select it and keep the page; a double click or Enter SHALL also open its history in a tab. A click on a catalog or diagram in the explorer SHALL do both. Names in dialogs, the details modal and the panel SHALL NOT select. Navigating SHALL NOT change the selection. Unsaved panel inputs SHALL ask first. Logout and another person, not a session end, SHALL clear it.

Trace: US-170 AC2, AC7, US-173 AC1, US-174 AC6, design D7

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

### Requirement: Properties of the last selection

The properties panel SHALL show what was clicked last: an entity with its values as in the details, a diagram, a catalog or a dashboard. A value the reader may not read SHALL show as "Restricted"; an entity SHALL show as in the details modal when deleted or unreadable, another object as not available. It SHALL follow changes of others, and read nothing while collapsed.

Trace: US-170 AC2, REQ-160, REQ-198, US-174 AC1

#### Scenario: Diagram after an entity

- **GIVEN** "SAP ERP" is selected
- **WHEN** Kurt clicks the diagram "Order to Cash" in the explorer
- **THEN** the diagram opens and the panel shows its name, description and viewpoint

#### Scenario: Restricted value

- **GIVEN** Franz may not read "Cost"
- **WHEN** he selects "SAP ERP"
- **THEN** the panel shows "Cost" as "Restricted", without its value

#### Scenario: Two quick clicks

- **WHEN** Kurt clicks "SAP ERP" and directly afterwards "CRM Cloud", and the answer for "SAP ERP" arrives last
- **THEN** the panel shows "CRM Cloud"

#### Scenario: Collapsed panel

- **GIVEN** Kurt collapsed the properties panel
- **WHEN** he clicks "SAP ERP" in a catalog, and then expands the panel
- **THEN** the click reads nothing, and expanding reads "SAP ERP" once and shows it

#### Scenario: Nothing selected

- **WHEN** Kurt logs in
- **THEN** the panel says that nothing is selected
