# platform/work-area-tabs Delta

## MODIFIED Requirements

### Requirement: Unsaved inputs ask before they are lost

Before a tab with unsaved inputs closes, and before a logout or a page without the frame would lose them or the panel's, the client SHALL ask and name what is not saved: "Save" where the page can save it, "Discard" and "Stay". A failed save SHALL keep tab, input and message. Closing or reloading the browser tab SHALL show the question of the browser. Changing tabs SHALL NOT ask.

Trace: US-173 AC5, REQ-216 AC2, US-174 AC6, design D7

#### Scenario: Close with an input

- **GIVEN** the tab of a document holds a changed chapter
- **WHEN** Anna closes it and chooses "Stay"
- **THEN** the tab stays open with her text

#### Scenario: Save and close

- **GIVEN** the tab of a document holds a changed chapter
- **WHEN** Anna closes it and chooses "Save"
- **THEN** the chapter is saved and the tab closes

#### Scenario: Save fails

- **GIVEN** another person changed the chapter meanwhile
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
