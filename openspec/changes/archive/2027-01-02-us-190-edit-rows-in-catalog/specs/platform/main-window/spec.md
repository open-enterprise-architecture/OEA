# platform/main-window Specification Delta

## MODIFIED Requirements

### Requirement: Select and open

A click on an entity name SHALL select it; a double click or Enter SHALL also open its history (portal: its portal view) in a tab, but Enter SHALL edit in an editable catalog. A click on a catalog or diagram in the explorer SHALL do both. Names in dialogs and panels and navigating SHALL NOT change the selection; unsaved panel inputs SHALL ask first. Logout or another person SHALL clear it, a session end not.

Trace: US-170 AC2, AC7, US-173 AC1, US-174 AC6, US-175 AC3, US-190 AC1, design D7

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

#### Scenario: Enter in an editable catalog

- **GIVEN** Kurt holds `entity:write`
- **WHEN** he presses Enter on the name "SAP ERP" in a catalog
- **THEN** the name can be edited, and no tab opens
