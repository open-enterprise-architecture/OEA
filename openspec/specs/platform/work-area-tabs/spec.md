# platform/work-area-tabs Specification

## Purpose

Defines the tabs of the work area: what opens in a tab, what a tab keeps, how address, "Back" and reload relate to the tabs, two sides next to each other, the protection of unsaved inputs, and the response times of the main window.

## Requirements

### Requirement: A tab for every page

For a session with the frame, every page opened by menu, explorer, link or double click SHALL open in its own tab of the active side, and replace no other. A page already open SHALL be activated instead of opened again. The number of tabs SHALL NOT be limited, and no tab SHALL close by itself. Sections of one page SHALL share its tab.

Trace: US-173 AC1, AC2, REQ-213, owner decisions 2026-12-24, design D1, D2

#### Scenario: History beside its catalog

- **GIVEN** Kurt has the catalog "Application landscape" open
- **WHEN** he double-clicks "SAP ERP"
- **THEN** the change history of "SAP ERP" opens in a new tab of the same browser tab, the tab of the catalog stays, and the properties panel shows the current state of "SAP ERP"

#### Scenario: Already open

- **GIVEN** the history of "SAP ERP" is open in a tab
- **WHEN** Kurt double-clicks "SAP ERP" again
- **THEN** its tab becomes active, and there is no second one

#### Scenario: Many tabs

- **WHEN** Kurt opens 40 entities one after the other
- **THEN** 41 tabs are open with the catalog, and the list of the open tabs names and activates each of them

#### Scenario: Sections of the metamodel

- **WHEN** Kurt opens the metamodel and changes from "Metatypes" to "Viewpoints"
- **THEN** the same tab shows "Viewpoints"

### Requirement: State of a tab

A tab SHALL show again what the person left: view state, scroll position, open section, selection in a canvas and inputs not saved. Switching SHALL work by mouse and keyboard and SHALL send no request before the page shows. A tab SHALL carry the name of its object, and a mark when it holds unsaved inputs.

Trace: US-173 AC3, REQ-213 AC3, REQ-130, design D1, D3, D4

#### Scenario: Filter and position

- **GIVEN** Kurt filtered a catalog, scrolled to row 40 and changed to another tab
- **WHEN** he returns
- **THEN** filter and scroll position are as before

#### Scenario: Inputs

- **GIVEN** Anna changed the text of a chapter and did not save it
- **WHEN** she changes to another tab and back
- **THEN** the text is there, nothing was asked, and the tab carried the mark for unsaved inputs

#### Scenario: Keyboard

- **WHEN** Kurt moves the focus into the tabs, presses the right arrow key and Enter
- **THEN** the next tab becomes active

#### Scenario: Opened again from the explorer

- **GIVEN** Kurt filtered the catalog "Application landscape" and changed to another tab
- **WHEN** he clicks "Application landscape" in the explorer
- **THEN** its tab is active with his filter, and no second one is open

### Requirement: Close a tab

A tab SHALL close by its button, the middle mouse button, the Delete key and its menu, which SHALL also offer "Close others". The tab used last on the same side SHALL become active. Closing the last tab SHALL show the start page. A tab without unsaved inputs SHALL close at once.

Trace: US-173 AC5, REQ-213, design D3

#### Scenario: Active tab

- **GIVEN** Kurt used the catalog before the history of "SAP ERP"
- **WHEN** he closes the tab of the history
- **THEN** the catalog is active, and the address names it

#### Scenario: Last tab

- **WHEN** Kurt closes the only open tab
- **THEN** the start page shows

#### Scenario: Start page alone

- **GIVEN** the start page is the only open tab
- **WHEN** Kurt presses Delete on its tab
- **THEN** it stays open, and it shows no close button

### Requirement: Unsaved inputs ask before they are lost

Before a tab with unsaved inputs closes, and before a logout or a page without the frame would lose them or the panel's, the client SHALL ask and name what is not saved: "Save" where the page can save it, "Discard" and "Stay". A failed save SHALL keep tab, input and message. Closing or reloading the browser tab SHALL show the question of the browser. Changing tabs SHALL NOT ask.

Trace: US-173 AC5, REQ-216 AC2, US-174 AC6, US-178 AC2, design D7, D9 of us-178-document-co-editing

#### Scenario: Close with an input

- **GIVEN** the tab of a catalog holds an input that is not saved
- **WHEN** Anna closes it and chooses "Stay"
- **THEN** the tab stays open with her text

#### Scenario: Save and close

- **GIVEN** the tab of a catalog holds an input that is not saved
- **WHEN** Anna closes it and chooses "Save"
- **THEN** the input is saved and the tab closes

#### Scenario: Save fails

- **GIVEN** another person changed the same object meanwhile
- **WHEN** Anna closes the tab and chooses "Save"
- **THEN** the tab stays open with her text and the message about the newer version

#### Scenario: Close others

- **GIVEN** three other tabs are open, one of them with an unsaved input
- **WHEN** Anna chooses "Close others" and then "Stay"
- **THEN** the two tabs without unsaved inputs are closed, and the third stays

#### Scenario: Logout

- **GIVEN** a tab in the background holds an unsaved input
- **WHEN** Anna logs out
- **THEN** she is asked first, with the name of the tab, and then about changes kept offline; "Cancel" in the second question keeps tab and input

#### Scenario: Logout with an input in the panel

- **GIVEN** the properties panel holds an unsaved value of "SAP ERP"
- **WHEN** Anna logs out
- **THEN** she is asked first, with the panel and "SAP ERP" named, and "Stay" keeps session and input

#### Scenario: Chapter of a document

- **GIVEN** Anna typed in a chapter of a document
- **WHEN** she closes the tab while the session is live, and later another one while it is interrupted
- **THEN** the first closes without a question once her text is saved, and the second asks and names the chapter

### Requirement: Address and reload

The address SHALL name the active tab with its view state. "Back" SHALL lead to the address before: it SHALL activate the tab, and open it again when it was closed. After a reload the tabs of this browser tab SHALL be open again on their sides with the same one active; inputs SHALL NOT be restored. Logout and the login of another person SHALL forget the tabs.

Trace: US-173 AC6, REQ-213 AC4, design D2, D4

#### Scenario: Back

- **GIVEN** Kurt changed from the catalog to the history of "SAP ERP"
- **WHEN** he uses "Back"
- **THEN** the tab of the catalog is active, and the tab of the history stays open

#### Scenario: Reload

- **GIVEN** three tabs are open, and the second is active
- **WHEN** Kurt reloads the page
- **THEN** the three tabs are open with their names, the second is active, and only its page is read

#### Scenario: Object gone

- **GIVEN** a tab shows a diagram that was deleted meanwhile
- **WHEN** Kurt reloads the page and activates the tab
- **THEN** the tab says that the diagram is not available, and the other tabs work

#### Scenario: Session ended

- **GIVEN** Kurt's session ended while three tabs were open
- **WHEN** he chooses "Log in" on the page shown and logs in again
- **THEN** the three tabs are open again

#### Scenario: Another person

- **GIVEN** Kurt had tabs open and logged out
- **WHEN** Franz logs in in the same browser tab
- **THEN** no tab of Kurt is open, and no name of one is stored on the device

### Requirement: Two sides

A tab SHALL be placed on the other side of the work area by dragging it there or by "Move to the side" in its menu, without being loaded again. The border between the sides SHALL move by mouse and keyboard, each side at least 360 px wide. Pages opened SHALL go to the active side; a click in a side SHALL make it active. A side without tabs SHALL disappear.

Trace: US-173 AC4, AC7, REQ-214, REQ-130, owner decision 2026-12-23, design D5

#### Scenario: Drag to the side

- **GIVEN** a catalog and a diagram are open in tabs
- **WHEN** Kurt drags the tab of the diagram to the right side of the work area
- **THEN** both are visible next to each other, the diagram is the active tab, and its canvas shows the same part as before

#### Scenario: Move by keyboard

- **WHEN** Kurt opens the menu of the active tab with the keyboard and chooses "Move to the side"
- **THEN** the tab is on the other side and keeps the focus

#### Scenario: Properties of either side

- **GIVEN** a catalog and a diagram are side by side, and the diagram is active
- **WHEN** Kurt clicks "SAP ERP" in the catalog
- **THEN** the properties panel shows "SAP ERP", the side of the catalog is active, and the address names the catalog

#### Scenario: Limit of the border

- **GIVEN** the work area is 1,000 px wide with two sides
- **WHEN** Kurt drags the border to the left edge
- **THEN** it stops where the left side is 360 px wide

### Requirement: Work area too narrow for two sides

When the work area is narrower than two sides of 360 px, the tabs of both SHALL show as tabs of one with the active one in view. When it is wide enough again, the sides SHALL return as they were. Nothing SHALL be closed, loaded again or lost.

Trace: US-173 AC8, REQ-214, design D5

#### Scenario: Window becomes narrow and wide

- **GIVEN** two tabs are side by side, one with an unsaved input
- **WHEN** Kurt makes the window narrow and wide again
- **THEN** both show as tabs of one area meanwhile, and afterwards side by side with the input unchanged

### Requirement: Tabs in the background

A tab out of view SHALL react to no key and be out of reach for keyboard and assistive technology. It SHALL read nothing, and SHALL leave presence and the session of a diagram or document after 60 s, except for unsaved changes and a canvas the properties panel shows. When it is shown, it SHALL show what it had at once and read again in the background, unless an unsaved input or an open dialog would be affected.

Trace: US-173 AC3, US-178, REQ-130, design D7, D8, D9 of us-178-document-co-editing

#### Scenario: Undo

- **GIVEN** a diagram is open in the background
- **WHEN** Anna presses Ctrl+Z in the catalog
- **THEN** nothing changes in the diagram

#### Scenario: List opened before

- **GIVEN** the list of catalogs has been open in the background while Franz created "Interfaces"
- **WHEN** Kurt opens "Catalogs" from the menu
- **THEN** the tab shows the list at once, and "Interfaces" appears without a reload

### Requirement: Response time of the main window

At the 95th percentile the client SHALL show the properties of a selected entity within 500 ms (10,000 entities, 50 properties, 50 concurrent sessions) and an open tab within 200 ms (10 open tabs, catalog page of 50 rows), and SHALL keep a frame within 33 ms while an edge is moved beside a diagram of 150 shapes.

Trace: REQ-225, US-173, owner decision 2026-12-24, design D9

#### Scenario: Switch tabs

- **GIVEN** 10 tabs are open, one of them a catalog page of 50 rows
- **WHEN** Kurt switches to the catalog
- **THEN** it shows within 200 ms (p95)

#### Scenario: Select

- **WHEN** Kurt clicks an entity in a catalog of a repository with 10,000 entities
- **THEN** its properties show within 500 ms (p95)

#### Scenario: Move an edge

- **WHEN** Kurt drags the edge of the explorer or the border between two sides while a diagram of 150 shapes is in view
- **THEN** each frame takes at most 33 ms (p95)
