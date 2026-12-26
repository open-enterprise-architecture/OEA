# Delta: platform/work-area-tabs

## MODIFIED Requirements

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
