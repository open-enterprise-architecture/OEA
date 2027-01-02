# platform/main-window Specification

## Purpose

Defines the main window of the client: menu bar, explorer, work area and properties panel at the same place in every view, the behavior of the side panels, and the selection the properties panel shows.

## Requirements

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

### Requirement: Collapse and resize side panels

A side panel SHALL collapse to a strip with a button to expand it. Its inner edge SHALL change its width by mouse and arrow keys between 200 and 480 px (explorer) and 260 and 560 px (properties), a double click SHALL restore 288 and 320 px. The work area SHALL never become narrower than 480 px. Width and collapsed state SHALL be kept on the device.

Trace: US-170 AC3, AC4, AC5, REQ-130, design D2

#### Scenario: Collapse

- **WHEN** Kurt collapses the explorer
- **THEN** a strip with the button to expand it remains, the work area takes the space, and the focus is on that button

#### Scenario: Limits

- **WHEN** Kurt drags the edge of the explorer to 150 px and then to 600 px
- **THEN** it is 200 px and then 480 px wide

#### Scenario: Minimum of the work area

- **GIVEN** a window of 1,024 px with both panels expanded
- **WHEN** Kurt drags the edge of the explorer to the right
- **THEN** it stops where the work area is 480 px wide, and the properties panel keeps its width

#### Scenario: Keyboard

- **WHEN** Kurt focuses the edge and presses the arrow key towards the work area twice
- **THEN** the panel is 32 px wider

#### Scenario: Kept

- **GIVEN** Kurt made the explorer 400 px wide and collapsed the properties
- **WHEN** he closes the browser and opens the client again on this device
- **THEN** the panels are as he left them

### Requirement: Narrow window

Below a window width of 1,024 px the side panels SHALL open over the work area from a button each, at most one at a time, and close by button, Escape or a click beside them. No content SHALL be cut off, and the state kept for wide windows SHALL NOT change.

Trace: US-170 AC6, REQ-130, design D2

#### Scenario: Boundary

- **WHEN** the window is 1,023 px wide, and then 1,024 px
- **THEN** the panels lie over the work area at 1,023 px and stand beside it at 1,024 px

#### Scenario: Open a panel

- **WHEN** Kurt opens the properties in a narrow window while the explorer is open
- **THEN** the explorer closes and the properties lie over the work area

#### Scenario: Select in a narrow window

- **GIVEN** the explorer lies over the work area
- **WHEN** Kurt clicks "SAP ERP" in it, and then double-clicks it
- **THEN** the explorer stays open after the click and closes when the change history of "SAP ERP" opens

### Requirement: Grouped menus

The menu bar SHALL group its entries in the menus "Repository", "Solutions", "Analysis", "Metamodel" and "Administration", usable by mouse and keyboard. An entry SHALL show only with the permission its page needs, a menu only with at least one entry. Notifications, profile and logout SHALL stay on the right.

Trace: US-170 AC8, owner decision 2026-12-23, design D3

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, looks at the menu bar
- **THEN** it has no menu "Administration", and "Repository" has no entry "Deleted entities"

#### Scenario: Keyboard

- **WHEN** Kurt opens "Repository" with Enter, moves to "Diagrams" with the arrow keys and presses Enter
- **THEN** the page "Diagrams" opens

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
